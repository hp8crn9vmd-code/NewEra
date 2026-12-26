package com.headswap.desk.dex

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.SweepGradient
import android.view.View
import com.headswap.desk.reserve.ReservePolicy
import com.newera.launcher.ui.Ui
import kotlin.math.cos
import kotlin.math.sin

/**
 * The drive time as an instrument: a dial from 0 to 30 hours with a line for each hour and a figure for each video, and
 * what is left in its middle. [offered] is what the button below would add; the dial shows it as a faint part of the arc.
 */
internal class ReserveGauge(context: Context, private val left: () -> Long, private val offered: () -> Long) : View(context) {
    private val density = resources.displayMetrics.density
    private val scaled = density * resources.configuration.fontScale
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 7 * density }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val figure = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.font(context, true) }
    private val word = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.font(context, false); textAlign = Paint.Align.CENTER }
    /** The figure and the offer in the last picture. */
    private var drawn: Pair<String, Long>? = null
    private val second = object : Runnable {
        override fun run() {
            // While no trip runs the time stands still, and so does the picture.
            if ((ReservePolicy.clock(left()) to offered()) != drawn) { describe(); invalidate() }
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
        val text = "${ReservePolicy.text(left())} left of ${ReservePolicy.MAX / ReservePolicy.HOUR} hours"
        if (contentDescription != text) contentDescription = text
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost((WIDTH_DP * density).toInt())
        // The dial is open below, so the circle does not need its whole height.
        setMeasuredDimension(width, (width / 2f * (1 + sin(Math.toRadians(BELOW.toDouble())).toFloat()) + 8 * density).toInt())
    }

    /** Brushed platinum: dark where the time begins, light where it stands. */
    private fun metal(middle: Float, end: Float) = SweepGradient(middle, middle,
        intArrayOf(METAL_DARK, NewEraPalette.accent, NewEraPalette.accent, METAL_DARK, METAL_DARK),
        floatArrayOf(0f, end, end + 0.04f, end + 0.08f, 1f)).apply {
        setLocalMatrix(Matrix().apply { setRotate(180f - BELOW, middle, middle) })
    }

    override fun onDraw(canvas: Canvas) {
        val time = left()
        val offer = offered()
        val low = time < ReservePolicy.HOUR
        val part = time.toFloat() / ReservePolicy.MAX
        val middle = width / 2f
        val radius = middle - arc.strokeWidth / 2 - 2 * density
        fun angle(at: Float) = 180f - BELOW + (180f + 2 * BELOW) * at
        fun x(at: Float, r: Float) = middle + cos(Math.toRadians(angle(at).toDouble())).toFloat() * r
        fun y(at: Float, r: Float) = middle + sin(Math.toRadians(angle(at).toDouble())).toFloat() * r
        fun part(from: Float, to: Float) = canvas.drawArc(middle - radius, middle - radius, middle + radius, middle + radius,
            angle(from), maxOf(angle(to) - angle(from), 0.1f), false, arc)

        arc.shader = null
        arc.color = NewEraPalette.surfaceRaised
        part(0f, 1f)
        if (offer > 0) {
            arc.color = NewEraPalette.outline
            part(part, ((time + offer).toFloat() / ReservePolicy.MAX).coerceAtMost(1f))
        }
        if (time > 0) {
            if (low) arc.color = NewEraPalette.warning else arc.shader = metal(middle, maxOf((180f + 2 * BELOW) * part / 360f, 0.01f))
            part(0f, part)
        }

        val hours = (ReservePolicy.MAX / ReservePolicy.HOUR).toInt()
        val each = (ReservePolicy.VIDEO / ReservePolicy.HOUR).toInt()
        val outer = radius - arc.strokeWidth / 2 - 7 * density
        word.textSize = 11 * density * resources.configuration.fontScale.coerceAtMost(1.15f)
        word.letterSpacing = 0f
        for (hour in 0..hours) {
            val at = hour.toFloat() / hours
            val main = hour % each == 0
            val reached = at <= part && time > 0
            tick.color = if (reached) NewEraPalette.textSecondary else NewEraPalette.outline
            tick.strokeWidth = (if (main) 2f else 1f) * density
            val inner = outer - (if (main) 8 else 5) * density
            canvas.drawLine(x(at, inner), y(at, inner), x(at, outer), y(at, outer), tick)
            if (main) {
                word.color = NewEraPalette.textSecondary
                val r = outer - 20 * density
                canvas.drawText(hour.toString(), x(at, r), y(at, r) - (word.ascent() + word.descent()) / 2, word)
            }
        }

        // The hours and minutes are what counts; the seconds only show that the time runs.
        val text = ReservePolicy.clock(time)
        drawn = text to offer
        val large = text.dropLast(3)
        val small = text.takeLast(2)
        val room = 2 * (outer - 34 * density)
        figure.color = if (low) NewEraPalette.warning else NewEraPalette.textPrimary
        var size = 50 * scaled
        fun wide(): Float { figure.textSize = size; val a = span(large); figure.textSize = size * SMALL; return a + size * 0.14f + span(small) }
        wide().let { if (it > room) size *= room / it }
        val base = middle + size * 0.30f
        var at = middle - wide() / 2
        figure.textSize = size
        at = put(canvas, large, at, base)
        figure.textSize = size * SMALL
        figure.color = NewEraPalette.textSecondary
        put(canvas, small, at + size * 0.14f, base)

        word.textSize = 11 * scaled
        word.letterSpacing = 0.18f
        word.color = NewEraPalette.textSecondary
        val wordRoom = room * 0.8f
        word.measureText(BELOW_TEXT).let { if (it > wordRoom) word.textSize *= wordRoom / it }
        canvas.drawText(BELOW_TEXT, middle, base + 12 * density - word.ascent(), word)
    }

    /** Every digit gets the same room, so the figure stands still while the seconds run. */
    private fun space(c: Char) = if (c == ':') figure.measureText(":") * 1.1f else figure.measureText("0")
    private fun span(text: String) = text.fold(0f) { sum, c -> sum + space(c) }
    private fun put(canvas: Canvas, text: String, from: Float, base: Float): Float {
        var at = from
        for (c in text) {
            val space = space(c)
            canvas.drawText(c.toString(), at + (space - figure.measureText(c.toString())) / 2, if (c == ':') base - figure.textSize * 0.06f else base, figure)
            at += space
        }
        return at
    }

    private companion object {
        const val WIDTH_DP = 276
        /** How far the dial reaches below its middle, in degrees. */
        const val BELOW = 24f
        const val SMALL = 0.44f
        const val BELOW_TEXT = "REMAINING"
        val METAL_DARK = 0xFF7E858F.toInt()
    }
}
