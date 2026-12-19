package com.headswap.desk.reserve

import android.app.Activity
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.*
import java.util.Locale

/** Phone-only sandbox UI; never grants access to production features. */
class ReserveCard(private val activity: Activity, private val safe: () -> Boolean) : LinearLayout(activity) {
    private val store = ReserveTestStore(activity)
    private val gauge = Gauge()
    private val status = TextView(activity)
    private val recharge = Button(activity)
    private val controller = ReserveTestAds(activity, safe) { message ->
        status.text = message
        refresh()
    }
    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            postDelayed(this, 1000L)
        }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun label(value: String, size: Float, color: Int) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = android.view.Gravity.CENTER
    }

    init {
        orientation = VERTICAL
        gravity = android.view.Gravity.CENTER_HORIZONTAL
        setPadding(dp(18), dp(18), dp(18), dp(18))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xff263440.toInt(), 0xff101820.toInt())).apply {
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), 0xff607583.toInt())
        }
        addView(label("N E W E R A", 12f, 0xffa9becb.toInt()))
        addView(label("DRIVE RESERVE", 21f, Color.WHITE))
        addView(gauge, LayoutParams(-1, dp(190)))
        status.apply {
            text = "Test mode · no commercial rewards"
            setTextColor(0xffb6cbd8.toInt())
            gravity = android.view.Gravity.CENTER
        }
        addView(status)
        recharge.text = "Recharge Reserve +12H"
        recharge.setOnClickListener { controller.recharge() }
        addView(recharge, LayoutParams(-1, -2))
        addView(label("Recharge. Connect. Drive.", 12f, 0xffa9becb.toInt()))
    }

    fun refresh() {
        val seconds = store.remaining()
        gauge.seconds = seconds
        gauge.invalidate()
        recharge.isEnabled = safe() && seconds <= ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(ticker)
        post(ticker)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    fun dispose() {
        removeCallbacks(ticker)
        controller.close()
    }

    private inner class Gauge : View(activity) {
        var seconds = 0L
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(cx, cy) - dp(14)
            if (radius <= 0) return
            val rect = RectF(cx-radius, cy-radius, cx+radius, cy+radius)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(7).toFloat()
            paint.strokeCap = Paint.Cap.ROUND
            for (i in 0..4) {
                val start = -90f + i * 72f + 4f
                paint.color = 0xff42535f.toInt()
                canvas.drawArc(rect, start, 64f, false, paint)
                val fraction = ((seconds - i * ReservePolicy.REWARD_SECONDS).toFloat() /
                    ReservePolicy.REWARD_SECONDS).coerceIn(0f, 1f)
                if (fraction > 0f) {
                    paint.color = 0xffb8e0ed.toInt()
                    canvas.drawArc(rect, start, 64f * fraction, false, paint)
                }
            }
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.color = Color.WHITE
            paint.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            paint.textSize = dp(25).toFloat()
            canvas.drawText(String.format(Locale.US, "%02d:%02d:%02d", seconds/3600,
                seconds/60%60, seconds%60), cx, cy+dp(4), paint)
            paint.textSize = dp(11).toFloat()
            paint.color = 0xffa9becb.toInt()
            canvas.drawText("TEST RESERVE", cx, cy+dp(24), paint)
        }
    }
}
