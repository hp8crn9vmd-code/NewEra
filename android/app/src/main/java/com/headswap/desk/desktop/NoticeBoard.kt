package com.headswap.desk.desktop

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.headswap.desk.link.bt.CarCallPolicy
import com.headswap.desk.link.bt.CarCalls
import com.headswap.desk.link.bt.CarReachState
import com.headswap.desk.notify.CallControl
import com.headswap.desk.notify.CallRules
import com.headswap.desk.notify.CarCall
import com.headswap.desk.notify.CarNotices
import com.headswap.desk.notify.Notice
import com.headswap.desk.notify.NoticeRules
import com.headswap.desk.notify.NoticeStack
import com.newera.launcher.ui.Sheet

/**
 * Calls and notifications at the upper edge of the car page, above every app: one card, and below it the others like a
 * pile. It lies in the window of the page itself, so it needs no right of its own and ends with the page. Main thread only.
 */
internal class NoticeBoard(private val activity: Activity, private val host: Host) : CarNotices.Watcher {
    interface Host {
        fun ready(): Boolean
        /** Null: no microphone, or none that Android lets an app use. */
        fun voice(): DesktopVoice?
        fun open(pkg: String, key: String)
        fun show(sheet: Sheet)
        fun changed()
        fun tell(message: String)
    }

    private val look = CarLook(activity)
    private val faces = NoticeCards(look)
    private val main = Handler(Looper.getMainLooper())
    private val stack = NoticeStack()
    private val control = CallControl(activity, { key -> begun = null; calls.firstOrNull { it.key == key }?.let { openCall(it) } }, { begun = null; host.tell(it) })
    private val aloud = com.headswap.desk.notify.ReadAloud(activity, ::readingChanged, host::tell)
    private var calls: List<CarCall> = emptyList()
    /** Who takes the voices, looked at only while there is a call. */
    private val sound = CarCalls(activity) { heard() }
    private var unwatchReach: (() -> Unit)? = null
    private var elsewhere = ""
    /** The driver has asked for the card, so the knob leads through it. */
    private var byHand = false
    private var fingerDown = false
    private var touchedAt = 0L
    /** Whom the driver is just answering. The words stand in this card, so it stays until they are sent or given up. */
    private var answering: Notice? = null
    /** What had not been seen when the card came up. */
    private var news: Set<String> = emptySet()
    /** All that the card shows now. A card that would look the same is not made anew. */
    private var drawn: List<Any?>? = null
    /** Nothing waits, and the card says so. */
    private var note = false
    private var largeUntil = 0L
    private var knob = -1
    private var shade: NoticeShade? = null
    private var sheet: Sheet? = null
    private val hide: Runnable = Runnable { if (!fingerDown) hideCard() }
    private val redraw: Runnable = Runnable { if (pile.visibility == View.VISIBLE && !note) draw() }

