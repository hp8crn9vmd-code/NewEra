package com.headswap.desk.dex

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.view.View
import com.headswap.desk.reserve.ReservePolicy
import com.newera.launcher.ui.Ui
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Drive Reserve as an instrument: an arc of brushed platinum with one part for each video that fits, and in it the
 * time that is left and what it means. The arc and the figure are the same fact, so nothing else on the page repeats it.
 */
internal class ReserveGauge(context: Context, private val left: () -> Long, private val allowed: () -> Boolean) : View(context) {
    private val density = resources.displayMetrics.density
    private val scaled = density * resources.configuration.fontScale
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 11 * density }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = density; strokeCap = Paint.Cap.ROUND }
    private val figure = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); textAlign = Paint.Align.CENTER }
    private val word = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Ui.font(context, false); textAlign = Paint.Align.CENTER; letterSpacing = 0.2f }
    private var metal: SweepGradient? = null
    /** The figure and the word below it in the last picture. */
    private var drawn: Pair<String, State>? = null
    private val second = object : Runnable {
        override fun run() {
            // While no trip runs the time stands still, and so does the picture.
            val time = left()
            if (ReservePolicy.clock(time) to state(time) != drawn) { describe(); invalidate() }
            postDelayed(this, (time % 1000).let { if (it == 0L) 1000 else it })
        }
    }

    /** What the time that is left means. */
    enum class State(val words: String, val color: Int) {
        FULL("FULL ACCESS", MINT), ENDING("ENDS SOON", NewEraPalette.warning),
        /** The time is over, and the trip that has begun goes on. */
        TRIP("UNTIL THIS TRIP ENDS", NewEraPalette.warning), PAUSED("ACCESS PAUSED", NewEraPalette.warning)
    }
    private fun state(time: Long) = when {
        time >= ReservePolicy.HOUR -> State.FULL
        time > 0 -> State.ENDING
        allowed() -> State.TRIP
        else -> State.PAUSED
    }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES; describe() }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        removeCallbacks(second)
        if (isVisible) second.run()
    }

    private fun describe() {
        val time = left()
        val text = "Drive Reserve, ${ReservePolicy.text(time)} left of ${ReservePolicy.MAX / ReservePolicy.HOUR} hours. ${state(time).words.lowercase().replaceFirstChar { it.uppercase() }}"
        if (contentDescription != text) contentDescription = text
    }

    /** The line below the arc stands on this height, measured from the middle of the circle. */
    private fun footing(width: Int): Float {
        word.textSize = WORD_SP * scaled
        return maxOf(width / 2f * sin(Math.toRadians(BELOW.toDouble())).toFloat(), width * 0.235f - word.ascent())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost((WIDTH_DP * density).toInt())
        // The arc is open below, so the circle does not need its whole height.
        val footing = footing(width)
        setMeasuredDimension(width, (width / 2f + footing + word.descent() + 2 * density).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Every part is polished on its own: light at its ends, darker in between.
        val whole = 360f
        val from = CAP / whole
        val part = (180f + 2 * BELOW) / PARTS / whole
        val colors = IntArray(2 * PARTS + 1) { if (it % 2 == 0) PLATINUM else STEEL }
        val at = FloatArray(2 * PARTS + 1) { from + part * it / 2 + if (it % 2 == 1) part * 0.12f * (if (it % 4 == 1) 1 else -1) else 0f }
        metal = SweepGradient(w / 2f, w / 2f, colors, at).apply { setLocalMatrix(Matrix().apply { setRotate(180f - BELOW - CAP, w / 2f, w / 2f) }) }
    }

    override fun onDraw(canvas: Canvas) {
        val time = left()
        val state = state(time)
        val low = state != State.FULL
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
            canvas.drawLine(x + dx * (outer - 7 * density), y + dy * (outer - 7 * density), x + dx * outer, y + dy * outer, tick)
        }

        val radius = outer - 21 * density
        // The round ends reach into the gaps, so these are measured from the middle of the ends.
        val end = Math.toDegrees((arc.strokeWidth / 2 / radius).toDouble()).toFloat()
        val gap = 2 * end + 2.2f
        val length = (sweep - 2 * end - gap * (PARTS - 1)) / PARTS
        for (i in 0 until PARTS) {
            val from = start + end + i * (length + gap)
            arc.shader = null
            arc.color = EMPTY
            canvas.drawArc(x - radius, y - radius, x + radius, y + radius, from, length, false, arc)
            val filled = (part * PARTS - i).coerceIn(0f, 1f)
            if (filled <= 0f) continue
            arc.color = NewEraPalette.warning // Opaque, as the metal takes its alpha from here.
            if (!low) arc.shader = metal
            canvas.drawArc(x - radius, y - radius, x + radius, y + radius, from, maxOf(length * filled, 0.5f), false, arc)
        }

        val room = 2 * (radius - arc.strokeWidth / 2) - 26 * density
        val text = ReservePolicy.clock(time)
        drawn = text to state
        figure.color = if (low) NewEraPalette.warning else NewEraPalette.textPrimary
        figure.textSize = 46 * scaled
        // Every digit gets the same room, so the figure stands still while the seconds run.
        var digit = figure.measureText("0")
        var colon = figure.measureText(":") * 1.1f
        val wide = text.count { it != ':' } * digit + text.count { it == ':' } * colon
        if (wide > room) { val fit = room / wide; figure.textSize *= fit; digit *= fit; colon *= fit }
        val capital = figure.textSize * 0.71f
        val base = y - 3 * density + capital / 2
        var at = x - (text.count { it != ':' } * digit + text.count { it == ':' } * colon) / 2
        for (c in text) {
            val space = if (c == ':') colon else digit
            canvas.drawText(c.toString(), at + space / 2, if (c == ':') base - figure.textSize * 0.07f else base, figure)
            at += space
        }

        say(canvas, "DRIVE RESERVE", x, base - capital - 15 * density, NewEraPalette.textSecondary, room * 0.86f)
        say(canvas, "TIME REMAINING", x, base + 13 * density + WORD_SP * scaled * 0.75f, NewEraPalette.textSecondary, room * 0.86f)
        say(canvas, state.words, x, y + footing(width), state.color, room * 0.9f)
    }

    private fun say(canvas: Canvas, words: String, x: Float, base: Float, color: Int, room: Float) {
        word.textSize = WORD_SP * scaled
        word.measureText(words).let { if (it > room) word.textSize *= room / it }
        word.color = color
        // The space after the last letter belongs to nobody.
        canvas.drawText(words, x + word.letterSpacing * word.textSize / 2, base, word)
    }

    private companion object {
        const val WIDTH_DP = 276
        /** How far the arc reaches below the middle, in degrees. */
        const val BELOW = 27f
        const val TICKS = 60
        const val WORD_SP = 11
        /** Room for the round end before the first part, in degrees. */
        const val CAP = 6f
        val PARTS = (ReservePolicy.MAX / ReservePolicy.VIDEO).toInt()
        val PLATINUM = 0xFFE3E9EF.toInt()
        val STEEL = 0xFF8D99A6.toInt()
        /** Seen through like the glass below it. */
        val EMPTY = 0x29C8D2DC
        val MINT = 0xFFA6CDBB.toInt()
    }
}
