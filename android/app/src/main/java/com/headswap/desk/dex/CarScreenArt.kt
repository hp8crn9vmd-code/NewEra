package com.headswap.desk.dex

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import com.newera.launcher.core.Palette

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
        canvas.part(0f, 0f, 160f, 90f, FRAME, 5f)
        canvas.part(2f, 2f, 156f, 86f, GROUND, 4f)
        when (kind) {
            Kind.ANDROID_DESKTOP -> {
                canvas.part(26f, 2f, 1.5f, 86f, FRAME, 0f)
                for (i in 0..3) canvas.part(8f, 11f + i * 19f, 12f, 12f, if (i == 0) Palette.DARK.accent else APPS[i], 2f)
                for (row in 0..1) for (column in 0..3) {
                    val x = 38f + column * 29f
                    val y = 13f + row * 36f
                    canvas.part(x, y, 20f, 20f, APPS[(row * 4 + column + 2) % APPS.size], 3f)
                    canvas.part(x + 2f, y + 24f, 16f, 3f, LINE, 1.5f)
                }
            }
            Kind.LAUNCHER -> {
                val look = Palette.DARK
                for (column in 0..2) for (row in 0..1) {
                    val x = 9f + column * 52f
                    val y = 8f + row * 35f
                    canvas.part(x, y, 7f, 7f, look.text, 1.5f)
                    canvas.part(x, y + 17f, floatArrayOf(24f, 30f, 20f, 27f, 33f, 22f)[column * 2 + row], 5f, look.text, 1f)
                }
                for (x in floatArrayOf(54f, 106f)) canvas.part(x, 2f, 1f, 70f, look.line, 0f)
                for (y in floatArrayOf(36.5f, 72f)) canvas.part(2f, y, 156f, 1f, look.line, 0f)
                canvas.part(9f, 76f, 9f, 9f, look.accent, 1.5f)
                for (i in 0..2) canvas.part(27f + i * 14f, 77f, 7f, 7f, look.textMuted, 1.5f)
                canvas.part(134f, 78f, 17f, 5f, look.text, 1f)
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
        val FRAME = Palette.DARK.line
        val GROUND = Palette.DARK.bg
        const val PANEL = 0xff555555.toInt()
        const val RAISED = 0xff6e6e6e.toInt()
        val LINE = Palette.DARK.textMuted
        val APPS = intArrayOf(0xffc9c9c9.toInt(), 0xff9d9d9d.toInt(), 0xffb4b4b4.toInt(), 0xffe3e3e3.toInt(), 0xffa8a8a8.toInt())
    }
}