    private val callBox = FrameLayout(activity).apply { visibility = View.GONE }
    private val pile: CardPile = CardPile(activity, look, object : CardPile.Events {
        override fun turn(by: Int): Boolean {
            if (answering != null) return false
            if (!stack.move(by)) { if (by > 0 && stack.items.size <= 1) hideCard(); return false }
            byHand = true
            draw(); stay()
            return true
        }
        override fun away(): Boolean {
            if (note) { hideCard(); return true }
            val gone = stack.now ?: return false
            if (!gone.clearable || answering != null) return false
            CarNotices.dismiss(listOf(gone.key)) // The card goes when Android has taken the notification away.
            return true
        }
        override fun touched(down: Boolean) {
            fingerDown = down
            touchedAt = SystemClock.elapsedRealtime()
            main.removeCallbacks(redraw)
            if (down) { main.removeCallbacks(hide); return }
            stay()
            // What has changed below the finger. Its tap comes first.
            main.postDelayed(redraw, AFTER_TAP_MS)
        }
    }).apply { visibility = View.GONE }

    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER_HORIZONTAL
        translationZ = look.dp(9).toFloat()
        clipChildren = false
        addView(callBox, LinearLayout.LayoutParams(-1, -2))
        addView(pile, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(8) })
    }

    override val displayId: Int get() = activity.display?.displayId ?: -1
    private val ringing get() = calls.firstOrNull()?.state == CarCall.State.RINGING
    val count get() = NoticeRules.count(CarNotices.notices)

    fun place(width: Int) {
        val params = view.layoutParams as? FrameLayout.LayoutParams ?: return
        val wide = minOf(look.dp(680), width - 2 * look.dp(12)).coerceAtLeast(1)
        if (params.width == wide) return
        params.width = wide
        view.layoutParams = params
        if (calls.isNotEmpty()) drawCall()
    }

    fun destroy() {
        CarNotices.unwatch(this)
        listen(false)
        aloud.destroy()
        main.removeCallbacksAndMessages(null)
        control.over()
        sheet?.dismiss()
    }

    // ---------------------------------------------------------------- notifications

    override fun peek(notice: Notice) {
        if (!host.ready() || ringing || sheet?.isShowing == true) return
        val reading = pile.visibility == View.VISIBLE && (fingerDown || aloud.key != null || answering != null || SystemClock.elapsedRealtime() - touchedAt < READING_MS)
        // While the driver looks at another one, the new one waits in the pile and the number grows.
        if (reading) return
        byHand = false
        note = false
        news = CarNotices.unseen
        stack.open(shown(), NoticeRules.shownAs(notice, activity))
        appear()
        main.postDelayed(hide, NoticeRules.showMs(notice.who + notice.text))
    }

    /** A tap on the bell, or a pull from the upper edge: the newest one, and the older ones below it. */
    override fun toggle() {
        if (pile.visibility == View.VISIBLE) { if (byHand) hideCard() else { byHand = true; CarNotices.seen(); stay() }; return }
        if (!host.ready()) return
        news = CarNotices.unseen
        CarNotices.seen()
        stack.open(shown())
        when {
            stack.items.isNotEmpty() -> { note = false; byHand = true; appear(); stay() }
            CarNotices.notices.isNotEmpty() -> list()
            CarNotices.connected -> say("No notifications", "New ones come in here")
            else -> say("No access to notifications", "On the phone, open NewEra and allow them under Permissions")
        }
    }

    private fun say(title: String, detail: String) {
        note = true
        byHand = true
        drawn = null
        pile.below = 0
        pile.show(faces.note(title, detail, wide, ::hideCard))
        slideIn()
        stay()
    }

    private fun list() {
        if (!host.ready() || sheet?.isShowing == true) return
        val before = news + CarNotices.unseen
        hideCard()
        CarNotices.seen()
        val next = NoticeShade(activity, object : NoticeShade.Events {
            override fun all() = shown()
            override fun icon(key: String) = CarNotices.ways(key)?.icon
            override fun picture(key: String) = CarNotices.ways(key)?.picture?.takeIf { NoticeRules.textAllowed(activity) }
            override fun open(notice: Notice) = open(notice.key)
            override fun speak() = host.voice()?.let { { notice: Notice -> answer(notice) } }
            override fun isNew(key: String) = key in before || key in CarNotices.unseen
            override fun clear(keys: List<String>) = CarNotices.dismiss(keys)
        })
        shade = next
        sheet = next.create().also(host::show)
    }

    private fun shown() = CarNotices.notices.map { NoticeRules.shownAs(it, activity) }

    override fun changed() {
        host.changed()
        if (sheet?.isShowing == true) shade?.refresh()
        if (pile.visibility != View.VISIBLE || note) return
        if (!stack.update(shown())) { hideCard(); return }
        val mine = answering
        if (mine != null && stack.now?.key != mine.key) {
            hideCard()
            host.tell("This message was opened on the phone. Open ${mine.app} to answer it")
        } else draw()
    }

    private fun appear() {
        draw()
        slideIn()
    }

    private fun slideIn() {
        if (pile.visibility == View.VISIBLE) return
        pile.visibility = View.VISIBLE
        pile.appeared()
        pile.translationY = -look.dp(80).toFloat(); pile.alpha = 0f
        pile.animate().translationY(0f).alpha(1f).setDuration(200).start()
    }

    private fun listenTo(notice: Notice) { if (aloud.key == notice.key) aloud.stop() else aloud.read(notice) }

    /** The card stays as long as it is read, and a little longer for the answer. */
    private fun readingChanged() {
        if (pile.visibility != View.VISIBLE) return
        draw()
        if (aloud.key == null) stay() else main.removeCallbacks(hide)
    }

    private fun stay() {
        main.removeCallbacks(hide)
        if (aloud.key != null || answering != null) return
        if (pile.visibility == View.VISIBLE && !fingerDown) main.postDelayed(hide, if (byHand) LOOKED_AT_MS else READING_MS)
    }

    fun hideCard() {
        main.removeCallbacks(hide)
        byHand = false
        if (pile.visibility != View.VISIBLE) return
        pile.animate().cancel()
        pile.visibility = View.GONE
        main.removeCallbacks(redraw)
        drawn = null
        news = emptySet()
        aloud.stop()
        if (answering != null) { answering = null; host.voice()?.close() }
    }

    private fun draw() {
        val notice = stack.now ?: return
        // A button that is replaced below a finger loses its tap.
        if (fingerDown) return
        // Another card: who swipes on has heard enough.
        if (aloud.key != null && aloud.key != notice.key) { aloud.stop(); return }
        val ways = CarNotices.ways(notice.key)
        val readable = notice.progress == Notice.NONE && notice.text.isNotBlank() && NoticeRules.textAllowed(activity)
        val many = stack.items.size
        val now = System.currentTimeMillis()
        val spoken = if (answering != null) host.voice()?.answer else null
        val next = listOf(notice, stack.at, many, count, wide, NoticeRules.ago(notice.time, now), notice.key in news, aloud.key == notice.key, spoken, ways?.icon, ways?.picture, readable)
        if (next == drawn) return
        drawn = next
        spoken?.leaveParent()
        spoken?.fit(((view.layoutParams?.width ?: 0) - look.dp(40)).coerceAtLeast(1))
        pile.below = (many - 1 - stack.at).coerceIn(0, 2)
        val card = faces.notice(notice, ways?.icon, ways?.picture?.takeIf { NoticeRules.textAllowed(activity) }, stack.at + 1, many, now, wide, notice.key in news, spoken,
            NoticeCards.Notices({ open(notice.key) }, if (count > 1) ::list else null, ::hideCard, host.voice()?.let { { answer(notice) } },
                { said -> reply(notice, said, suggested = true) }, { index -> act(notice, index) },
                if (readable) { { listenTo(notice) } } else null, aloud.key == notice.key))
        // Without a finger the same movement is offered as actions.
        if (stack.can(1)) card.accessible("Next notification") { pile.turn(1) }
        if (stack.can(-1)) card.accessible("Previous notification") { pile.turn(-1) }
        if (notice.clearable) card.accessible("Clear") { CarNotices.dismiss(listOf(notice.key)) }
        pile.show(card)
    }

    private fun View.accessible(label: String, run: () -> Unit) {
        addAccessibilityAction(label) { _, _ -> run(); true }
    }
    private fun View.addAccessibilityAction(label: String, run: (View, Any?) -> Boolean) =
        androidx.core.view.ViewCompat.addAccessibilityAction(this, label) { view, arguments -> run(view, arguments) }

    override fun open(key: String) {
        hideCard()
        host.open(CarNotices.ways(key)?.pkg ?: return, key)
    }

    private fun answer(notice: Notice) {
        val voice = host.voice() ?: return
        aloud.stop()
        // From the list: first the card of this one, because the words stand in it. So the driver sees whom they go to.
        if (pile.visibility != View.VISIBLE || stack.now?.key != notice.key) {
            stack.open(shown())
            if (!stack.show(notice.key)) stack.open(shown(), notice)
        }
        note = false
        byHand = true
        if (!voice.dictate(notice.who, { words -> reply(notice, words, suggested = false) }, ::answered)) return
        main.removeCallbacks(hide)
        answering = notice
        appear()
    }

    /** Nobody speaks any more: sent, given up, or nothing was heard. The buttons of the card come back. */
    private fun answered() {
        answering = null
        if (pile.visibility != View.VISIBLE || note) return
        draw(); stay()
    }

    private fun reply(notice: Notice, words: String, suggested: Boolean) {
        val sent = CarNotices.reply(activity, notice.key, words, suggested)
        host.tell(if (sent) "Sent to ${notice.who}" else "${notice.app} didn't take the answer. Open it to write there")
        if (sent) hideCard()
    }

    private fun act(notice: Notice, index: Int) {
        val action = CarNotices.ways(notice.key)?.actions?.getOrNull(index) ?: return
        if (action.actionIntent?.isActivity == true) { open(notice.key); return }
        if (!CarNotices.act(activity, action)) host.tell("${notice.app} didn't answer. Open it instead") else hideCard()
    }

    // ---------------------------------------------------------------- calls

    override fun calls(calls: List<CarCall>) {
        val before = this.calls.firstOrNull()
        this.calls = calls
        knob = -1
        val now = calls.firstOrNull()
        if (now == null) {
            control.over()
            listen(false)
            main.removeCallbacks(tick)
            callBox.removeAllViews(); callBox.visibility = View.GONE
            return
        }
        if (now.key != before?.key || now.state != before.state) largeUntil = SystemClock.elapsedRealtime() + LARGE_MS
        aloud.stop()
        if (ringing) hideCard()
        listen(true)
        drawCall()
        if (callBox.visibility != View.VISIBLE) {
            callBox.visibility = View.VISIBLE
            callBox.translationY = -look.dp(80).toFloat(); callBox.alpha = 0f
            callBox.animate().translationY(0f).alpha(1f).setDuration(200).start()
        }
    }

    private fun listen(on: Boolean) {
        if (on == (unwatchReach != null)) return
        unwatchReach?.invoke()
        unwatchReach = if (on) CarReachState.watch { main.post { if (unwatchReach != null) heard() } } else null
        elsewhere = ""
        if (on) sound.start() else sound.stop()
    }

    private fun heard() {
        val now = CarCallPolicy.heard(sound.status.state, CarReachState.now == CarReachState.Now.CONNECTING)
        if (now == elsewhere || calls.isEmpty()) return
        elsewhere = now
        knob = -1 // The buttons are new ones.
        drawCall()
    }

    private val length = look.text(18f, color = look.colors.text()).apply { fontFeatureSettings = "tnum"; maxLines = 1 }
    private var small = false
    private val tick = object : Runnable {
        override fun run() {
            val call = calls.firstOrNull() ?: return
            if (small != isSmall(call)) { drawCall(); return }
            count(call)
            main.postDelayed(this, 1_000)
        }
    }

    private fun isSmall(call: CarCall) = call.state == CarCall.State.RUNNING && SystemClock.elapsedRealtime() >= largeUntil

    /** In dp. */
    private val wide get() = ((view.layoutParams?.width ?: 0) / activity.resources.displayMetrics.density).toInt()
    private val narrow get() = wide in 1 until NoticeCards.NARROW_DP

    /** What a tap has begun. Some phones hand it to the app only seconds later, and the driver must see that it was taken. */
    private class Begun(val call: CarCall, val answer: Boolean, val until: Long)
    private var begun: Begun? = null

    private fun take(call: CarCall, answer: Boolean) {
        begun = Begun(call, answer, SystemClock.elapsedRealtime() + BEGUN_MS)
        count(call)
        if (answer) control.answer(call) else control.end(call)
    }

    private fun count(call: CarCall) {
        val doing = begun?.takeIf { CallRules.stays(it.call, listOf(call)) && SystemClock.elapsedRealtime() < it.until }
        val time = if (call.since > 0) CallRules.length(System.currentTimeMillis() - call.since) else "In call"
        val named = call.who != call.app
        val said = when {
            doing != null -> if (doing.answer) "Answering…" else if (call.state == CarCall.State.RINGING) "Declining…" else "Ending…"
            call.state == CarCall.State.RINGING -> if (!named) "Incoming call" else if (call.video) "${call.app} video call" else "${call.app} call"
            small || !named -> time
            else -> "${call.app}  ·  $time"
        }
        if (length.text.toString() != said) length.text = said
    }

    private fun drawCall() {
        main.removeCallbacks(tick)
        val call = calls.firstOrNull() ?: return
        small = isSmall(call)
        count(call)
        (length.parent as? ViewGroup)?.removeView(length)
        val ways = CarNotices.ways(call.key)
        val card = if (small) faces.smallCall(call, length) { largeUntil = SystemClock.elapsedRealtime() + LARGE_MS; drawCall() }
            else faces.call(call, ways?.icon, ways?.picture, control.isMuted, narrow, length, elsewhere, NoticeCards.Calls(
                open = { openCall(call) }, answer = { take(call, true) }, end = { take(call, false) },
                act = { index -> ways?.actions?.getOrNull(index)?.let { if (!CarNotices.act(activity, it)) openCall(call) } },
                mute = { if (!control.mute(!control.isMuted)) host.tell("This phone lets only the call app do that"); largeUntil = SystemClock.elapsedRealtime() + LARGE_MS; drawCall() }))
        callBox.removeAllViews()
        callBox.addView(card, FrameLayout.LayoutParams(if (small) -2 else -1, -2, Gravity.CENTER_HORIZONTAL))
        main.postDelayed(tick, 1_000)
    }

    private fun openCall(call: CarCall) = host.open(call.pkg, call.key)

    // ---------------------------------------------------------------- the knob and the keys of the car

    /** A call that rings and a card that the driver has asked for take the knob. Any other card leaves it to the app. */
    fun rotate(delta: Int): Boolean {
        if (delta == 0 || !host.ready()) return false
        if (ringing) { select(if (delta > 0) 1 else -1); return true }
        if (!byHand || pile.visibility != View.VISIBLE) return false
        pile.turn(if (delta > 0) 1 else -1); stay()
        return true
    }

    fun key(code: Int): Boolean {
        if (!host.ready()) return false
        val call = calls.firstOrNull()
        if (code == KeyEvent.KEYCODE_CALL && call != null && ringing) { take(call, true); return true }
        if (code == KeyEvent.KEYCODE_ENDCALL && call != null) { take(call, false); return true }
        if (ringing) when (code) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> select(1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> select(-1)
            // The first press only shows what is chosen: nobody takes a call by accident.
            in CONFIRM -> if (knob < 0) select(1) else buttons().getOrNull(knob)?.performClick()
            else -> return false
        } else if (byHand && pile.visibility == View.VISIBLE) when (code) {
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> { pile.turn(1); stay() }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT -> { pile.turn(-1); stay() }
            in CONFIRM -> if (answering != null) host.voice()?.confirm() else stack.now?.let { open(it.key) }
            else -> return false
        } else return false
        return true
    }

    fun back(): Boolean { if (!byHand || pile.visibility != View.VISIBLE) return false; hideCard(); return true }

    private fun buttons(): List<View> = ArrayList<View>().apply {
        fun collect(view: View) {
            if (view is ViewGroup) for (i in 0 until view.childCount) view.getChildAt(i).let { if (it.hasOnClickListeners()) add(it) else collect(it) }
        }
        (callBox.getChildAt(0) as? ViewGroup)?.let(::collect)
    }

    private fun select(by: Int) {
        val all = buttons()
        if (all.isEmpty()) return
        // First the one that takes the call.
        knob = if (knob < 0) all.size - 1 else (knob + by + all.size) % all.size
        all.forEachIndexed { i, button -> button.foreground = if (i != knob) look.ring(24f) else com.newera.launcher.ui.Ui.rounded(0, look.dp(24).toFloat()).apply {
            setStroke(look.dp(4), look.colors.accent()) } }
    }

    private companion object {
        val CONFIRM = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
        const val READING_MS = 6_000L
        const val LOOKED_AT_MS = 15_000L
        /** Android delivers a tap a moment after the finger has gone. */
        const val AFTER_TAP_MS = 120L
        const val LARGE_MS = 8_000L
        const val BEGUN_MS = 20_000L
    }
}
