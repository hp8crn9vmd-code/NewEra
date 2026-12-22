package com.headswap.desk.reserve

import android.app.Activity
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import com.headswap.desk.dex.NewEraPalette
import com.headswap.desk.dex.DesktopSetupViews
import com.headswap.desk.ui.InterfaceDesign
import android.view.View
import android.view.Gravity
import com.headswap.desk.CarLifeState
import com.headswap.desk.R
import android.widget.*
import java.util.Locale

/** Phone-only Drive Reserve UI; test and production ledgers stay separate. */
internal class ReserveCard(
    private val activity: Activity,
    private val blockedReason: () -> ReserveBlock?,
    private val onDisableAutoConnect: () -> Unit
) : LinearLayout(activity) {
    private val safe: () -> Boolean = { blockedReason() == null }
    private val store = ReserveTestStore(activity)
    private val localStore = LocalReserveStore(activity)
    private val gauge = Gauge()
    private val instrument = FrameLayout(activity)
    private val compactProgress = SegmentBar()
    private var compactLayout: Boolean? = null
    private var meter = ReserveMeter(0)
    private val nativeTimer = TextView(activity)
    private val nativeState = TextView(activity)
    private val capacity = TextView(activity)
    private val status = TextView(activity)
    private val sessionNote = TextView(activity)
    private val recharge = Button(activity)
    private val privacy = Button(activity)
    private val diagnostics = Button(activity)
    private var renderedAction: ReservePresentation.Action? = null
    private val intro = activity.getString(if (ReserveTestAds.PRODUCTION_ENABLED) R.string.ux_reserve_intro else R.string.ux_reserve_test_intro)
    private var lastStatus = intro
    private var renderedSeconds = -1L
    private var renderedReadable: Boolean? = null
    private var disposed = false
    private val controller = ReserveTestAds(activity, safe, {
        blockedReason().let { it == null || it == ReserveBlock.AUTO_CONNECT }
    }) { message ->
        lastStatus = message
        refresh()
    }
    private val ticker = object : Runnable {
        override fun run() {
            if (disposed || !isShown) return
            refresh()
            postDelayed(this, 1000L)
        }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
    private fun label(value: String, size: Float, color: Int) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color)
        gravity = android.view.Gravity.CENTER
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(16), dp(18), dp(16), dp(12))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xff151e27.toInt(), NewEraPalette.background)).apply {
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), 0xff344451.toInt())
        }
        val brandRow = LinearLayout(activity).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        brandRow.addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_shield)
            imageTintList = ColorStateList.valueOf(NewEraPalette.accent)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(dp(21), dp(21)))
        brandRow.addView(label(activity.getString(R.string.ux_reserve), 14f, NewEraPalette.textPrimary).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(10), 0, 0, 0)
            isAllCaps = true
            letterSpacing = .14f
            isAccessibilityHeading = true
        }, LayoutParams(0, -2, 1f))
        addView(brandRow, LayoutParams(-1, -2))
        if (!ReserveTestAds.PRODUCTION_ENABLED) {
            addView(label(activity.getString(R.string.ux_reserve_test), 12f, NewEraPalette.textSecondary),
                LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        nativeTimer.apply {
            textSize = 36f
            textDirection = View.TEXT_DIRECTION_LTR
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            fontFeatureSettings = "'tnum'"
            includeFontPadding = false
            gravity = Gravity.CENTER
            setTextColor(NewEraPalette.textPrimary)
        }
        val timerGroup = LinearLayout(activity).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            addView(nativeTimer, LayoutParams(-1, -2))
            addView(label(activity.getString(R.string.ux_reserve_time), 11f, NewEraPalette.textSecondary).apply {
                isAllCaps = true
                letterSpacing = .12f
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setPadding(0, dp(4), 0, 0)
            }, LayoutParams(-1, -2))
        }
        instrument.addView(gauge, FrameLayout.LayoutParams(-1, -1))
        instrument.addView(timerGroup, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        addView(instrument, LayoutParams(-1, dp(218)).apply { topMargin = dp(12) })
        addView(compactProgress, LayoutParams(-1, dp(6)).apply { topMargin = dp(12); bottomMargin = dp(12) })
        nativeState.apply {
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(NewEraPalette.textPrimary)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        addView(nativeState, LayoutParams(-2, -2))
        capacity.apply {
            textSize = 12f
            setTextColor(NewEraPalette.textSecondary)
            gravity = Gravity.CENTER
        }
        addView(capacity, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        sessionNote.apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(NewEraPalette.textSecondary)
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
        }
        addView(sessionNote, LayoutParams(-1, -2))
        status.apply {
            text = lastStatus
            setTextColor(NewEraPalette.textSecondary)
            textSize = 13f
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(4), 0, dp(10))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        addView(status, LayoutParams(-1, -2))
        recharge.setText(R.string.ux_reserve_watch)
        recharge.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, PlayMark(), null)
        recharge.compoundDrawablePadding = dp(8)
        recharge.isAllCaps = false
        recharge.setTextColor(NewEraPalette.onAccent)
        recharge.backgroundTintList = null
        recharge.background = RippleDrawable(ColorStateList.valueOf(0x30101820),
            GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xffe4edf5.toInt(), 0xffadbfcf.toInt())).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), 0xffd6e3ed.toInt())
            }, null)
        recharge.setPadding(dp(14), dp(10), dp(14), dp(10))
        recharge.setSingleLine(false)
        recharge.minHeight = dp(56)
        recharge.textSize = 16f
        recharge.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        recharge.stateListAnimator = null
        recharge.setOnClickListener {
            if (controller.isBusy()) {
                controller.cancel()
            } else if (renderedAction == ReservePresentation.Action.DISABLE_AUTO && blockedReason() == ReserveBlock.AUTO_CONNECT) {
                onDisableAutoConnect()
            } else if (renderedAction == ReservePresentation.Action.WATCH && safe()) {
                android.app.AlertDialog.Builder(activity)
                    .setTitle(R.string.ux_reserve_park_title)
                    .setMessage(R.string.ux_reserve_park_message)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.ux_reserve_park_ok) { _, _ ->
                        recharge.post { controller.rechargeWhenFocused() }
                    }
                    .show()
            }
        }
        addView(recharge, LayoutParams(-1, -2).apply { topMargin = dp(12) })
        diagnostics.setText(R.string.ux_ad_help)
        diagnostics.isAllCaps = false
        styleSecondary(diagnostics)
        diagnostics.visibility = View.GONE
        diagnostics.setOnClickListener {
            if (controller.isBusy() || blockedReason().let { it != null && it != ReserveBlock.AUTO_CONNECT }) return@setOnClickListener
            val failure = controller.diagnosticFailure() ?: return@setOnClickListener
            val report = controller.diagnosticReport() ?: return@setOnClickListener
            showAdHelp(failure, report)
        }
        addView(diagnostics, LayoutParams(-1, -2).apply { topMargin = dp(8) })
        privacy.setText(R.string.ux_ad_privacy)
        privacy.isAllCaps = false
        styleSecondary(privacy)
        privacy.setTextColor(NewEraPalette.textSecondary)
        privacy.background = RippleDrawable(ColorStateList.valueOf(0x30ffffff), null, null)
        privacy.visibility = View.GONE
        privacy.setOnClickListener { controller.showPrivacyOptions() }
        addView(privacy, LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    private fun showAdHelp(failure: AdIntegrity.Failure, report: String) {
        val ui = DesktopSetupViews(activity)
        val body = ui.column().apply { setPadding(dp(24), dp(8), dp(24), dp(16)) }
        ui.text(body, when (failure) {
            AdIntegrity.Failure.TRANSPORT, AdIntegrity.Failure.NETWORK ->
                "The video request did not complete. Check the connection and retry. If it keeps failing, include the report when contacting Start.io."
            AdIntegrity.Failure.NO_FILL ->
                "A reward video is unavailable for this request. Try again later."
            else ->
                "The reward video could not start or finish. Retry, or include the report when contacting Start.io."
        }, 15f)
        lateinit var dialog: android.app.AlertDialog
        ui.button(body, activity.getString(R.string.ux_ad_open_support), DesktopSetupViews.Emphasis.PRIMARY) {
            copyDiagnostic(report)
            dialog.dismiss()
            val support = Intent(Intent.ACTION_VIEW, Uri.parse("https://support.start.io/hc/en-us/requests/new"))
            runCatching { activity.startActivity(support) }.onFailure {
                Toast.makeText(activity, R.string.ux_ad_support_unavailable, Toast.LENGTH_LONG).show()
            }
        }
        ui.button(body, activity.getString(R.string.ux_ad_copy)) { copyDiagnostic(report) }
        lateinit var details: TextView
        lateinit var reportRow: DesktopSetupViews.NavigationRow
        reportRow = ui.navigation(body, activity.getString(R.string.ux_ad_diagnostics)) {
            val open = details.visibility == View.GONE
            details.visibility = if (open) View.VISIBLE else View.GONE
            reportRow.setExpanded(open)
        }
        reportRow.setExpanded(false)
        details = ui.text(body, report, 14f).apply {
            visibility = View.GONE
            setTextIsSelectable(true)
        }
        dialog = android.app.AlertDialog.Builder(activity)
            .setTitle(R.string.ux_ad_help)
            .setView(ScrollView(activity).apply { addView(body) })
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.show()
    }

    private fun copyDiagnostic(report: String) {
        activity.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(activity.getText(R.string.ux_ad_diagnostics), report))
        Toast.makeText(activity, R.string.ux_ad_report_copied, Toast.LENGTH_SHORT).show()
    }

    private fun styleSecondary(button: Button) {
        button.minHeight = dp(InterfaceDesign.PHONE_TARGET_DP)
        button.textSize = 14f
        button.setTextColor(NewEraPalette.textPrimary)
        button.backgroundTintList = null
        button.background = RippleDrawable(ColorStateList.valueOf(0x30ffffff),
            GradientDrawable().apply {
                setColor(NewEraPalette.surface)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), NewEraPalette.outline)
            }, null)
        button.setPadding(dp(12), dp(8), dp(12), dp(8))
        button.setSingleLine(false)
        button.stateListAnimator = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val measuredWidthDp = if (View.MeasureSpec.getMode(widthMeasureSpec) == View.MeasureSpec.UNSPECIFIED)
            resources.configuration.screenWidthDp
        else (View.MeasureSpec.getSize(widthMeasureSpec) / resources.displayMetrics.density).toInt()
        val compact = InterfaceDesign.accessibleReserveLayout(resources.configuration.fontScale, measuredWidthDp)
        if (compactLayout != compact) {
            compactLayout = compact
            instrument.layoutParams.height = if (compact) LayoutParams.WRAP_CONTENT else dp(218)
            gauge.visibility = if (compact) View.GONE else View.VISIBLE
            compactProgress.visibility = if (compact) View.VISIBLE else View.GONE
            nativeTimer.textSize = if (compact) 25f else 36f
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun refresh() {
        val snapshot = if (ReserveTestAds.PRODUCTION_ENABLED) localStore.snapshot()
            else ReserveSnapshot(store.remaining() * 1000, true, true)
        val seconds = snapshot.seconds
        if (renderedSeconds != seconds || renderedReadable != snapshot.readable) {
            renderedSeconds = seconds
            renderedReadable = snapshot.readable
            meter = ReserveMeter(if (snapshot.readable) seconds else 0)
            nativeTimer.text = if (snapshot.readable)
                String.format(resources.configuration.locales[0] ?: Locale.getDefault(),
                    "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            else "—"
            nativeTimer.contentDescription = if (snapshot.readable)
                activity.getString(R.string.ux_reserve_accessible_time, seconds / 3600, seconds / 60 % 60, seconds % 60)
            else activity.getString(R.string.ux_reserve_unavailable)
            val percent = "${meter.percentage}% reserve capacity"
            if (capacity.text.toString() != percent) capacity.text = percent
            capacity.visibility = if (snapshot.readable) View.VISIBLE else View.GONE
            gauge.invalidate()
            compactProgress.invalidate()
        }
        val pro = snapshot.readable && seconds > 0L
        val state = activity.getString(when {
            !snapshot.readable -> R.string.ux_reserve_unavailable
            !pro -> R.string.ux_reserve_basic
            ReserveTestAds.PRODUCTION_ENABLED -> R.string.ux_reserve_pro
            else -> R.string.ux_reserve_test_active
        })
        if (nativeState.text.toString() != state) {
            nativeState.text = state
            nativeState.setTextColor(if (pro) NewEraPalette.success else NewEraPalette.textPrimary)
            nativeState.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(if (pro) 0xff1b302e.toInt() else 0xff1f2b36.toInt())
            }
        }
        val continuingPro = CarLifeState.running && !pro && ReserveTierAccess.drivingPro(activity)
        sessionNote.visibility = if (continuingPro) View.VISIBLE else View.GONE
        if (continuingPro && sessionNote.text.isEmpty())
            sessionNote.setText(R.string.ux_reserve_session)
        val busy = controller.isBusy()
        val reason = blockedReason()
        val uiState = ReservePresentation.state(snapshot, reason, busy, lastStatus)
        val failure = controller.diagnosticFailure()
        val actionLabel = activity.getText(when (uiState.action) {
            ReservePresentation.Action.CANCEL -> R.string.ux_reserve_cancel
            ReservePresentation.Action.DISABLE_AUTO -> R.string.ux_reserve_disable_auto
            ReservePresentation.Action.WATCH -> if (failure == null) R.string.ux_reserve_watch else R.string.ux_reserve_retry
            ReservePresentation.Action.UNAVAILABLE -> R.string.ux_reserve_watch
        })
        val message = if (uiState.action == ReservePresentation.Action.WATCH && failure != null) {
            activity.getString(when (failure) {
                AdIntegrity.Failure.TRANSPORT, AdIntegrity.Failure.NETWORK -> R.string.ux_ad_transport_message
                AdIntegrity.Failure.NO_FILL -> R.string.ux_ad_empty_message
                else -> R.string.ux_ad_failed_message
            })
        } else uiState.message
        if (recharge.text != actionLabel) recharge.text = actionLabel
        if (renderedAction != uiState.action) {
            renderedAction = uiState.action
            recharge.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null,
                if (uiState.action == ReservePresentation.Action.WATCH ||
                    uiState.action == ReservePresentation.Action.UNAVAILABLE) PlayMark() else null, null)
        }
        diagnostics.visibility = if (!busy && failure != null &&
            (reason == null || reason == ReserveBlock.AUTO_CONNECT)) View.VISIBLE else View.GONE
        privacy.visibility = if (controller.privacyOptionsRequired()) View.VISIBLE else View.GONE
        privacy.isEnabled = !busy && (reason == null || reason == ReserveBlock.AUTO_CONNECT)
        recharge.isEnabled = uiState.action.enabled
        if (status.text.toString() != message) status.text = message
        status.visibility = if (uiState.action == ReservePresentation.Action.WATCH && message == intro) View.GONE else View.VISIBLE
        val messageColor = if (!busy && failure != null && uiState.action == ReservePresentation.Action.WATCH)
            NewEraPalette.warning else NewEraPalette.textSecondary
        if (status.currentTextColor != messageColor) status.setTextColor(messageColor)
        recharge.alpha = if (recharge.isEnabled) 1f else .58f
        recharge.contentDescription = if (recharge.isEnabled) actionLabel else message
        recharge.stateDescription = if (busy) lastStatus else null
        privacy.alpha = if (privacy.isEnabled) 1f else .68f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(ticker)
        if (isShown) post(ticker)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        removeCallbacks(ticker)
        if (!disposed && isVisible && isAttachedToWindow) post(ticker)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    fun dispose() {
        disposed = true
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

    private inner class SegmentBar : View(activity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val segments = ReserveMeter.segmentCount
            val gap = minOf(dp(5).toFloat(), width / (segments * 3f))
            val segmentWidth = (width - (segments - 1) * gap) / segments
            val radius = height / 2f
            for (index in 0 until segments) {
                val left = index * (segmentWidth + gap)
                paint.color = 0xff2d3a46.toInt()
                canvas.drawRoundRect(left, 0f, left + segmentWidth, height.toFloat(), radius, radius, paint)
                val fill = segmentWidth * meter.fill(index)
                if (fill > 0f) {
                    val rounding = minOf(radius, fill / 2f)
                    paint.color = NewEraPalette.accent
                    canvas.drawRoundRect(left, 0f, left + fill, height.toFloat(), rounding, rounding, paint)
                }
            }
        }
    }

    private inner class Gauge : View(activity) {
        private val ring = RectF()
        private val ticks = Path()
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = maxOf(1, dp(1)).toFloat()
            color = 0xff344450.toInt()
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(9).toFloat()
            strokeCap = Paint.Cap.ROUND
        }
        private var silver: Shader? = null

        init {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val cx = w / 2f
            val cy = h / 2f
            val radius = (minOf(cx, cy) - dp(22)).coerceAtLeast(0f)
            ring.set(cx - radius, cy - radius, cx + radius, cy + radius)
            ticks.reset()
            if (radius == 0f) return
            val outer = radius + dp(15)
            for (index in 0..60) {
                val angle = Math.toRadians(150.0 + index * 4.0)
                val x = kotlin.math.cos(angle).toFloat()
                val y = kotlin.math.sin(angle).toFloat()
                val inner = outer - dp(if (index % 5 == 0) 7 else 4)
                ticks.moveTo(cx + inner * x, cy + inner * y)
                ticks.lineTo(cx + outer * x, cy + outer * y)
            }
            silver = LinearGradient(ring.left, ring.top, ring.right, ring.bottom,
                intArrayOf(0xffeff6fb.toInt(), 0xffa9bfce.toInt(), 0xffd7e6ef.toInt()),
                floatArrayOf(0f, .53f, 1f), Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (ring.isEmpty) return
            canvas.drawPath(ticks, tickPaint)
            val segments = ReserveMeter.segmentCount
            val segmentAngle = 240f / segments
            val sweep = segmentAngle - 10f
            for (index in 0 until segments) {
                val start = 155f + index * segmentAngle
                arcPaint.color = 0xff2d3b48.toInt()
                canvas.drawArc(ring, start, sweep, false, arcPaint)
                val fill = meter.fill(index)
                if (fill > 0f) {
                    arcPaint.shader = silver
                    canvas.drawArc(ring, start, sweep * fill, false, arcPaint)
                    arcPaint.shader = null
                }
            }
        }
    }
}
