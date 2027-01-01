package com.headswap.desk.desktop

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.widget.ImageView
import com.newera.launcher.core.Palette

/**
 * One place of the dock. A bar at the edge marks the app on the screen, a dot one that is open behind it, and a thin line
 * starts the next group of apps.
 */
internal class DesktopDockIcon(context: Context) : ImageView(context) {
    var open = false
        set(value) { if (field != value) { field = value; invalidate() } }
    var running = false
        set(value) { if (field != value) { field = value; invalidate() } }
    var startsGroup = false
        set(value) { if (field != value) { field = value; invalidate() } }
    /** A symbol over the picture, such as Pause over an album cover. */
    var symbol: Drawable? = null
        set(value) { if (field !== value) { field = value; invalidate() } }

    /** Whether a button has something to do now. One without stays at its place, dim. */
    var active: Boolean
        get() = isEnabled
        set(value) { isEnabled = value; imageAlpha = if (value) 255 else IDLE_ALPHA }

    private val colors = Palette.DARK.forProjection()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val density = resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        symbol?.let {
            val picture = minOf(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom)
            val size = (picture * .5f).toInt()
            // A dark glass disc keeps the symbol clear on any cover, and the cover stays in sight around it.
            paint.color = 0xb80a0b0d.toInt()
            canvas.drawCircle(width / 2f, height / 2f, picture * .36f, paint)
            it.setBounds((width - size) / 2, (height - size) / 2, (width + size) / 2, (height + size) / 2)
            it.draw(canvas)
        }
        if (running && !open) {
            paint.color = colors.textMuted()
            canvas.drawCircle(4 * density, height / 2f, 2.5f * density, paint)
        }
        if (open) {
            paint.color = colors.accent()
            val bar = 4 * density
            val left = density
            canvas.drawRoundRect(left, height * .25f, left + bar, height * .75f, bar / 2, bar / 2, paint)
        }
        if (startsGroup) {
            paint.color = colors.outline()
            canvas.drawRect(width * .26f, 0f, width * .74f, maxOf(1f, density), paint)
        }
    }

    override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name

    private companion object { const val IDLE_ALPHA = 76 }
}
