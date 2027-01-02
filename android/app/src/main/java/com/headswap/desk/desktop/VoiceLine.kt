package com.headswap.desk.desktop

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import com.newera.launcher.R
import com.newera.launcher.core.Palette
import com.newera.launcher.ui.Ui

/**
 * The words that NewEra hears, with their buttons. Either a panel above the bar, or the answer inside the card of a
 * notification, in the place of the buttons of the card, so that nothing ever lies over them. Where there is no room beside
 * the words, the buttons stand below them.
 */
internal class VoiceLine(context: Context, private val colors: Palette, private val card: Boolean, on: Buttons) : LinearLayout(context) {
    /** [again]: one more sentence for the same words. */
    class Buttons(val keyboard: (() -> Unit)?, val cancel: () -> Unit, val send: () -> Unit, val again: (() -> Unit)?)

    private val wave = VoiceWave(context, colors).apply {
        contentDescription = "Say more"
        on.again?.let { more -> setOnClickListener { more() } }
        isClickable = false
    }
    private val text = NewestWords(context).apply {
        textSize = if (card) 20f else 23f
        typeface = Ui.font(context, true)
        includeFontPadding = false
        setPadding(0, dp(6), 0, dp(6))
    }
    private val keys = on.keyboard?.let { button(R.drawable.nl_keyboard, "Keyboard", it) }
    private val cancel = button(R.drawable.nl_close, "Cancel", on.cancel)
    /** The only button that lets words out of the car, and it looks like it. */
    private val send = button(R.drawable.nl_send, "Send", on.send).apply {
        imageTintList = ColorStateList.valueOf(colors.onAccent())
        background = RippleDrawable(ColorStateList.valueOf(0x55ffffff), Ui.rounded(colors.accent(), dp(RADIUS).toFloat()), Ui.rounded(-1, dp(RADIUS).toFloat()))
    }
    private val said = row()
    private val buttons = row()
    private var arranged: Boolean? = null

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        background = Ui.projectionPanel(context, colors, if (card) 20f else 28f, colors.accent()).apply { setLight(if (card) .1f else .06f, .5f) }
        isClickable = true // A tap beside a button must not reach what lies below.
        visibility = View.GONE
        arrange(false)
    }

    /** A card that is too high for the screen takes lines away. */
    var lines: Int
        get() = text.maxLines
        set(value) { if (text.maxLines != value) text.maxLines = value }

    /** [width]: what there is, in pixels. */
    fun fit(width: Int) { if (width > 0) arrange(width < dp(NARROW_DP)) }

    private fun arrange(narrow: Boolean) {
        if (arranged == narrow) return
        arranged = narrow
        removeAllViews(); said.removeAllViews(); buttons.removeAllViews()
        orientation = if (narrow) VERTICAL else HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val side = dp(if (card) 60 else 76)
        if (card) setPadding(dp(4), dp(4), dp(6), dp(if (narrow) 8 else 4)) else setPadding(dp(10), dp(6), dp(8), dp(if (narrow) 10 else 6))
        // A card grows with the message, so that the driver sees all that is going to be sent.
        text.maxLines = if (card) CARD_LINES else if (narrow) 3 else 2
        said.minimumHeight = side
        said.addView(wave, LayoutParams(side, side))
        said.addView(text, LayoutParams(0, -2, 1f).apply { leftMargin = dp(8); rightMargin = dp(8) })
        for (button in listOfNotNull(keys, cancel, send)) buttons.addView(button,
            (if (narrow) LayoutParams(0, dp(60), 1f) else LayoutParams(side, dp(if (card) 56 else 68))).apply { leftMargin = dp(4); rightMargin = dp(4) })
        addView(said, if (narrow) LayoutParams(-1, -2) else LayoutParams(0, -2, 1f))
        addView(buttons, LayoutParams(if (narrow) -1 else -2, -2))
    }

    fun show(message: String, words: Boolean, busy: Boolean, unsent: Boolean, typing: Boolean) {
        text.words = message
        text.setTextColor(if (words) colors.text() else colors.textMuted())
        wave.busy = busy
        wave.isClickable = unsent && wave.hasOnClickListeners()
        wave.importantForAccessibility = if (wave.isClickable) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
        send.visibility = if (unsent) View.VISIBLE else View.GONE
        keys?.visibility = if (typing) View.VISIBLE else View.GONE
        visibility = View.VISIBLE
    }

    fun level(value: Float) { wave.level = value }

    /** A card is made anew when its notification changes. What is being spoken moves over to the new one. */
    fun leaveParent() { (parent as? ViewGroup)?.removeView(this) }

    private fun row() = LinearLayout(context).apply {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun button(icon: Int, label: String, action: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        contentDescription = label
        tooltipText = label
        imageTintList = ColorStateList.valueOf(colors.text())
        scaleType = ImageView.ScaleType.FIT_CENTER
        val inset = dp(if (card) 16 else 19)
        setPadding(inset, inset, inset, inset)
        background = Ui.projectionButton(context, colors, RADIUS.toFloat())
        foreground = Ui.focusRing(context, RADIUS.toFloat(), colors)
        setOnClickListener { action() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    companion object {
        const val CARD_LINES = 5
        /** Below this the words would stand in a column of single letters. */
        private const val NARROW_DP = 440
        private const val RADIUS = 18
    }
}
