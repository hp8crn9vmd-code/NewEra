package com.headswap.desk.desktop

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.headswap.desk.AppLog
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.voice.ScreenField
import com.headswap.desk.voice.SpokenCommand
import com.headswap.desk.voice.VoiceDelivery
import com.headswap.desk.voice.VoiceEar
import com.headswap.desk.voice.VoiceLanguage
import com.headswap.desk.voice.VoiceRoute
import com.headswap.desk.voice.VoiceScreen
import com.newera.launcher.R
import com.newera.launcher.core.Palette
import com.newera.launcher.ui.Ui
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
    /** Who gets the words instead of an app. */
    private var answer: ((String) -> Unit)? = null
    private val hideUnsent = Runnable { if (state == State.UNSENT) close() }

    private val text = TextView(activity).apply {
        textSize = 23f
        typeface = Ui.font(activity, true)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.START // The newest words count.
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val wave = Wave()
    private val send = button(R.drawable.nl_send, "Send") { sendMessage() }.apply { imageTintList = ColorStateList.valueOf(colors.accent()) }
    private val cancel = button(R.drawable.nl_close, "Cancel") { close() }
    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.projectionPanel(activity, colors, 28f, colors.accent()).apply { setLight(.06f, .5f) }
        setPadding(dp(10), dp(6), dp(6), dp(6))
        minimumHeight = dp(92)
        isClickable = true // A tap beside a button must not reach the app below.
        translationZ = dp(10).toFloat()
        visibility = View.GONE
        addView(wave, LinearLayout.LayoutParams(dp(76), dp(76)))
        addView(text, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8); rightMargin = dp(8) })
        addView(send, LinearLayout.LayoutParams(dp(76), dp(76)))
        addView(cancel, LinearLayout.LayoutParams(dp(76), dp(76)))
    }

    val active get() = state != State.OFF

    /** The microphone button on the screen, and the voice button of the car. */
    fun toggle() {
        if (state == State.LISTENING) { close(); return }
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

    private fun begin(invitation: String): Int {
        conversation = false
        state = State.LISTENING
        val mine = ++run
        invited = invitation
        show("One moment", words = false)
        val choice = DexPrefs(activity)
        ear.listen(VoiceLanguage.spoken(choice.voiceLanguage, VoiceEar.phoneLanguages(), VoiceEar.keyboardLanguages(activity)),
            choice.voiceMicrophone.ears(choice.voiceHeardByCar))
        return mine
    }

    /** The answer to a notification. It goes to [send] only after the driver has seen the words and tapped "Send". */
    fun dictate(name: String, send: (String) -> Unit) {
        close()
        if (!ready()) return
        answer = send
        begin("Reply to $name")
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
        state = State.OFF
        aim = null
        answer = null
        seen = null
        listening = false
        opening = false
        ear.stop()
        view.visibility = View.GONE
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
        }
    }

    private var heardWords = false
    private var conversation = false
    /** The phone records. Until then the panel asks for a moment, so that no word gets lost. */
    private var listening = false
    private var invited = ""

    private fun show(message: String, words: Boolean) {
        heardWords = words
        text.text = message
        text.setTextColor(if (words) colors.text() else colors.textMuted())
        wave.busy = state == State.WRITING || state == State.LISTENING && !listening
        send.visibility = if (state == State.UNSENT) View.VISIBLE else View.GONE
        view.visibility = View.VISIBLE
    }

    override fun level(value: Float) { wave.level = value }

    override fun heard(words: String, complete: Boolean, others: List<String>) {
        if (state != State.LISTENING) return
        if (!complete) { listening = true; show(words, words = true); return }
        val app = aim
        if (!ready()) { close(); return }
        if (answer != null) { state = State.UNSENT; show(words, words = true); main.postDelayed(hideUnsent, UNSENT_MS); return }
        val all = listOf(words) + others
        if (app == null) { close(); withoutApp(all.map { SpokenCommand.addressed(it) ?: it }); return }
        val meant = all.mapNotNull { SpokenCommand.addressed(it) }
        if (conversation && meant.isEmpty() && open(words)) { if (state == State.LISTENING) close(); return }
        if (conversation && meant.isEmpty()) {
            // In a conversation other words may be a message. Only "Send" is not one, as long as there is something to send.
            if (SpokenCommand.send(words) && seen.orEmpty().any { it.kind == ScreenField.Kind.SEND }) { state = State.UNSENT; show(words, words = true); sendMessage(); return }
        } else if (command(meant.ifEmpty { all })) { if (state == State.LISTENING) close(); return }
        val earlier = seen
        state = State.WRITING
        val mine = ++run
        show(words, words = true)
        worker.execute {
            val result = runCatching { VoiceDelivery(Meant(app.screen, mine), earlier).deliver(words) }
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

    private fun sendMessage() {
        answer?.let { send -> if (state == State.UNSENT) { val words = text.text.toString(); close(); send(words) }; return }
        val app = aim ?: return
        if (state != State.UNSENT || !ready()) return
        main.removeCallbacks(hideUnsent)
        state = State.WRITING
        val mine = ++run
        show(text.text.toString(), words = true)
        worker.execute {
            val sent = runCatching { VoiceDelivery(Meant(app.screen, mine)).send() }.getOrDefault(false)
            main.post { if (run == mine) { close(); if (!sent) tell("Send it in ${app.label}: its button wasn't found") } }
        }
    }

    override fun failed(problem: VoiceEar.Problem) {
        if (state != State.LISTENING) return
        close()
        tell(problem.message)
    }

    private fun button(icon: Int, label: String, action: () -> Unit) = ImageButton(activity).apply {
        setImageResource(icon)
        contentDescription = label
        imageTintList = ColorStateList.valueOf(colors.text())
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(23), dp(23), dp(23), dp(23))
        background = Ui.pill(activity, colors)
        setOnClickListener { action() }
    }

    /** The microphone. Its ring grows with the voice, so the driver sees that somebody listens. */
    private inner class Wave : View(activity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val microphone = activity.getDrawable(R.drawable.nl_mic)!!.mutate().apply { setTint(colors.bg()) }
        private var drawn = 0f
        var level = 0f
            set(value) { field = value; invalidate() }
        var busy = false
            set(value) { field = value; level = 0f }

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onDraw(canvas: Canvas) {
            // Rises at once and falls slowly, like a level meter.
            drawn = maxOf(level, drawn - .06f)
            val x = width / 2f; val y = height / 2f
            val disc = minOf(x, y) * .62f
            paint.color = colors.accent()
            paint.alpha = 56
            canvas.drawCircle(x, y, disc + (minOf(x, y) - disc) * (.18f + .82f * drawn), paint)
            paint.alpha = if (busy) 120 else 255
            canvas.drawCircle(x, y, disc, paint)
            val half = (disc * .56f).toInt()
            microphone.setBounds(x.toInt() - half, y.toInt() - half, x.toInt() + half, y.toInt() + half)
            microphone.draw(canvas)
            if (drawn > level) postInvalidateOnAnimation()
        }
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density + .5f).toInt()

    companion object {
        private const val UNSENT_MS = 20_000L
        private const val OPENING_MS = 15_000L
        private const val FIRST_PAGE_MS = 4_000L
        private const val AGAIN_MS = 500L
        private val NOT_YET = setOf(VoiceDelivery.Result.NO_PLACE, VoiceDelivery.Result.UNREADABLE)

        fun invitation(kind: ScreenField.Kind?, app: String) = when (kind) {
            ScreenField.Kind.SEARCH, ScreenField.Kind.SEARCH_BUTTON -> "Search in $app"
            ScreenField.Kind.MESSAGE -> "Write a message in $app"
            ScreenField.Kind.TEXT -> "Write in $app"
            else -> app
        }
    }
}
