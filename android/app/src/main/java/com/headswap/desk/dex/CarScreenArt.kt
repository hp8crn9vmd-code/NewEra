package com.headswap.desk.dex

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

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
                canvas.part(6f, 6f, 20f, 78f, PANEL, 5f)
                for (i in 0..3) canvas.part(10f, 11f + i * 18f, 12f, 12f, APPS[i], 4f)
                for (row in 0..1) for (column in 0..3) {
                    val x = 38f + column * 29f
                    val y = 13f + row * 36f
                    canvas.part(x, y, 20f, 20f, APPS[(row * 4 + column + 2) % APPS.size], 7f)
                    canvas.part(x + 2f, y + 24f, 16f, 3f, LINE, 1.5f)
                }
            }
            Kind.LAUNCHER -> {
                canvas.part(8f, 8f, 60f, 36f, PANEL, 5f)
                canvas.part(14f, 14f, 13f, 13f, APPS[0], 4f)
                canvas.part(14f, 34f, 34f, 4f, LINE, 2f)
                canvas.part(73f, 8f, 79f, 36f, PANEL, 5f)
                canvas.part(79f, 13f, 26f, 26f, APPS[4], 4f)
                canvas.part(111f, 17f, 34f, 4f, LINE, 2f)
                canvas.part(111f, 27f, 22f, 4f, FRAME, 2f)
                for (i in 0..2) canvas.part(8f + i * 49f, 49f, 46f, 17f, PANEL, 5f)
                for (i in 0..2) canvas.part(12f + i * 49f, 52f, 11f, 11f, APPS[(i + 1) % APPS.size], 4f)
                canvas.part(6f, 72f, 148f, 13f, PANEL, 5f)
                for (i in 0..4) canvas.part(46f + i * 14f, 74f, 9f, 9f, APPS[i], 3f)
                canvas.part(134f, 77f, 14f, 3f, LINE, 1.5f)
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
        val FRAME = 0xff4a5d6d.toInt()
        val GROUND = 0xff0f161d.toInt()
        val PANEL = 0xff243240.toInt()
        val RAISED = 0xff34475a.toInt()
        val LINE = 0xff8fa3b4.toInt()
        val APPS = intArrayOf(0xff66b58f.toInt(), 0xff6f9fd8.toInt(), 0xffe0a85e.toInt(), 0xffd97f7a.toInt(), 0xff9a86d6.toInt())
    }
}
