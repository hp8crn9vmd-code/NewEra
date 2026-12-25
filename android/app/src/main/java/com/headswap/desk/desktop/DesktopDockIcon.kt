package com.headswap.desk.desktop

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.widget.ImageView
import com.headswap.desk.ui.InterfaceDesign

/** One place of the dock. A bar at the edge marks the open app, a thin line starts the suggested apps. */
internal class DesktopDockIcon(context: Context) : ImageView(context) {
    var open = false
        set(value) { if (field != value) { field = value; invalidate() } }
    var startsSuggestions = false
        set(value) { if (field != value) { field = value; invalidate() } }
    /** A symbol over the picture, such as Pause over an album cover. */
    var symbol: Drawable? = null
        set(value) { if (field !== value) { field = value; invalidate() } }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        symbol?.let {
            val picture = minOf(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom)
            val size = (picture * .62f).toInt()
            paint.color = 0x66000000
            val left = (width - picture) / 2f; val top = (height - picture) / 2f
            canvas.drawRoundRect(left, top, left + picture, top + picture, InterfaceDesign.RADIUS_DP * density, InterfaceDesign.RADIUS_DP * density, paint)
            it.setBounds((width - size) / 2, (height - size) / 2, (width + size) / 2, (height + size) / 2)
            it.draw(canvas)
        }
        if (open) {
            paint.color = InterfaceDesign.ACCENT
            val bar = 4 * density
            canvas.drawRoundRect(-bar, height * .24f, bar, height * .76f, bar, bar, paint)
        }
        if (startsSuggestions) {
            paint.color = InterfaceDesign.OUTLINE
            canvas.drawRect(width * .26f, 0f, width * .74f, maxOf(1f, density), paint)
        }
    }

    override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
}
