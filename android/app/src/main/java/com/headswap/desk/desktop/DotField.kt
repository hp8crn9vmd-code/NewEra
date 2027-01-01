package com.headswap.desk.desktop

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.PowerManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import java.util.Calendar
import kotlin.math.hypot

/**
 * The empty desktop: dots that drift calmly and without any order, in the colors of the time of day. Every frame goes
 * through the encoder to the car, so there are few of them, and none while an app or the app list covers the desktop,
 * while the phone is hot or saves power, or if the person wants no movement.
 */
internal class DotField(context: Context, private val ground: Int, private val still: () -> Boolean) : View(context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val next = Runnable { invalidate() }
    /** How long the dots have moved, and when they were last drawn. While they rest or nobody sees them, no time passes. */
    private var moved = 0L
    private var drawn = 0L
    private var dots: DotDrift? = null
    private var paintedMinute = -1
    private var touchX = 0f
    private var touchY = 0f
    private var touched = Long.MIN_VALUE / 2
    /** For pictures of the page: the minute of the day and the seconds of the movement. */
    var fixed: Pair<Int, Float>? = null

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        dots = if (width > 0 && height > 0) DotDrift(width.toFloat(), height.toFloat(), STEP_DP * density, SEED) else null
        paintedMinute = -1
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(ground)
        val dots = dots ?: return
        val now = SystemClock.uptimeMillis()
        val minute = fixed?.first ?: Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        if (minute != paintedMinute) {
            paintedMinute = minute
            val (first, second) = DotSky.colors(minute)
            paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), first, second, Shader.TileMode.CLAMP)
        }
        val rest = still() || power.isPowerSaveMode || power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        if (!rest) moved += (now - drawn).coerceAtMost(LONGEST_STEP_MS)
        drawn = now
        val seconds = fixed?.second ?: (moved / 1000f)
        val sinceTouch = (now - touched) / 1000f
        val ring = sinceTouch in 0f..DotSky.RING_S
        for (i in 0 until dots.count) {
            val x = dots.x(i, seconds); val y = dots.y(i, seconds)
            var light = dots.light(i, seconds).coerceIn(0f, 1f)
            if (ring) light = maxOf(light, DotSky.ring(hypot(x - touchX, y - touchY) / height, sinceTouch))
            val size = (SMALL_DP + (LARGE_DP - SMALL_DP) * dots.size(i)) * density
            // The nearest ones glow a little.
            if (dots.size(i) > GLOW_FROM) dot(canvas, x, y, size * 3.4f, light * .13f)
            dot(canvas, x, y, size, light)
        }
        removeCallbacks(next)
        if (fixed != null) return
        // Without movement the colors still follow the time.
        val pause = when {
            ring -> RING_FRAME_MS
            rest -> STILL_MS
            else -> FRAME_MS
        }
        postDelayed(next, pause)
    }

    private fun dot(canvas: Canvas, x: Float, y: Float, size: Float, light: Float) {
        paint.alpha = (255 * light).toInt()
        paint.strokeWidth = size
        canvas.drawPoint(x, y, paint)
    }

    /** A finger on the empty desktop sends one ring of light over the dots. It opens nothing. */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !still()) {
            touchX = event.x; touchY = event.y; touched = SystemClock.uptimeMillis()
            invalidate()
        }
        return false
    }

    override fun onDetachedFromWindow() { removeCallbacks(next); super.onDetachedFromWindow() }

    private companion object {
        const val STEP_DP = 40f
        const val SMALL_DP = 2.2f
        const val LARGE_DP = 8.5f
        const val GLOW_FROM = .55f
        /** Always the same sky, so that the desktop does not look different after each app. */
        const val SEED = 68
        const val FRAME_MS = 66L
        const val RING_FRAME_MS = 33L
        /** Soon enough to see a changed setting, and seldom enough to cost nothing. */
        const val STILL_MS = 2_000L
        /** After a pause the dots go on from where they were. */
        const val LONGEST_STEP_MS = 120L
    }
}
