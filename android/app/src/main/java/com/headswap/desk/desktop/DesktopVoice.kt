package com.headswap.desk.desktop

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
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
    /** Words for NewEra itself, such as "open WhatsApp". True if it has followed them. */
    private val command: (String) -> Boolean,
    /** Words that no open app can take. */
    private val withoutApp: (String) -> Unit,
    private val tell: (String) -> Unit,
) : VoiceEar.Events {
    class Target(val label: String, val screen: VoiceScreen)
    private enum class State { OFF, LISTENING, WRITING, UNSENT }

    private val colors = Palette.DARK.forProjection()
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "newera-voice").apply { isDaemon = true } }
    private val ear = VoiceEar(activity, this)
    private var state = State.OFF
    private var run = 0
    private var aim: Target? = null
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
        if (state == State.WRITING) return
        close()
        if (!ready()) return
        aim = target()
        conversation = false
        state = State.LISTENING
        val mine = ++run
        show(aim?.let { it.label } ?: "Say an app or what to look for", words = false)
        ear.listen(VoiceLanguage.spoken(DexPrefs(activity).voiceLanguage, VoiceEar.phoneLanguages()))
        if (state != State.LISTENING) return
        // While the driver speaks: what does this app take?
        aim?.let { app -> worker.execute {
            val kind = runCatching { app.screen.fields()?.let(VoiceRoute::pick)?.kind }.getOrNull()
            main.post { if (run == mine) conversation = kind == ScreenField.Kind.MESSAGE
                if (run == mine && state == State.LISTENING && !heardWords) show(invitation(kind, app.label), words = false) }
        } }
    }

    fun close() {
        run++
        main.removeCallbacks(hideUnsent)
        state = State.OFF
        aim = null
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

    private fun show(message: String, words: Boolean) {
        heardWords = words
        text.text = message
        text.setTextColor(if (words) colors.text() else colors.textMuted())
        wave.busy = state == State.WRITING
        send.visibility = if (state == State.UNSENT) View.VISIBLE else View.GONE
        cancel.visibility = if (state == State.WRITING) View.INVISIBLE else View.VISIBLE
        view.visibility = View.VISIBLE
    }

    override fun level(value: Float) { wave.level = value }

    override fun heard(words: String, complete: Boolean) {
        if (state != State.LISTENING) return
        if (!complete) { show(words, words = true); return }
        val app = aim
        if (!ready()) { close(); return }
        if (app == null) { close(); withoutApp(words); return }
        // In a conversation the same words may be a message.
        if (!conversation && command(words)) { close(); return }
        state = State.WRITING
        val mine = ++run
        show(words, words = true)
        worker.execute {
            val result = runCatching { VoiceDelivery(app.screen).deliver(words) }
                .onFailure { AppLog.i("VOICE: the words did not reach the app: ${it.javaClass.simpleName}", false) }.getOrNull()
            main.post { if (run == mine) delivered(app, words, result) }
        }
    }

    private fun delivered(app: Target, words: String, result: VoiceDelivery.Result?) {
        when (result) {
            VoiceDelivery.Result.MESSAGE -> {
                state = State.UNSENT
                show(words, words = true)
                main.postDelayed(hideUnsent, UNSENT_MS)
            }
            VoiceDelivery.Result.SEARCHED, VoiceDelivery.Result.WRITTEN -> close()
            VoiceDelivery.Result.NO_PLACE -> { close(); tell("${app.label} shows no search and no text field here") }
            null -> { close(); tell("“$words” didn't reach ${app.label}. Try again") }
        }
    }

    private fun sendMessage() {
        val app = aim ?: return
        if (state != State.UNSENT || !ready()) return
        main.removeCallbacks(hideUnsent)
        state = State.WRITING
        val mine = ++run
        show(text.text.toString(), words = true)
        worker.execute {
            val sent = runCatching { VoiceDelivery(app.screen).send() }.getOrDefault(false)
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

        fun invitation(kind: ScreenField.Kind?, app: String) = when (kind) {
            ScreenField.Kind.SEARCH, ScreenField.Kind.SEARCH_BUTTON -> "Search in $app"
            ScreenField.Kind.MESSAGE -> "Write a message in $app"
            ScreenField.Kind.TEXT -> "Write in $app"
            else -> app
        }
    }
}
