package com.headswap.desk.desktop

import android.app.Activity
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import com.headswap.desk.AppLog
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.voice.CarKeyboard
import com.headswap.desk.voice.FieldTap
import com.headswap.desk.voice.ScreenField
import com.headswap.desk.voice.SpokenCommand
import com.headswap.desk.voice.VoiceDelivery
import com.headswap.desk.voice.VoiceEar
import com.headswap.desk.voice.VoiceLanguage
import com.headswap.desk.voice.VoiceRoute
import com.headswap.desk.voice.VoiceScreen
import com.newera.launcher.core.Palette
import java.util.concurrent.Executors

/**
 * The voice search of the car screen, one for Android Desktop and the launcher. It listens, finds out whether the
 * open app waits for a search or for a message, and writes the words there. Main thread only.
 */
internal class DesktopVoice(
    private val activity: Activity,
    private val ready: () -> Boolean,
    /** The app that the driver sees, or null on Home and in the app list. */
    private val target: () -> Target?,
    /** Words for NewEra itself, such as "open WhatsApp": what was understood, and what else it may have been. True if it has followed them. */
    private val command: (List<String>) -> Boolean,
    /** "Open Maps" and nothing else: nobody writes that to a friend. True if the app opens. */
    private val open: (String) -> Boolean,
    /** Words that no open app can take. */
    private val withoutApp: (List<String>) -> Unit,
    private val tell: (String) -> Unit,
    /** Where the open app lies in the parent of [sheet]. */
    private val area: () -> Rect?,
    /** The keyboard for the search among the apps. */
    private val type: () -> Unit,
) : VoiceEar.Events {
    class Target(val key: String?, val label: String, val screen: VoiceScreen)
    private enum class State { OFF, LISTENING, WRITING, UNSENT }

    private val colors = Palette.DARK.forProjection()
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "newera-voice").apply { isDaemon = true } }
    private val ear = VoiceEar(activity, this)
    private var state = State.OFF
    /** Changes with everything that is begun or ended. Read by the worker too, which stops when it is no longer meant. */
    @Volatile private var run = 0
    /** An app is being opened for the words. That takes up to [OPENING_MS]. */
    private var opening = false
    /** What the app showed while the driver spoke. */
    private var seen: List<ScreenField>? = null
    private var aim: Target? = null
    /** The answer to a notification: no app gets these words, and they are seen in the card. */
    private class Letter(val to: String, val send: (String) -> Unit, val ended: () -> Unit)
    private var letter: Letter? = null
    /** What has been said for it so far. Every other sentence is added. */
    private var written = ""
    private val hideUnsent = Runnable { if (state == State.UNSENT) leave() }

    /** The keyboard that [sheet] covers. The words belong to its field. null: [view] is shown, and the app is looked through. */
    private var over: CarKeyboard? = null
    /** A tap that may open a text field, and the [run] it belongs to. */
    private var tap: FieldTap? = null
    private var tapRun = 0
    private var coveredAt = 0L
    /** Speaking did not work. Until then a tap opens the keyboard, as without NewEra. */
    private var restUntil = 0L
    private val followApp = object : Runnable {
        override fun run() {
            if (over == null) return
            if (target()?.key != aim?.key) close() else main.postDelayed(this, FOLLOW_MS)
        }
    }

    val view = VoiceLine(activity, colors, card = false, VoiceLine.Buttons({ close(); type() }, ::close, ::sendMessage, null)).apply { translationZ = dp(10).toFloat() }
    /** The same inside a card. Whoever asks for an answer with [dictate] gives it a place. */
    val answer by lazy { VoiceLine(activity, colors, card = true, VoiceLine.Buttons(null, ::close, ::sendMessage, ::sayMore)) }

    /** In place of the keyboard, after a tap on a text field. */
    val sheet = VoiceSheet(activity, colors, keyboard = ::close, cancel = ::leave, send = ::sendMessage, more = ::sayMore)

    val active get() = state != State.OFF

    /** The microphone button on the screen, and the voice button of the car. */
    fun toggle() {
        if (state == State.LISTENING) { leave(); return }
        // Words that are being written are on their way. An app that does not open is no reason to wait.
        if (state == State.WRITING && !opening) return
        close()
        if (!ready()) return
        aim = target()
        seen = null
        val mine = begin(aim?.label ?: "Say the name of an app")
        if (state != State.LISTENING) return
        // While the driver speaks: what does this app take?
        aim?.let { app -> worker.execute {
            val fields = runCatching { app.screen.fields() }.getOrNull()
            val kind = fields?.let(VoiceRoute::pick)?.kind
            main.post {
                if (run != mine) return@post
                seen = fields
                conversation = kind == ScreenField.Kind.MESSAGE
                invited = invitation(kind, app.label)
                if (state == State.LISTENING && listening && !heardWords) show(invited, words = false)
            }
        } }
    }

    /**
     * The driver has tapped the open app. If that opens a text field, NewEra listens at once, and the words go into this
     * field. A password is never spoken, and somebody who types already goes on typing.
     */
    fun tapped() {
        if (over != null) {
            // The driver does something in the app. The words stay there, and the keyboard is there to correct them.
            if (state == State.UNSENT || state == State.LISTENING && SystemClock.elapsedRealtime() - coveredAt > SETTLED_MS) close()
            return
        }
        tap?.let { if (tapRun == run) { it.again(); return } }
        if (state != State.OFF || SystemClock.elapsedRealtime() < restUntil || !ready() || !DexPrefs(activity).voiceOnTap || !VoiceEar.free(activity)) return
        val app = target() ?: return
        val mine = ++run
        val watch = FieldTap(Meant(app.screen, mine))
        tap = watch; tapRun = mine
        worker.execute {
            val keyboard = runCatching { watch.await { run == mine } }.getOrNull()
            main.post {
                if (run != mine) return@post
                tap = null
                if (keyboard != null && state == State.OFF && ready()) listenOver(app, keyboard)
            }
        }
    }

    private fun listenOver(app: Target, keyboard: CarKeyboard) {
        AppLog.i("VOICE: a tap opened a field, ${keyboard.field?.kind}, keyboard ${keyboard.height} %", false)
        aim = app
        over = keyboard
        seen = listOfNotNull(keyboard.field)
        coveredAt = SystemClock.elapsedRealtime()
        main.postDelayed(followApp, FOLLOW_MS)
        val mine = begin(invitation(keyboard.field?.kind, app.label), letter = keyboard.field?.kind == ScreenField.Kind.MESSAGE)
        if (state != State.LISTENING) return
        // While the driver speaks: a field that does not say what it is for stands beside a send button, or has a name.
        if (keyboard.field?.kind == ScreenField.Kind.TEXT) worker.execute {
            val kind = runCatching { keyboard.kind(app.screen::fields) }.getOrNull()?.takeIf { it != ScreenField.Kind.TEXT } ?: return@execute
            main.post {
                if (run != mine) return@post
                over = keyboard.copy(field = keyboard.field.copy(kind = kind))
                invited = invitation(kind, app.label)
                if (state == State.LISTENING && listening && !heardWords) show(invited, words = false)
            }
        }
    }

    /** One more sentence for the same message. */
    private fun sayMore() {
        letter?.let {
            if (state != State.UNSENT || !ready()) return
            main.removeCallbacks(hideUnsent)
            begin(written, letter = true)
            return
        }
        val app = aim ?: return
        val keyboard = over ?: return
        if (state != State.UNSENT || !ready()) return
        main.removeCallbacks(hideUnsent)
        listenOver(app, keyboard)
    }

    /** The driver is done with the field, so the keyboard goes too. It stays covered until it is gone. */
    fun leave() {
        val app = aim
        if (over == null || app == null || leaving) { close(); return }
        main.removeCallbacks(hideUnsent)
        ear.stop()
        leaving = true
        state = State.WRITING
        val mine = ++run
        worker.execute {
            runCatching { app.screen.hideKeyboard() }
            main.post { if (run == mine) close() }
        }
    }
    private var leaving = false

    private fun begin(invitation: String, letter: Boolean = false): Int {
        conversation = false
        state = State.LISTENING
        val mine = ++run
        invited = invitation
        show("One moment", words = false)
        val choice = DexPrefs(activity)
        ear.listen(VoiceLanguage.spoken(choice.voiceLanguage, VoiceEar.phoneLanguages(), VoiceEar.keyboardLanguages(activity)),
            choice.voiceMicrophone.ears(choice.voiceHeardByCar), letter)
        return mine
    }

    /**
     * The answer to a notification, spoken into [answer]. It goes to [send] only after the driver has seen the words and
     * tapped "Send". [ended]: nobody speaks any more, whatever the reason. False if it could not begin.
     */
    fun dictate(name: String, send: (String) -> Unit, ended: () -> Unit): Boolean {
        close()
        if (!ready()) return false
        written = ""
        letter = Letter(name, send, ended)
        begin("Reply to $name", letter = true)
        return letter != null
    }

    /** Next time the microphone that has worked comes first. */
    override fun through(car: Boolean) { DexPrefs(activity).voiceHeardByCar = car }

    override fun recording() {
        if (state != State.LISTENING || listening) return
        listening = true
        if (!heardWords) show(invited, words = false)
    }

    override fun again() {
        if (state != State.LISTENING) return
        listening = false
        show("One moment", words = false)
    }

    /** Searches for [words] in an app that is just being opened, as soon as it shows a place for them. */
    fun writeWhenOpen(key: String, label: String, words: String) {
        close()
        state = State.WRITING
        opening = true
        val mine = ++run
        show(words, words = true)
        val until = SystemClock.elapsedRealtime() + OPENING_MS
        fun look() {
            if (run != mine) return
            val app = target()?.takeIf { it.key == key }
            when {
                !ready() -> close()
                app != null -> worker.execute {
                    val result = runCatching { VoiceDelivery(Meant(app.screen, mine), search = true).apply { awaitPage(FIRST_PAGE_MS) }.deliver(words) }.getOrNull()
                    main.post {
                        if (run != mine) return@post
                        // The first page of many apps is only a picture. The one with the search follows.
                        if (result in NOT_YET && SystemClock.elapsedRealtime() < until) main.postDelayed(::look, AGAIN_MS)
                        else { aim = app; delivered(app, words, result) } // "Send" needs to know the app.
                    }
                }
                SystemClock.elapsedRealtime() < until -> main.postDelayed(::look, AGAIN_MS)
                else -> { close(); tell("$label didn't open in time. Try again") }
            }
        }
        main.postDelayed(::look, AGAIN_MS)
    }

    fun close() {
        run++
        main.removeCallbacks(hideUnsent)
        main.removeCallbacks(followApp)
        over = null
        tap = null
        leaving = false
        state = State.OFF
        aim = null
        val spoken = letter
        letter = null
        seen = null
        listening = false
        opening = false
        ear.stop()
        view.visibility = View.GONE
        sheet.visibility = View.GONE
        if (spoken != null) { answer.visibility = View.GONE; spoken.ended() }
    }

    fun destroy() { close(); worker.shutdownNow() }

    /** Above the bar of the launcher, and never wider than a glance. */
    fun place(width: Int, barHeight: Int) {
        val params = view.layoutParams as? FrameLayout.LayoutParams ?: return
        val wide = minOf(dp(760), width - 2 * dp(16)).coerceAtLeast(1)
        val bottom = barHeight + dp(16)
        if (params.width != wide || params.bottomMargin != bottom) {
            params.width = wide; params.bottomMargin = bottom
            params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            view.layoutParams = params
            view.fit(wide)
        }
        cover()
    }

    private fun cover() {
        val keyboard = over ?: return
        area()?.let { sheet.cover(VoiceSheet.place(it, keyboard.height, activity.resources.displayMetrics.density)) }
    }

    private var heardWords = false
    private var shownWords = ""
    private var conversation = false
    /** The phone records. Until then the panel asks for a moment, so that no word gets lost. */
    private var listening = false
    private var invited = ""

    private fun show(message: String, words: Boolean) {
        heardWords = words
        shownWords = message
        val busy = state == State.WRITING || state == State.LISTENING && !listening
        if (over != null) {
            cover()
            sheet.show(message, words, busy, unsent = state == State.UNSENT)
            view.visibility = View.GONE
            return
        }
        (if (letter != null) answer else view).show(message, words, busy, unsent = state == State.UNSENT,
            typing = state == State.LISTENING && aim == null && letter == null)
    }

    override fun level(value: Float) { when { over != null -> sheet.level(value); letter != null -> answer.level(value); else -> view.level(value) } }

    override fun heard(words: String, complete: Boolean, others: List<String>) {
        if (state != State.LISTENING) return
        if (!complete) { listening = true; show(if (letter == null) words else "$written $words".trim(), words = true); return }
        restUntil = 0
        val app = aim
        if (!ready()) { close(); return }
        if (letter != null) { unsent("$written $words".trim()); return }
        // What was spoken into a tapped field is text and never a command.
        if (over != null && app != null) { write(app, words); return }
        val all = listOf(words) + others
        if (app == null) { close(); withoutApp(all.map { SpokenCommand.addressed(it) ?: it }); return }
        val meant = all.mapNotNull { SpokenCommand.addressed(it) }
        if (conversation && meant.isEmpty() && open(words)) { if (state == State.LISTENING) close(); return }
        if (conversation && meant.isEmpty()) {
            // In a conversation other words may be a message. Only "Send" is not one, as long as there is something to send.
            if (SpokenCommand.send(words) && seen.orEmpty().any { it.kind == ScreenField.Kind.SEND }) { state = State.UNSENT; show(words, words = true); sendMessage(); return }
        } else if (command(meant.ifEmpty { all })) { if (state == State.LISTENING) close(); return }
        write(app, words)
    }

    private fun unsent(words: String) {
        written = words
        state = State.UNSENT
        show(words, words = true)
        main.postDelayed(hideUnsent, UNSENT_MS)
    }

    private fun write(app: Target, words: String) {
        val earlier = seen
        val here = over
        state = State.WRITING
        val mine = ++run
        show(words, words = true)
        worker.execute {
            val result = runCatching { VoiceDelivery(Meant(app.screen, mine), earlier).run {
                if (here == null) deliver(words) else deliverHere(words, here.field?.kind).also { if (it != VoiceDelivery.Result.MESSAGE) putKeyboardAway() }
            } }
                .onFailure { AppLog.i("VOICE: the words did not reach the app: ${it.javaClass.simpleName}", false) }.getOrNull()
            main.post { if (run == mine) delivered(app, words, result) }
        }
    }

    /** The open app, until the driver cancels: from then on nothing is tapped and nothing is written. */
    private inner class Meant(private val screen: VoiceScreen, private val mine: Int) : VoiceScreen {
        private fun still() = check(run == mine) { "Cancelled" }
        override fun fields(): List<ScreenField>? { still(); return screen.fields() }
        override fun tap(field: ScreenField) { still(); screen.tap(field) }
        override fun press(key: VoiceScreen.Key): Boolean { still(); return screen.press(key) }
        override fun open(door: VoiceScreen.Door, words: String): Boolean { still(); return screen.open(door, words) }
        override fun clipboard(words: String?) { if (words != null) still(); screen.clipboard(words) }
        override fun pause(millis: Long) { still(); screen.pause(millis) }
        override fun keyboard(): CarKeyboard? { still(); return screen.keyboard() }
        override fun hideKeyboard() { still(); screen.hideKeyboard() }
    }

    private fun delivered(app: Target, words: String, result: VoiceDelivery.Result?) {
        opening = false
        when (result) {
            VoiceDelivery.Result.MESSAGE -> {
                state = State.UNSENT
                show(words, words = true)
                main.postDelayed(hideUnsent, UNSENT_MS)
            }
            VoiceDelivery.Result.SEARCHED, VoiceDelivery.Result.WRITTEN -> close()
            VoiceDelivery.Result.NO_PLACE -> { close(); tell("${app.label} shows no search and no text field here") }
            VoiceDelivery.Result.CHOOSE -> { close(); tell("Tap the field in ${app.label} where the words belong, then speak again") }
            VoiceDelivery.Result.UNREADABLE -> { close(); tell("${app.label} didn't say where it takes words. Tap its text field, then speak again") }
            null -> { close(); tell("“$words” didn't reach ${app.label}. Try again") }
        }
    }

    /** The knob of the car presses what stands in front: the words that wait are sent. */
    fun confirm() { if (state == State.UNSENT) sendMessage() }

    private fun sendMessage() {
        letter?.let { if (state == State.UNSENT) { val words = written; close(); it.send(words) }; return }
        val app = aim ?: return
        if (state != State.UNSENT || !ready()) return
        main.removeCallbacks(hideUnsent)
        state = State.WRITING
        val mine = ++run
        val here = over != null
        show(shownWords, words = true)
        worker.execute {
            val sent = runCatching { VoiceDelivery(Meant(app.screen, mine)).run { send().also { if (here && it) putKeyboardAway() } } }.getOrDefault(false)
            main.post { if (run == mine) { close(); if (!sent) tell("Send it in ${app.label}: its button wasn't found") } }
        }
    }

    override fun failed(problem: VoiceEar.Problem) {
        if (state != State.LISTENING) return
        val here = over != null
        // One more sentence was wanted and did not come. What was said before it is still there.
        if (letter != null && written.isNotEmpty()) { ear.stop(); listening = false; unsent(written); tell(problem.message); return }
        close()
        if (!here) { tell(problem.message); return }
        // The keyboard is there instead. Whoever said nothing wants to type, and needs no message over the keys.
        when (problem) {
            VoiceEar.Problem.SILENCE -> return
            VoiceEar.Problem.UNCLEAR, VoiceEar.Problem.CALL -> Unit
            VoiceEar.Problem.NETWORK -> restUntil = SystemClock.elapsedRealtime() + 60_000
            else -> restUntil = SystemClock.elapsedRealtime() + REST_MS
        }
        tell(problem.message)
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density + .5f).toInt()

    companion object {
        private const val UNSENT_MS = 20_000L
        private const val OPENING_MS = 15_000L
        private const val FIRST_PAGE_MS = 4_000L
        private const val AGAIN_MS = 500L
        private const val FOLLOW_MS = 300L
        /** A double tap on a field means the field, not the end of speaking. */
        private const val SETTLED_MS = 1_200L
        private const val REST_MS = 5 * 60_000L
        private val NOT_YET = setOf(VoiceDelivery.Result.NO_PLACE, VoiceDelivery.Result.UNREADABLE)

        fun invitation(kind: ScreenField.Kind?, app: String) = when (kind) {
            ScreenField.Kind.SEARCH, ScreenField.Kind.SEARCH_BUTTON -> "Search in $app"
            ScreenField.Kind.MESSAGE -> "Write a message in $app"
            ScreenField.Kind.TEXT -> "Write in $app"
            ScreenField.Kind.NUMBER -> "Say the number for $app"
            else -> app
        }
    }
}
