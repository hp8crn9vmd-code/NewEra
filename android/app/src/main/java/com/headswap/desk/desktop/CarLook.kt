package com.headswap.desk.desktop

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.newera.launcher.core.Palette
import com.newera.launcher.ui.Ui

/**
 * The pieces of a sheet on the car screen, the same as on the rest of it: smoked glass on black with a lit edge, its letters
 * and targets, and the theme that was chosen for the launcher, Dark or Night.
 */
internal class CarLook(val context: Context, val colors: Palette = com.newera.launcher.settings.Prefs(context).palette().forProjection()) {
    private val density = context.resources.displayMetrics.density

    fun dp(value: Int) = (value * density + .5f).toInt()

    fun text(size: Float, strong: Boolean = false, color: Int = colors.text()) = TextView(context).apply {
        textSize = size
        typeface = Ui.font(context, strong)
        setTextColor(color)
        includeFontPadding = false
        // Arabic letters come from another font with higher lines. The name of an app stands at the same height with both.
        isFallbackLineSpacing = false
        setPadding(0, dp(3), 0, dp(3))
        ellipsize = TextUtils.TruncateAt.END
        maxLines = 1
        // NewEra does not mirror its pages, and then Android looks at the gravity only, not at the alignment of the text.
        @android.annotation.SuppressLint("RtlHardcoded")
        gravity = Gravity.LEFT
    }

    fun picture(icon: Int, tint: Int = colors.text()) = ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(tint)
        scaleType = ImageView.ScaleType.FIT_CENTER
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** A symbol on glass. */
    fun button(icon: Int, label: String, inset: Int, radius: Float, action: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(colors.text())
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = label
        tooltipText = label
        setPadding(dp(inset), dp(inset), dp(inset), dp(inset))
        background = pressableGlass(radius)
        foreground = ring(radius)
        setOnClickListener { action() }
    }

    fun glass(radius: Float): Drawable = Ui.projectionPanel(context, colors, radius)
    fun pressableGlass(radius: Float): Drawable = Ui.projectionButton(context, colors, radius)
    fun ring(radius: Float): Drawable = Ui.focusRing(context, radius, colors)

    fun row() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER_VERTICAL
    }

    fun column() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
    }
}
