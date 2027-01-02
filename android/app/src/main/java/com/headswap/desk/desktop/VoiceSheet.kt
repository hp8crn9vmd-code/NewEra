package com.headswap.desk.desktop

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.newera.launcher.R
import com.newera.launcher.core.Palette
import com.newera.launcher.ui.Ui

/**
 * Takes the place of the keyboard while the driver speaks into a field of the open app. The keyboard is still there below,
 * so the app has made room for it and keeps its field in sight, and one tap brings it to the front.
 */
internal class VoiceSheet(context: Context, private val colors: Palette, keyboard: () -> Unit, cancel: () -> Unit, send: () -> Unit,
    more: () -> Unit) : LinearLayout(context) {
    private val wave = VoiceWave(context, colors).apply { contentDescription = "Say more"; setOnClickListener { more() } }
    private val text = TextView(context).apply {
        textSize = 26f
        typeface = Ui.font(context, true)
        ellipsize = TextUtils.TruncateAt.START // The newest words count.
        gravity = Gravity.CENTER_VERTICAL
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val said = LinearLayout(context).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR; gravity = Gravity.CENTER_VERTICAL }
    private val keys = button(R.drawable.nl_keyboard, "Keyboard", colors.text(), keyboard)
    private val stop = button(R.drawable.nl_close, "Cancel", colors.text(), cancel)
    private val sends = button(R.drawable.nl_send, "Send", colors.accent(), send)
    private val buttons = LinearLayout(context).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
    private var flat: Boolean? = null

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        // Not a single key shines through.
        background = LayerDrawable(arrayOf(ColorDrawable(colors.bg()),
            InsetDrawable(Ui.projectionPanel(context, colors, 24f, colors.accent()).apply { setLight(.06f, .5f) }, dp(6))))
        setPadding(dp(16), dp(12), dp(16), dp(14))
        isClickable = true // A tap beside a button must not reach a key.
        translationZ = dp(10).toFloat()
        visibility = View.GONE
        said.addView(wave)
        said.addView(text, LayoutParams(0, -1, 1f).apply { leftMargin = dp(12); rightMargin = dp(8) })
        addView(said)
        addView(buttons)
        listOf(keys, stop, sends).forEach { buttons.addView(it) }
    }

    fun show(message: String, words: Boolean, busy: Boolean, unsent: Boolean) {
        text.text = message
        text.setTextColor(if (words) colors.text() else colors.textMuted())
        wave.busy = busy
        wave.isClickable = unsent
        wave.importantForAccessibility = if (unsent) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
        sends.visibility = if (unsent) View.VISIBLE else View.GONE
        visibility = View.VISIBLE
    }

    fun level(value: Float) { wave.level = value }

    /** Exactly over the keyboard. A low one leaves room for a single row. */
    fun cover(place: Rect) {
        val params = layoutParams as? FrameLayout.LayoutParams ?: return
        if (params.width != place.width() || params.height != place.height() || params.leftMargin != place.left || params.topMargin != place.top) {
            params.gravity = Gravity.TOP or Gravity.LEFT
            params.width = place.width(); params.height = place.height()
            params.leftMargin = place.left; params.topMargin = place.top
            layoutParams = params
        }
        val row = place.height() < dp(LOWEST_DP)
        if (row == flat) return
        flat = row
        orientation = if (row) HORIZONTAL else VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        text.maxLines = if (row) 2 else 3
        wave.layoutParams = LayoutParams(dp(if (row) 76 else 104), dp(if (row) 76 else 104))
        said.layoutParams = if (row) LayoutParams(0, -1, 1f) else LayoutParams(-1, 0, 1f)
        buttons.layoutParams = if (row) LayoutParams(-2, dp(76)) else LayoutParams(-1, dp(72)).apply { topMargin = dp(8) }
        for (button in listOf(keys, stop, sends)) {
            button.getChildAt(1).visibility = if (row) View.GONE else View.VISIBLE
            button.layoutParams = (if (row) LayoutParams(dp(76), -1) else LayoutParams(0, -1, 1f)).apply { leftMargin = dp(4); rightMargin = dp(4) }
        }
    }

    private fun button(icon: Int, label: String, color: Int, action: () -> Unit) = LinearLayout(context).apply {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER
        contentDescription = label
        background = Ui.projectionButton(context, colors, 18f)
        isFocusable = true
        addView(ImageView(context).apply { setImageResource(icon); imageTintList = ColorStateList.valueOf(color) }, LayoutParams(dp(28), dp(28)))
        addView(TextView(context).apply {
            text = label
            textSize = 18f
            typeface = Ui.font(context, true)
            setTextColor(color)
            maxLines = 1
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(-2, -2).apply { leftMargin = dp(10) })
        setOnClickListener { action() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    companion object {
        /** Below this there is no room for the words above the buttons. */
        private const val LOWEST_DP = 190
        /** A keyboard that does not tell its height is about this high, in percent of the app. */
        private const val USUAL_PERCENT = 45
        private const val LEAST_DP = 104

        /** Where the keyboard is, in the window of an app that lies at [app]. */
        fun place(app: Rect, percent: Int, density: Float): Rect {
            val height = (app.height() * (if (percent > 0) percent else USUAL_PERCENT) / 100).coerceIn(minOf((LEAST_DP * density).toInt(), app.height()), app.height())
            return Rect(app.left, app.bottom - height, app.right, app.bottom)
        }
    }
}
