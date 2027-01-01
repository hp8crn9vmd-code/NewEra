package com.headswap.desk.dex

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import com.headswap.desk.ui.InterfaceDesign
import com.newera.launcher.core.IconTint

/** A small drawing of a car screen, so that a choice shows what it does. Drawn on a 160 x 90 grid. */
internal class CarScreenArt(val kind: Kind) : Drawable() {
    enum class Kind { ANDROID_DESKTOP, LAUNCHER, SAMSUNG_DEX, OTHER }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private fun Canvas.part(x: Float, y: Float, w: Float, h: Float, color: Int, radius: Float = 3f) {
        paint.color = color
        box.set(x, y, x + w, y + h)
        drawRoundRect(box, radius, radius, paint)
    }

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 160f, bounds.height() / 90f)
        canvas.part(0f, 0f, 160f, 90f, FRAME, 9f)
        canvas.part(2f, 2f, 156f, 86f, GROUND, 7f)
        when (kind) {
            Kind.ANDROID_DESKTOP -> {
                canvas.part(6f, 6f, 20f, 78f, InterfaceDesign.SURFACE, 5f)
                for (i in 0..3) canvas.part(10f, 11f + i * 18f, 12f, 12f, APPS[i], 4f)
                // The dots of the desktop.
                for (dot in 0 until DOTS.count) {
                    val x = DOTS.x(dot, 0f); val y = DOTS.y(dot, 0f); val size = 1.4f + 3.6f * DOTS.size(dot)
                    if (x in 4f..118f && y in 3f..76f) canvas.part(33f + x - size / 2, 6f + y - size / 2, size, size,
                        IconTint.tone(PANEL, APPS[if (x + y < 100) 0 else 2], DOTS.light(dot, 0f).toDouble().coerceIn(.3, .95)), size / 2)
                }
            }
            Kind.LAUNCHER -> {
                for (column in 0..2) for (row in 0..1) {
                    val x = 7f + column * 49.5f
                    val y = 7f + row * 32f
                    val color = APPS[column * 2 + row]
                    canvas.part(x, y, 47f, 29.5f, IconTint.tone(PANEL, color, .06), 5f)
                    canvas.part(x + 17f, y + 5f, 13f, 13f, color, 4f)
                    canvas.part(x + 14f, y + 21.5f, 19f, 3f, LINE, 1.5f)
                }
                canvas.part(8f, 73f, 11f, 11f, RAISED, 3.5f)
                for (i in 0..2) canvas.part(26f + i * 14f, 74f, 9f, 9f, APPS[i * 2 % APPS.size], 3f)
                canvas.part(135f, 76f, 17f, 4f, LINE, 2f)
            }
            Kind.SAMSUNG_DEX -> {
                canvas.part(14f, 9f, 74f, 50f, PANEL, 4f)
                canvas.part(14f, 9f, 74f, 8f, FRAME, 4f)
                canvas.part(66f, 20f, 78f, 50f, RAISED, 4f)
                canvas.part(66f, 20f, 78f, 8f, LINE, 4f)
                canvas.part(2f, 77f, 156f, 11f, PANEL, 4f)
                for (i in 0..4) canvas.part(52f + i * 12f, 79f, 7f, 7f, APPS[i], 2f)
            }
            Kind.OTHER -> {
                canvas.part(8f, 8f, 144f, 50f, PANEL, 5f)
                canvas.part(16f, 16f, 40f, 34f, RAISED, 4f)
                canvas.part(64f, 20f, 56f, 5f, LINE, 2f)
                canvas.part(64f, 32f, 36f, 5f, FRAME, 2f)
                for (i in 0..3) canvas.part(8f + i * 37f, 64f, 33f, 18f, PANEL, 5f)
            }
        }
        canvas.restoreToCount(save)
    }

    override fun getIntrinsicWidth() = -1
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        val DOTS = com.headswap.desk.desktop.DotDrift(122f, 79f, 12f, 7)
        val FRAME = InterfaceDesign.OUTLINE
        val GROUND = InterfaceDesign.BACKGROUND
        val PANEL = InterfaceDesign.SURFACE_RAISED
        val RAISED = InterfaceDesign.OUTLINE
        val LINE = InterfaceDesign.MUTED
        val APPS = intArrayOf(0xff4fd39a.toInt(), 0xff5b9dff.toInt(), 0xffffbe55.toInt(), 0xffff7d8a.toInt(), 0xffa58bff.toInt(), 0xff4cc9d9.toInt())
    }
}
