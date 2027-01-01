package com.headswap.desk.desktop

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.headswap.desk.ui.InterfaceDesign
import com.newera.launcher.core.Palette
import com.newera.launcher.ui.IconLight
import com.newera.launcher.ui.ProjectionGlass
import com.newera.launcher.ui.Ui
import kotlin.math.roundToInt

/**
 * The six places of the desktop: three beside each other on a wide screen, two on an upright one. An app stands on a plate
 * of glass in which the dots are seen again. While the person carries an app, the free places show where it can go.
 */
internal class DesktopBoard(context: Context, private val colors: Palette, private val strong: Typeface,
    private val surface: (View, ProjectionGlass) -> Drawable, private val picture: (ImageView, DesktopAppCatalog.Entry) -> Unit,
    private val open: (DesktopAppCatalog.Entry) -> Unit, private val hold: (View, DesktopAppCatalog.Entry) -> Unit) : ViewGroup(context) {

    /** A place, with an app or as a frame. */
    private inner class Spot : LinearLayout(context) {
        var entry: DesktopAppCatalog.Entry? = null
        val icon = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val name = TextView(context).apply {
            setTextColor(colors.text())
            typeface = strong
            gravity = Gravity.CENTER_HORIZONTAL
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        private val glass = Ui.projectionPanel(context, colors, InterfaceDesign.RADIUS_DP.toFloat())
        val plate = surface(this, glass)
        fun show(app: DesktopAppCatalog.Entry?) {
            entry = app
            name.text = app?.label
            if (app == null) { icon.setImageDrawable(null); return }
            picture(icon, app)
            glass.setReflection(IconLight.of(icon.drawable))
        }
        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            addView(icon, LayoutParams(0, 0))
            addView(name, LayoutParams(-1, -2).apply { topMargin = dp(10) })
            descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        }
    }

    private val spots = List(DesktopSpots.COUNT) { Spot() }
    private var carried: String? = null
    private var aimed = -1

    init { for (spot in spots) addView(spot); show(List(DesktopSpots.COUNT) { null }) }

    /** The apps that stand here, from place to place, each with its view. */
    val shown get() = spots.mapNotNull { spot -> spot.entry?.takeIf { it.key != carried }?.let { it to (spot as View) } }

    fun show(entries: List<DesktopAppCatalog.Entry?>) {
        spots.forEachIndexed { place, spot -> spot.show(entries[place]) }
        paint()
    }

    /** The person carries this app. It leaves its place, and the free ones show. */
    fun carry(key: String?) {
        carried = key
        aimed = -1
        paint()
    }

    fun aim(place: Int) {
        if (aimed == place) return
        aimed = place
        paint()
    }

    private fun paint() = spots.forEachIndexed { place, spot ->
        val entry = spot.entry?.takeIf { it.key != carried }
        val carrying = carried != null
        spot.visibility = if (entry != null || carrying) VISIBLE else GONE
        spot.icon.visibility = if (entry != null) VISIBLE else INVISIBLE
        spot.name.visibility = spot.icon.visibility
        spot.contentDescription = entry?.label ?: "Free place"
        // An empty part of the desktop lets the finger through to the dots.
        spot.setOnClickListener(entry?.let { app -> OnClickListener { open(app) } })
        spot.setOnLongClickListener(entry?.let { app -> OnLongClickListener { hold(spot, app); true } })
        spot.isClickable = entry != null
        spot.isLongClickable = entry != null
        spot.isFocusable = entry != null
        spot.background = when {
            carrying && place == aimed -> frame(colors.accentDim(), 0)
            carrying && entry == null -> frame(Color.TRANSPARENT, 8)
            entry != null -> spot.plate
            else -> null
        }
    }

    private fun frame(fill: Int, dash: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(InterfaceDesign.RADIUS_DP).toFloat()
        setStroke(dp(2), this@DesktopBoard.colors.accent(), dp(dash).toFloat(), dp(dash).toFloat())
    }

    /** The place nearest to this point of the window, or -1 beside the board. */
    fun near(windowX: Float, windowY: Float): Int {
        val at = IntArray(2)
        getLocationInWindow(at)
        return DesktopLayoutPolicy.spotAt(windowX - at[0], windowY - at[1], width, height)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec); val height = MeasureSpec.getSize(heightSpec)
        val area = DesktopLayoutPolicy.spot(0, width, height)
        val gap = dp(GAP_DP)
        val w = minOf(area.width - gap, dp(MOST_WIDTH_DP)).coerceAtLeast(0)
        val h = minOf(area.height - gap, dp(MOST_HEIGHT_DP)).coerceAtLeast(0)
        val text = NAME_SP * resources.configuration.fontScale.coerceAtMost(1.3f)
        for (spot in spots) {
            spot.name.textSize = text / resources.configuration.fontScale
            val icon = minOf(dp(ICON_DP), w * 3 / 5, h - dp(10) - 3 * spot.name.lineHeight).coerceAtLeast(0)
            if (spot.icon.layoutParams.width != icon) spot.icon.layoutParams = LinearLayout.LayoutParams(icon, icon)
            spot.setPadding(dp(8), 0, dp(8), 0)
            spot.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) = spots.forEachIndexed { place, spot ->
        val area = DesktopLayoutPolicy.spot(place, r - l, b - t)
        val x = area.left + (area.width - spot.measuredWidth) / 2; val y = area.top + (area.height - spot.measuredHeight) / 2
        spot.layout(x, y, x + spot.measuredWidth, y + spot.measuredHeight)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private companion object {
        const val GAP_DP = 12
        const val MOST_WIDTH_DP = 220
        const val MOST_HEIGHT_DP = 220
        const val ICON_DP = 112
        const val NAME_SP = 21f
    }
}
