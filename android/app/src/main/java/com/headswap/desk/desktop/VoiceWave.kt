package com.headswap.desk.desktop

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import com.newera.launcher.R
import com.newera.launcher.core.Palette

/** The microphone. Its ring grows with the voice, so the driver sees that somebody listens. */
internal class VoiceWave(context: Context, private val colors: Palette) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val microphone = context.getDrawable(R.drawable.nl_mic)!!.mutate().apply { setTint(colors.bg()) }
    private var drawn = 0f
    /** 0..1 */
    var level = 0f
        set(value) { field = value; invalidate() }
    /** Nobody listens at the moment. */
    var busy = false
        set(value) { field = value; level = 0f }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(canvas: Canvas) {
        // Rises at once and falls slowly, like a level meter.
        drawn = maxOf(level, drawn - .06f)
        val x = width / 2f; val y = height / 2f
        val disc = minOf(x, y) * .62f
        paint.color = colors.accent()
        paint.alpha = 56
        canvas.drawCircle(x, y, disc + (minOf(x, y) - disc) * (.18f + .82f * drawn), paint)
        paint.alpha = if (busy) 120 else 255
        canvas.drawCircle(x, y, disc, paint)
        val half = (disc * .56f).toInt()
        microphone.setBounds(x.toInt() - half, y.toInt() - half, x.toInt() + half, y.toInt() + half)
        microphone.draw(canvas)
        if (drawn > level) postInvalidateOnAnimation()
    }
}
