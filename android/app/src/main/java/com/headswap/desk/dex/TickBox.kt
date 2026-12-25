package com.headswap.desk.dex

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import com.newera.launcher.core.Palette

/**
 * The small square of a list: an outline, or orange with a check. It is the switch, the mark of a chosen value and the
 * mark of something done, so that one sign means yes everywhere.
 *
 * [target] is the square that a finger may touch; the box stands at its end, halfway up.
 */
internal class TickBox(private val look: Palette, private val density: Float, private val target: Float = SIZE,
    private val always: Boolean = false) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.SQUARE; strokeJoin = Paint.Join.MITER }
    private val path = Path()
    private val ticked get() = always || android.R.attr.state_checked in state

    override fun getIntrinsicWidth() = (target * density).toInt()
    override fun getIntrinsicHeight() = intrinsicWidth
    override fun isStateful() = !always
    override fun onStateChange(state: IntArray): Boolean { invalidateSelf(); return true }

    override fun draw(canvas: Canvas) {
        val size = SIZE * density
        val x = bounds.right - size
        val y = bounds.exactCenterY() - size / 2
        val line = 1.5f * density
        if (!ticked) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = line
            paint.color = look.text
            canvas.drawRoundRect(x + line / 2, y + line / 2, x + size - line / 2, y + size - line / 2, RADIUS * density, RADIUS * density, paint)
            return
        }
        paint.style = Paint.Style.FILL
        paint.color = look.accent
        canvas.drawRoundRect(x, y, x + size, y + size, RADIUS * density, RADIUS * density, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f * density
        paint.color = look.onAccent
        path.rewind()
        path.moveTo(x + size * .27f, y + size * .52f)
        path.lineTo(x + size * .43f, y + size * .68f)
        path.lineTo(x + size * .74f, y + size * .34f)
        canvas.drawPath(path, paint)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        const val SIZE = 24f
        private const val RADIUS = 3f
    }
}
