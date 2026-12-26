package com.headswap.desk.dex

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import com.headswap.desk.reserve.ReservePolicy
import com.newera.launcher.ui.Ui
import kotlin.math.cos
import kotlin.math.sin

/**
 * The drive time as an instrument: an arc with one part for each video that fits, and what is left in the middle. The arc
 * and the figure are the same fact, so nothing else on the page repeats it.
 */
internal class ReserveGauge(context: Context, private val left: () -> Long) : View(context) {
    private val density = resources.displayMetrics.density
    private val scaled = density * resources.configuration.fontScale
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 11 * density }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = density; strokeCap = Paint.Cap.ROUND }
    private val figure = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.font(context, false); textAlign = Paint.Align.CENTER }
    private val word = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.font(context, false); textAlign = Paint.Align.CENTER; letterSpacing = 0.18f; color = NewEraPalette.textSecondary }
    private var metal: Shader? = null
    /** The figure in the last picture. */
    private var drawn = ""
    private val second = object : Runnable {
        override fun run() {
            // While no trip runs the time stands still, and so does the picture.
            val text = ReservePolicy.clock(left())
            if (text != drawn) { describe(); invalidate() }
            postDelayed(this, (left() % 1000).let { if (it == 0L) 1000 else it })
        }
    }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES; describe() }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        removeCallbacks(second)
        if (isVisible) second.run()
    }

    private fun describe() {
        val text = ReservePolicy.text(left()).let { "Drive time, $it left" }
        if (contentDescription != text) contentDescription = text
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost((WIDTH_DP * density).toInt())
        // The arc is open below, so the circle does not need its whole height.
        setMeasuredDimension(width, (width / 2f * (1 + sin(Math.toRadians(BELOW.toDouble())).toFloat()) + 2 * density).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        metal = LinearGradient(0f, h.toFloat(), w.toFloat(), 0f, intArrayOf(METAL_DARK, NewEraPalette.accent, METAL_DARK, NewEraPalette.accent),
            floatArrayOf(0f, 0.35f, 0.65f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val time = left()
        val low = time < ReservePolicy.HOUR
        val part = time.toFloat() / ReservePolicy.MAX
        val x = width / 2f
        val y = width / 2f
        val start = 180f - BELOW
        val sweep = 180f + 2 * BELOW

        val outer = width / 2f - density
        for (i in 0..TICKS) {
            val at = i.toFloat() / TICKS
            val angle = Math.toRadians((start + sweep * at).toDouble())
            val dx = cos(angle).toFloat(); val dy = sin(angle).toFloat()
            tick.color = if (at <= part && time > 0) NewEraPalette.textSecondary else NewEraPalette.outline
            canvas.drawLine(x + dx * (outer - 6 * density), y + dy * (outer - 6 * density), x + dx * outer, y + dy * outer, tick)
        }

        val radius = outer - 20 * density
        val count = (ReservePolicy.MAX / ReservePolicy.VIDEO).toInt()
        // The round ends reach into the gaps, so these are measured from the middle of the ends.
        val end = Math.toDegrees((arc.strokeWidth / 2 / radius).toDouble()).toFloat()
        val gap = 2 * end + 2.5f
        val length = (sweep - 2 * end - gap * (count - 1)) / count
        for (i in 0 until count) {
            val from = start + end + i * (length + gap)
            arc.shader = null
            arc.color = NewEraPalette.surfaceRaised
            canvas.drawArc(x - radius, y - radius, x + radius, y + radius, from, length, false, arc)
            val filled = (part * count - i).coerceIn(0f, 1f)
            if (filled <= 0f) continue
            if (low) arc.color = NewEraPalette.warning else arc.shader = metal
            canvas.drawArc(x - radius, y - radius, x + radius, y + radius, from, maxOf(length * filled, 0.5f), false, arc)
        }

        val room = 2 * (radius - arc.strokeWidth / 2) - 30 * density
        val text = ReservePolicy.clock(time)
        drawn = text
        figure.color = if (low) NewEraPalette.warning else NewEraPalette.textPrimary
        figure.textSize = 42 * scaled
        // Every digit gets the same room, so the figure stands still while the seconds run.
        var digit = figure.measureText("0")
        var colon = figure.measureText(":") * 1.15f
        val wide = text.count { it != ':' } * digit + text.count { it == ':' } * colon
        if (wide > room) { val fit = room / wide; figure.textSize *= fit; digit *= fit; colon *= fit }
        val middle = y - (figure.ascent() + figure.descent()) / 2
        var at = x - (text.count { it != ':' } * digit + text.count { it == ':' } * colon) / 2
        for (c in text) {
            val space = if (c == ':') colon else digit
            canvas.drawText(c.toString(), at + space / 2, if (c == ':') middle - figure.textSize * 0.06f else middle, figure)
            at += space
        }
        word.textSize = 11 * scaled
        val wordRoom = room * 0.8f
        word.measureText(BELOW_TEXT).let { if (it > wordRoom) word.textSize *= wordRoom / it }
        canvas.drawText(ABOVE_TEXT, x, middle + figure.ascent() - 6 * density, word)
        canvas.drawText(BELOW_TEXT, x, middle + figure.descent() + 14 * density, word)
    }

    private companion object {
        const val WIDTH_DP = 264
        /** How far the arc reaches below the middle, in degrees. */
        const val BELOW = 27f
        const val TICKS = 60
        const val ABOVE_TEXT = "DRIVE TIME"
        const val BELOW_TEXT = "REMAINING"
        val METAL_DARK = 0xFF9AA1AB.toInt()
    }
}
