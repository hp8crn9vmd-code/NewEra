package com.headswap.desk.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.view.Display
import android.view.FocusFinder
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ListView
import com.headswap.desk.AppLog
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.dex.DexSetupActivity
import com.newera.launcher.ui.Sheet

/**
 * The phone of the car screen: NewEra's own phone app with its page, and everything about a call that goes on. Calls are
 * shown whichever phone app the person has chosen. The page lies above the map like an open app and leaves the bar of the
 * launcher free. Main thread only.
 */
internal class CarPhone(
    private val activity: Activity,
    private val ready: () -> Boolean,
    private val showSheet: (Sheet) -> Unit,
    /** What covers the map has changed, or a text is being typed. */
    private val changed: () -> Unit,
    private val tell: (String, Boolean) -> Unit,
) : CallActions, PhonePage.Host {
    private var look = PhoneLook(activity)
    private val main = Handler(Looper.getMainLooper())
    private val data = PhoneData(activity) { page?.refresh(); render() }
    private val desk = CallDesk(activity, ::callsChanged)
    private var stopWatching: (() -> Unit)? = null
    private var page: PhonePage? = null
    private var parts = Parts()
    private val callPage get() = parts.callPage
    private val card get() = parts.card
    private val strip get() = parts.strip
    private val shade get() = parts.shade

    /** What belongs to a call. Made when the first one comes. */
    private inner class Parts {
        private val mine = look
        private val lazyPage = lazy { CallPage(activity, mine, data, this@CarPhone, arabic()).also { it.shown(false); view.addView(it, 0, fill()) } }
        val callPage by lazyPage
        val card by lazy { IncomingCard(activity, mine, data, this@CarPhone).also { it.shown(false); view.addView(it, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL)) } }
        private val lazyStrip = lazy { CallStrip(activity, mine, this@CarPhone).also { it.shown(false); view.addView(it, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.RIGHT)) } }
        val strip by lazyStrip
        /** What was made for a call has to go again after it. */
        val hasPage get() = lazyPage.isInitialized()
        val hasStrip get() = lazyStrip.isInitialized()
        /** Somebody calls while a list is open: the list steps back, and the card alone is read. */
        val shade by lazy { View(activity).apply { setBackgroundColor(0x8c000000.toInt()); shown(false) }.also { view.addView(it, FrameLayout.LayoutParams(-1, -1)) } }
    }

    /** Takes no touch where nothing of the phone is shown. */
    val view = FrameLayout(activity).apply {
        clipChildren = false
        addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB -> if (r - l != oldR - oldL || b - t != oldB - oldT) post(::render) }
    }

    private var running = false
    private var pageOpen = false
    private var callOpen = false
    /** The last call has just ended, and its page still says so. */
    private var ending = false
    private var barHeight = 0
    private var keyboardHeight = 0
    private val bottom get() = maxOf(barHeight, if (editing) keyboardHeight else 0)
    private var board = CallBoard.EMPTY
    private var placedAt = NEVER
    /** When the page of a call went away only because something lay above the car page, such as Android's question about Bluetooth. */
    private var leftCallAt = NEVER
    private var placed = ""
    /** When a call was placed or taken from the car. */
    private var handledAt = NEVER
    var dialog: Sheet? = null
        private set

    val isOpen get() = pageOpen || callOpen
    /** The person has opened it and not closed it since. The bar keeps it until then, as it keeps every open app. */
    var stays = false
    val editing get() = pageOpen && !callOpen && page?.editing == true
    /** The knob and the keys of the car belong to the phone. */
    val takesHardware get() = running && (isOpen || board.ringing != null) && !editing

    private fun fill() = FrameLayout.LayoutParams(-1, -1).apply { bottomMargin = bottom }
    private fun arabic() = android.content.res.Resources.getSystem().configuration.locales.let { all -> (0 until all.size()).any { all[it].language == "ar" } }

    // ---------------------------------------------------------------- the car page comes and goes

    fun start() {
        running = true
        if (stopWatching == null) stopWatching = HandsFree.watch(activity) { if (running) { render(); page?.refreshHandsFree() } }
        desk.start()
        if (board.front != null && cameBack()) openCallPage()
        // The start of the car screen has enough to do. A call needs the names at once.
        main.removeCallbacks(readLists)
        if (board.idle && !pageOpen) main.postDelayed(readLists, 1_500) else readLists.run()
        page?.refreshHandsFree()
        render()
    }
    private val readLists = Runnable { if (running) data.start() }

    fun stop() {
        running = false
        main.removeCallbacks(readLists)
        main.removeCallbacks(unanswered)
        dialog?.dismiss()
        page?.dismissInput()
        desk.stop()
        stopWatching?.invoke()
        stopWatching = null
        board = CallBoard.EMPTY
        if (callOpen) { if (!ending) leftCallAt = SystemClock.elapsedRealtime(); callOpen = false; ending = false }
        render()
    }

    private fun cameBack() = (SystemClock.elapsedRealtime() - leftCallAt < AWAY_MS).also { leftCallAt = NEVER }

    /** The person has allowed something on the phone. */
    fun allowed() {
        if (!running) return
        desk.start()
        readLists.run()
        page?.refreshHandsFree()
        render()
    }

    /**
     * True once if the car page was covered right after a call was placed or taken here. Then the call page of the phone's own
     * app has opened on the car screen, because that was the one touched last. It belongs on the phone.
     */
    fun coveredByCall(): Boolean = (SystemClock.elapsedRealtime() - handledAt < CALL_STARTS_MS).also { handledAt = NEVER }

    fun destroy() { stop(); main.removeCallbacksAndMessages(null); data.close() }

    /** The page ends above the bar of the launcher. */
    fun place(barHeight: Int) {
        if (this.barHeight == barHeight) return
        this.barHeight = barHeight
        render()
    }

    /** While a name is typed, the page ends above the keyboard. */
    fun keyboard(height: Int) {
        if (keyboardHeight == height) return
        keyboardHeight = height
        view.post(::render)
    }

    // ---------------------------------------------------------------- the page

    fun open() {
        if (!ready()) return
        // With a call going on, its page is what the driver looks for.
        if (board.front != null && !callOpen && !pageOpen) { openCall(); return }
        showPage()
    }

    /** The theme of the launcher, Dark or Night, holds here too. It never changes under the finger of a driver, only between two uses. */
    private fun dress() {
        if (isOpen || board.front != null || board.ringing != null || PhoneLook.theme(activity) == look.colors) return
        look = PhoneLook(activity)
        view.removeAllViews()
        page = null
        parts = Parts()
    }

    private fun showPage(): PhonePage {
        readLists.run()
        dress()
        val shown = page ?: PhonePage(activity, look, data, this).also { page = it; view.addView(it, 0, fill()) }
        if (!pageOpen) shown.reset()
        callOpen = false
        pageOpen = true
        stays = true
        shown.refreshHandsFree()
        render()
        changed()
        return shown
    }

    /** Off the screen and off the bar. */
    fun close() {
        stays = false
        if (isOpen) leave() else changed()
    }

    /** Something else takes the screen. */
    fun leave() {
        if (!isOpen) return
        page?.dismissInput()
        pageOpen = false
        callOpen = false
        ending = false
        render()
        changed()
    }

    /** One step back: a sheet, the search, the numbers of a person, the page. */
    fun back() {
        when {
            dialog?.isShowing == true -> dialog?.onBackPressed()
            callOpen -> if (!callPage.back()) { callOpen = false; ending = false; render(); changed() }
            pageOpen -> if (page?.back() != true) leave()
        }
    }

    /** "Call Sara", wherever it was said. Nobody is called without a tap. */
    fun command(words: String): Boolean {
        if (!ready()) return false
        when (val wish = SpokenCall.of(words, data.book) ?: return false) {
            is SpokenCall.Number -> showPage().enter(wish.number)
            is SpokenCall.Somebody -> showPage().find(wish.name)
        }
        return true
    }
    /** Words that were said while the page is open. */
    fun spoken(words: String) {
        if (command(words)) return
        val number = PhoneText.number(words)
        if (number.count(Char::isDigit) >= 3 && words.none(Char::isLetter)) showPage().enter(number) else showPage().find(words)
    }

    private fun callsChanged(next: CallBoard) {
        val before = board
        board = next
        if (!next.idle) readLists.run()
        if (next.front != null) {
            main.removeCallbacks(unanswered)
            ending = false
            // What was called here opens by itself. Everything else leaves the map alone.
            if (before.front == null && (SystemClock.elapsedRealtime() - placedAt < CALL_STARTS_MS || cameBack()) || next.front?.id != before.front?.id && callOpen) openCallPage()
            if (before.front == null) { placedAt = NEVER; page?.clearDigits() }
        } else if (before.front != null) {
            dialog?.dismiss()
            if (callOpen) {
                ending = true
                callPage.showEnded()
                main.postDelayed({ if (ending) { ending = false; callOpen = false; render(); changed() } }, ENDED_MS)
            }
        }
        render()
    }

    private fun openCallPage() {
        page?.dismissInput()
        callOpen = true
        ending = false
        render()
        changed()
    }

    /** Puts everything in its place. */
    private fun render() {
        val front = board.front.takeIf { running }
        val ringing = board.ringing.takeIf { running }
        val width = view.width.takeIf { it > 0 } ?: activity.resources.displayMetrics.widthPixels
        val edge = look.dp(12)
        val stripShown = front != null && !callOpen
        if (stripShown) strip.show(board)
        if (stripShown || page != null || parts.hasStrip) strip.apply {
            shown(stripShown)
            (layoutParams as FrameLayout.LayoutParams).let { if (it.topMargin != edge || it.rightMargin != edge) { it.topMargin = edge; it.rightMargin = edge; layoutParams = it } }
        }
        page?.let {
            it.shown(pageOpen && !callOpen)
            inset(it, top = if (stripShown) look.dp(68) + edge else 0)
        }
        if (callOpen) { if (front != null) callPage.show(board, HandsFree.status(activity)); inset(callPage, 0) }
        if (callOpen || front != null || parts.hasPage) callPage.shown(callOpen)
        if (ringing != null) {
            val over = pageOpen && !callOpen
            if (over || shade.visibility == View.VISIBLE) { inset(shade, 0); if (over && shade.visibility != View.VISIBLE) { shade.shown(true); shade.bringToFront(); card.bringToFront() } else shade.shown(over) }
            card.show(ringing, width)
            (card.layoutParams as FrameLayout.LayoutParams).apply { this.width = minOf(width - 2 * edge, look.dp(860)); topMargin = edge }
            if (card.visibility != View.VISIBLE) { card.shown(true); card.bringToFront() }
            card.requestLayout()
        } else if (view.childCount > 0) { card.shown(false); shade.shown(false) }
    }

    private fun inset(child: View, top: Int) {
        val params = child.layoutParams as FrameLayout.LayoutParams
        if (params.topMargin == top && params.bottomMargin == bottom) return
        params.topMargin = top
        params.bottomMargin = bottom
        child.layoutParams = params
    }

    // ---------------------------------------------------------------- calling

    override fun call(number: String, name: String) {
        if (!ready()) return
        val dialed = PhoneText.number(number)
        if (dialed.none { it.isDigit() }) return
        if (!allowed(Manifest.permission.CALL_PHONE)) { allowOnPhone(); return }
        val telecom = activity.getSystemService(TelecomManager::class.java) ?: return tell("This phone cannot make calls", true)
        if (emergency(dialed)) { start(telecom, dialed, null); tell("Emergency number. Confirm the call on your phone", false); return }
        val sims = sims(telecom)
        if (sims.isEmpty()) start(telecom, dialed, null, name) else sheet(Sheet.Builder(activity).setTitle("Call with")
            .setItems(sims.map { it.first }.toTypedArray()) { _, index -> start(telecom, dialed, sims[index].second, name) }
            .setNegativeButton("Cancel", null))
    }

    override fun call(person: Person) {
        val only = person.only
        if (only != null) { call(only.number, person.name); return }
        sheet(Sheet.Builder(activity).setTitle(person.name)
            .setItems(person.numbers.map { Sheet.Item(data.readable(it.number), it.kind) }) { _, index -> call(person.numbers[index].number, person.name) }
            .setNegativeButton("Cancel", null))
    }

    /** The SIM cards to choose from. Empty if there is one, or if the phone has a fixed one for calls. */
    @SuppressLint("MissingPermission")
    private fun sims(telecom: TelecomManager): List<Pair<String, PhoneAccountHandle>> = runCatching {
        if (!allowed(Manifest.permission.READ_PHONE_STATE) || telecom.getDefaultOutgoingPhoneAccount("tel") != null) return@runCatching emptyList()
        telecom.callCapablePhoneAccounts.mapNotNull { handle -> telecom.getPhoneAccount(handle)?.label?.toString()?.let { it to handle } }.takeIf { it.size > 1 }.orEmpty()
    }.getOrDefault(emptyList())

    private fun emergency(number: String) = runCatching { activity.getSystemService(TelephonyManager::class.java).isEmergencyNumber(number) }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    private fun start(telecom: TelecomManager, number: String, sim: PhoneAccountHandle?, name: String = "") {
        val code = number.startsWith("*") || number.startsWith("#") || number.endsWith("#")
        val extras = Bundle().apply { sim?.let { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) } }
        desk.placed(number)
        placed = name.ifEmpty { data.readable(number) }
        val started = runCatching { telecom.placeCall(Uri.fromParts("tel", number, null), extras) }
            .onFailure { AppLog.i("PHONE call could not start: ${it.javaClass.simpleName}", false) }.isSuccess
        if (!started) { tell("The call could not start. Check calling permissions on your phone", true); return }
        if (code) { tell("The answer to this code shows on your phone", false); return }
        placedAt = SystemClock.elapsedRealtime()
        // An emergency number still has to be confirmed there, wherever Android shows it.
        handledAt = if (emergency(number)) NEVER else placedAt
        tell("Calling $placed…", false)
        main.removeCallbacks(unanswered)
        main.postDelayed(unanswered, CALL_STARTS_MS)
    }
    private val unanswered = Runnable { placedAt = NEVER; if (running && board.front == null) tell("Check your phone to continue the call", false) }

    private fun allowed(permission: String) = activity.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun sheet(builder: Sheet.Builder) {
        dialog?.dismiss()
        dialog = builder.create().also(showSheet)
    }

    // ---------------------------------------------------------------- what the page asks for

    override fun options() {
        val own = PhoneChoice.ownApp(activity)
        val using = DexPrefs(activity).ownPhoneApp
        sheet(Sheet.Builder(activity).setTitle("Phone in the car").setChoices(listOf(Sheet.Item("NewEra Phone", "Contacts, recent calls and keypad, made for the car"),
            Sheet.Item(own ?: "Your phone's own app", "Opens like any other app")), if (using) 1 else 0) { _, index ->
            if ((index == 1) != using) {
                DexPrefs(activity).ownPhoneApp = index == 1
                if (index == 1) { close(); tell("${own ?: "Your phone's own app"} opens from now on. You can change this under Settings, Phone calls", false) }
                changed()
            }
        }.setNegativeButton("Cancel", null))
    }

    /** Android asks on the phone, where the person can read it in peace. */
    override fun allowOnPhone() {
        val open = Intent(activity, DexSetupActivity::class.java).putExtra(DexSetupActivity.EXTRA_ALLOW_PHONE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val shown = runCatching { activity.startActivity(open, ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()) }.isSuccess
        tell(if (shown) "Continue on your phone" else "On your phone, open NewEra, Settings, Phone calls", !shown)
    }

    override fun editingChanged() { render(); changed() }

    override fun choose(now: CallHistory.Show, chosen: (CallHistory.Show) -> Unit) {
        val all = CallHistory.Show.entries
        sheet(Sheet.Builder(activity).setTitle("Recent calls").setChoices(all.map { Sheet.Item(it.title, "") }, now.ordinal) { _, index -> chosen(all[index]) }
            .setNeutralButton("Phone options") { _, _ -> options() }.setNegativeButton("Cancel", null))
    }

    override fun delete(calls: List<PastCall>?, whose: String) {
        val one = calls?.size == 1
        sheet(Sheet.Builder(activity).setTitle(if (calls == null) "Delete all recent calls?" else if (one) "Delete this call?" else "Delete these ${calls.size} calls?")
            .setMessage(if (calls == null) "The list of calls on your phone is emptied too." else "$whose. ${if (one) "It disappears" else "They disappear"} from the list on your phone too.")
            .setDestructive()
            .setPositiveButton("Delete") { _, _ -> data.delete(calls) { done -> if (!done) tell("Android did not delete it", true) } }
            .setNegativeButton("Cancel", null))
    }

    override fun callMailbox() { data.mailbox().let { if (it.isNotEmpty()) call(it, "Voicemail") } }

    override fun turnOnBluetooth() {
        if (HandsFree.status(activity).state != HandsFree.State.OFF) {
            val settings = Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val shown = runCatching { activity.startActivity(settings, ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle()) }.isSuccess
            tell(if (shown) "Choose your car in the Bluetooth settings on your phone" else "Connect your car in the phone's Bluetooth settings", !shown)
            return
        }
        // Android asks here, on the car screen. Nobody has to take the phone out.
        val asked = HandsFree.mayAsk(activity) && runCatching { @Suppress("DEPRECATION") activity.startActivityForResult(HandsFree.turnOn(), REQUEST_BLUETOOTH) }.isSuccess
        if (!asked) tell("Turn on Bluetooth on your phone", true)
    }

    // ---------------------------------------------------------------- what a call can do

    override fun caller(call: CarCall): Caller {
        val known = data.book.find(call.number)
        val title = when {
            call.conference -> call.name
            known != null -> known.first.name
            call.name.isNotEmpty() -> call.name
            call.number.isNotEmpty() && !call.hidden -> data.readable(call.number)
            call.outgoing && placed.isNotEmpty() -> placed
            call.hidden -> "Private number"
            else -> "Phone call"
        }
        val detail = when {
            call.conference || call.number.isEmpty() || call.hidden -> ""
            known != null -> "${known.second.kind}  ·  ${data.readable(call.number)}"
            call.name.isNotEmpty() -> data.readable(call.number)
            else -> ""
        }
        return Caller(title, detail, known?.second?.kind.orEmpty(), known?.first, call.conference)
    }

    override fun answer(call: CarCall) { handledAt = SystemClock.elapsedRealtime(); if (!desk.answer(call)) tell("Answer on the phone. NewEra is not allowed to", true) }
    override fun decline(call: CarCall) { if (!desk.decline(call)) tell("Decline on the phone. NewEra is not allowed to", true) }
    override fun end(call: CarCall) { if (!desk.end(call)) tell("End the call on the phone. NewEra is not allowed to", true) }
    override fun hold(call: CarCall, held: Boolean) = CarCallService.hold(call.id, held)
    /** Android puts the running call on hold by itself when the other one is taken up. */
    override fun swap() { board.other?.let { CarCallService.hold(it.id, false) } }
    override fun merge(call: CarCall) = CarCallService.merge(call.id)
    override fun mute(muted: Boolean) = CarCallService.mute(muted)
    override fun tone(call: CarCall, key: Char) = CarCallService.tone(call.id, key)
    override fun openCall() = openCallPage()
    override fun addCall() { showPage() }

    override fun chooseSound() {
        val sound = board.sound ?: return
        if (sound.choices.size < 2) return
        sheet(Sheet.Builder(activity).setTitle("Sound of the call").setChoices(sound.choices.map { route ->
            Sheet.Item(if (route == CallSound.Route.BLUETOOTH && sound.device.isNotEmpty()) sound.device else route.label, "")
        }, sound.choices.indexOf(sound.route)) { _, index -> CarCallService.sound(sound.choices[index]) }.setNegativeButton("Cancel", null))
    }

    // ---------------------------------------------------------------- the knob and the keys of the car

    private fun root(): ViewGroup? = when {
        board.ringing != null -> card
        callOpen -> callPage
        pageOpen -> page
        else -> null
    }

    fun rotate(delta: Int): Boolean {
        val root = root() ?: return false
        repeat(kotlin.math.abs(delta.toLong()).coerceAtMost(8).toInt()) {
            val focused = root.findFocus()
            val inList = focused is ListView && press(root, if (delta > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP)
            if (!inList) move(root, focused, if (delta > 0) View.FOCUS_FORWARD else View.FOCUS_BACKWARD)
        }
        return true
    }

    /** Back stays with the service, which counts its double press. */
    fun key(code: Int): Boolean {
        val root = root() ?: return false
        val direction = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> 0
            else -> return false
        }
        val focused = root.findFocus()
        if (focused == null || focused === root) move(root, null, View.FOCUS_FORWARD)
        else if (!press(root, code) && direction != 0) move(root, focused, direction)
        return true
    }

    private fun press(root: ViewGroup, code: Int): Boolean {
        val now = SystemClock.uptimeMillis()
        val down = root.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        val up = root.dispatchKeyEvent(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0))
        return down || up
    }

    /** Never out of the phone, and never into an app behind it. */
    private fun move(root: ViewGroup, from: View?, direction: Int) {
        val next = if (from == null || from === root) root.getFocusables(View.FOCUS_FORWARD).firstOrNull { it !== root && it.isShown }
            else FocusFinder.getInstance().findNextFocus(root, from, direction)
        next?.requestFocusFromTouch()
    }

    companion object {
        const val PERMISSIONS_CHANGED = "com.newera.app.PHONE_PERMISSIONS_CHANGED"
        const val CHOICE_CHANGED = "com.newera.app.PHONE_CHOICE_CHANGED"
        const val REQUEST_BLUETOOTH = 4107
        /** Longer ago than any call takes to start, also right after the phone itself has started. */
        private const val NEVER = -1_000_000L
        private const val AWAY_MS = 60_000L
        private const val CALL_STARTS_MS = 9_000L
        private const val ENDED_MS = 1_500L
    }
}
