package com.headswap.desk.reserve

import android.app.Activity
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.*
import java.util.Locale

/** Phone-only sandbox UI; never grants access to production features. */
class ReserveCard(private val activity: Activity, private val blockedReason: () -> String?) : LinearLayout(activity) {
    private val safe: () -> Boolean = { blockedReason() == null }
    private val store = ReserveTestStore(activity)
    private val localStore = LocalReserveStore(activity)
    private val gauge = Gauge()
    private val status = TextView(activity)
    private val capacity = TextView(activity)
    private val modules = TextView(activity)
    private val bars = LinearLayout(activity)
    private val recharge = Button(activity)
    private val privacy = Button(activity)
    private var lastStatus = if (ReserveTestAds.PRODUCTION_ENABLED) "Local reserve" else "Test mode · no commercial rewards"
    private var renderedSeconds = -1L
    private val controller = ReserveTestAds(activity, safe) { message ->
        lastStatus = message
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
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = android.view.Gravity.CENTER_HORIZONTAL
        setPadding(dp(18), dp(18), dp(18), dp(18))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xff0c1117.toInt(), 0xff0c1117.toInt())).apply {
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), 0xff202a32.toInt())
        }
        val brandRow = LinearLayout(activity).apply {
            orientation = HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        brandRow.addView(Shield(), LayoutParams(dp(22), dp(24)))
        brandRow.addView(label("N E W E R A", 23f, Color.WHITE).apply {
            gravity = android.view.Gravity.END
        }, LayoutParams(0, -2, 1f))
        addView(brandRow, LayoutParams(-1, -2))
        addView(gauge, LayoutParams(-1, dp(250)))
        capacity.setTextColor(0xffa9becb.toInt())
        capacity.gravity = android.view.Gravity.CENTER
        addView(capacity, LayoutParams(-1, dp(42)))
        modules.setTextColor(0xffb6cbd8.toInt())
        modules.gravity = android.view.Gravity.CENTER
        modules.textSize = 12f
        modules.letterSpacing = .12f
        addView(modules, LayoutParams(-1, dp(32)))
        bars.orientation = HORIZONTAL
        repeat(5) { index ->
            val bar = View(activity).apply {
                background = GradientDrawable().apply { cornerRadius = dp(3).toFloat() }
            }
            bars.addView(bar, LayoutParams(0, dp(5), 1f).apply {
                if (index < 4) marginEnd = dp(5)
            })
        }
        addView(bars, LayoutParams(-1, dp(18)))
        status.apply {
            text = lastStatus
            setTextColor(0xffb6cbd8.toInt())
            textSize = 13f
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(4), 0, dp(10))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        addView(status, LayoutParams(-1, -2))
        recharge.text = "Recharge Reserve +12H"
        recharge.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, PlayMark(), null)
        recharge.compoundDrawablePadding = dp(8)
        recharge.isAllCaps = false
        recharge.setTextColor(0xff14212c.toInt())
        recharge.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xffdce7ee.toInt(), 0xffaebfcc.toInt())).apply { cornerRadius = dp(18).toFloat() }
        recharge.minHeight = dp(56)
        recharge.textSize = 16f
        recharge.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        recharge.stateListAnimator = null
        recharge.setOnClickListener {
            if (safe() && !controller.isBusy()) {
                android.app.AlertDialog.Builder(activity)
                    .setTitle("Recharge Reserve")
                    .setMessage("Only watch a reward video while safely parked. Keep the car disconnected until the video ends.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("I am parked") { _, _ ->
                        recharge.post { controller.rechargeWhenFocused() }
                    }
                    .show()
            }
        }
        addView(recharge, LayoutParams(-1, -2))
        privacy.text = "Privacy options"
        privacy.isAllCaps = false
        privacy.visibility = View.GONE
        privacy.setOnClickListener { controller.showPrivacyOptions() }
        addView(privacy, LayoutParams(-1, -2))
        addView(label("Recharge. Connect. Drive.", 12f, 0xffa9becb.toInt()).apply { setPadding(0, dp(14), 0, 0) })
    }

    fun refresh() {
        val seconds = if (ReserveTestAds.PRODUCTION_ENABLED) localStore.remainingSeconds() else store.remaining()
        if (renderedSeconds != seconds) {
            renderedSeconds = seconds
            capacity.text = "${seconds * 100 / ReservePolicy.CAPACITY_SECONDS}% RESERVE CAPACITY"
            modules.text = "${seconds / ReservePolicy.REWARD_SECONDS} / 5  RESERVE MODULES"
            for (i in 0..4) {
                val fraction = ((seconds - i * ReservePolicy.REWARD_SECONDS).toFloat() / ReservePolicy.REWARD_SECONDS).coerceIn(0f, 1f)
                (bars.getChildAt(i).background as GradientDrawable).setColor(Color.rgb(
                    (48 + 144 * fraction).toInt(), (62 + 151 * fraction).toInt(), (72 + 151 * fraction).toInt()))
            }
            gauge.seconds = seconds
            gauge.contentDescription = "Drive Reserve: ${seconds / 3600} hours, ${seconds / 60 % 60} minutes remaining"
            gauge.invalidate()
        }
        val busy = controller.isBusy()
        val reason = blockedReason()
        val room = if (ReserveTestAds.PRODUCTION_ENABLED) localStore.canRecharge()
            else seconds <= ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS
        privacy.visibility = if (controller.privacyOptionsRequired()) View.VISIBLE else View.GONE
        privacy.isEnabled = !busy && reason == null
        recharge.isEnabled = !busy && reason == null && room
        val message = when {
            busy -> lastStatus
            reason != null -> reason
            !room -> "Reserve full"
            else -> lastStatus
        }
        if (status.text.toString() != message) status.text = message
        recharge.alpha = if (recharge.isEnabled) 1f else .58f
        recharge.contentDescription = if (recharge.isEnabled) "Watch a reward video to add twelve hours" else "Recharge currently unavailable"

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

    private inner class PlayMark : android.graphics.drawable.Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun getIntrinsicWidth() = dp(18)
        override fun getIntrinsicHeight() = dp(18)
        override fun draw(canvas: Canvas) {
            val r = bounds
            val cx = r.exactCenterX()
            val cy = r.exactCenterY()
            val radius = minOf(r.width(), r.height()) * .45f
            p.color = 0xff14212c.toInt()
            canvas.drawCircle(cx, cy, radius, p)
            p.color = 0xffdce7ee.toInt()
            val triangle = Path().apply {
                moveTo(cx-radius*.25f, cy-radius*.45f)
                lineTo(cx+radius*.48f, cy)
                lineTo(cx-radius*.25f, cy+radius*.45f)
                close()
            }
            canvas.drawPath(triangle, p)
        }
        override fun setAlpha(alpha: Int) { p.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { p.colorFilter = filter }
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private inner class Shield : View(activity) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xff92b8b2.toInt()
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val outline = Path().apply {
                moveTo(w*.5f,h*.12f)
                lineTo(w*.85f,h*.27f)
                lineTo(w*.82f,h*.58f)
                quadTo(w*.76f,h*.79f,w*.5f,h*.9f)
                quadTo(w*.24f,h*.79f,w*.18f,h*.58f)
                lineTo(w*.15f,h*.27f)
                close()
            }
            canvas.drawPath(outline,p)
            val check = Path().apply {
                moveTo(w*.33f,h*.48f)
                lineTo(w*.46f,h*.61f)
                lineTo(w*.68f,h*.36f)
            }
            canvas.drawPath(check,p)
        }
    }

    private inner class Gauge : View(activity) {
        var seconds = 0L
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val lightTypeface = Typeface.create("sans-serif-light", Typeface.NORMAL)

        private fun fitText(text: String, maxSize: Float, maxWidth: Float) {
            paint.textSize = maxSize
            val measured = paint.measureText(text)
            if (measured > maxWidth && measured > 0f) paint.textSize = maxSize * maxWidth / measured
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(cx, cy) - dp(24)
            if (radius <= 0) return
            val rect = RectF(cx-radius, cy-radius, cx+radius, cy+radius)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(7).toFloat()
            paint.strokeCap = Paint.Cap.ROUND
            for (i in 0..54) {
                val angle = Math.toRadians((150.0 + i * 240.0 / 54))
                paint.color = 0xff35434d.toInt()
                paint.strokeWidth = dp(1).toFloat()
                val outer = radius + dp(17)
                val inner = outer - dp(if (i % 5 == 0) 8 else 4)
                canvas.drawLine(cx + (inner * kotlin.math.cos(angle)).toFloat(), cy + (inner * kotlin.math.sin(angle)).toFloat(), cx + (outer * kotlin.math.cos(angle)).toFloat(), cy + (outer * kotlin.math.sin(angle)).toFloat(), paint)
            }
            paint.strokeWidth = dp(10).toFloat()
            for (i in 0..4) {
                val start = 150f + i * 48f + 3f
                paint.color = 0xff42535f.toInt()
                canvas.drawArc(rect, start, 42f, false, paint)
                val fraction = ((seconds - i * ReservePolicy.REWARD_SECONDS).toFloat() /
                    ReservePolicy.REWARD_SECONDS).coerceIn(0f, 1f)
                if (fraction > 0f) {
                    paint.shader = LinearGradient(cx-radius, cy-radius, cx+radius, cy+radius, intArrayOf(0xffedf5f9.toInt(), 0xff91a8b7.toInt(), 0xffd1e0e9.toInt()), null, Shader.TileMode.CLAMP)
                    canvas.drawArc(rect, start, 42f * fraction, false, paint)
                    paint.shader = null
                }
            }
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.color = Color.WHITE
            paint.typeface = lightTypeface
            val labelWidth = radius * 1.6f
            val scale = minOf(1f, radius / dp(100))
            val brand = "D R I V E  R E S E R V E"
            fitText(brand, dp(12) * scale, labelWidth)
            canvas.drawText(brand, cx, cy-dp(35)*scale, paint)
            val timer = String.format(Locale.US, "%02d:%02d:%02d", seconds/3600, seconds/60%60, seconds%60)
            fitText(timer, minOf(dp(32).toFloat(), radius * .34f), labelWidth)
            canvas.drawText(timer, cx, cy+dp(4)*scale, paint)
            paint.color = 0xffa9becb.toInt()
            val remainingLabel = "T I M E  R E M A I N I N G"
            fitText(remainingLabel, dp(11)*scale, labelWidth)
            canvas.drawText(remainingLabel, cx, cy+dp(24)*scale, paint)
            val state = if (seconds > 0) if (ReserveTestAds.PRODUCTION_ENABLED) "RESERVE ACTIVE" else "TEST RESERVE ACTIVE" else "RECHARGE REQUIRED"
            fitText(state, dp(11)*scale, labelWidth)
            canvas.drawText(state, cx, cy+dp(47)*scale, paint)
        }
    }
}
