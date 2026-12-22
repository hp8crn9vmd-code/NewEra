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
    private val accessibleLayout = InterfaceDesign.accessibleReserveLayout(
        resources.configuration.fontScale, resources.configuration.screenWidthDp)
    private val nativeTimer = TextView(activity)
    private val nativeState = TextView(activity)
    private val status = TextView(activity)
    private val sessionNote = TextView(activity)
    private val compactProgress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)
    private val recharge = Button(activity)
    private val privacy = Button(activity)
    private val diagnostics = Button(activity)
    private var renderedAction: ReservePresentation.Action? = null
    private val intro = activity.getString(if (ReserveTestAds.PRODUCTION_ENABLED) R.string.ux_reserve_intro else R.string.ux_reserve_test_intro)
    private var lastStatus = intro
    private var renderedSeconds = -1L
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
        setPadding(dp(16), dp(16), dp(16), dp(14))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(NewEraPalette.surfaceRaised, NewEraPalette.background)).apply {
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), NewEraPalette.outline)
        }
        val brandRow = LinearLayout(activity).apply {
            orientation = HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        brandRow.addView(Shield().apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
            LayoutParams(dp(22), dp(24)))
        brandRow.addView(label(activity.getString(R.string.ux_reserve), 19f, NewEraPalette.textPrimary).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(10), 0, 0, 0)
            isAccessibilityHeading = true
        }, LayoutParams(0, -2, 1f))
        addView(brandRow, LayoutParams(-1, -2))
        if (!ReserveTestAds.PRODUCTION_ENABLED) {
            addView(label(activity.getString(R.string.ux_reserve_test), 12f, NewEraPalette.textSecondary).apply {
                setPadding(0, dp(10), 0, 0)
            }, LayoutParams(-1, -2))
        }
        nativeTimer.apply {
            textSize = if (accessibleLayout) 26f else 22f
            textDirection = View.TEXT_DIRECTION_LTR
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setTextColor(NewEraPalette.textPrimary)
        }
        val timerGroup = LinearLayout(activity).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            addView(nativeTimer, LayoutParams(-1, -2))
            addView(label(activity.getString(R.string.ux_reserve_time), 13f, NewEraPalette.textSecondary), LayoutParams(-1, -2))
        }
        if (accessibleLayout) {
            addView(timerGroup, LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(4) })
            compactProgress.max = ReservePolicy.CAPACITY_SECONDS.toInt()
            compactProgress.progressTintList = ColorStateList.valueOf(NewEraPalette.accent)
            compactProgress.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(compactProgress, LayoutParams(-1, dp(6)).apply { bottomMargin = dp(8) })
        } else {
            val dial = FrameLayout(activity)
            dial.addView(gauge.apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
                FrameLayout.LayoutParams(-1, -1))
            dial.addView(timerGroup, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            addView(dial, LayoutParams(-1, dp(164)))
        }
        nativeState.apply {
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(NewEraPalette.textPrimary)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        addView(nativeState, LayoutParams(-1, -2))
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
            setTextColor(0xffb6cbd8.toInt())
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
        recharge.setTextColor(0xff14212c.toInt())
        recharge.backgroundTintList = null
        recharge.background = RippleDrawable(ColorStateList.valueOf(0x30101820),
            GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xffdce7ee.toInt(), 0xffaebfcc.toInt())).apply { cornerRadius = dp(18).toFloat() }, null)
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
        addView(recharge, LayoutParams(-1, -2))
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

    fun refresh() {
        val snapshot = if (ReserveTestAds.PRODUCTION_ENABLED) localStore.snapshot()
            else ReserveSnapshot(store.remaining() * 1000, true, true)
        val seconds = snapshot.seconds
        if (renderedSeconds != seconds) {
            renderedSeconds = seconds
            nativeTimer.text = String.format(resources.configuration.locales[0] ?: Locale.getDefault(),
                "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
            nativeTimer.contentDescription = activity.getString(R.string.ux_reserve_accessible_time,
                seconds / 3600, seconds / 60 % 60, seconds % 60)
            if (accessibleLayout) compactProgress.progress = seconds.toInt()
            else {
                gauge.seconds = seconds
                gauge.invalidate()
            }
        }
        val pro = seconds > 0L
        val state = activity.getString(when {
            !snapshot.readable -> R.string.ux_reserve_unavailable
            !pro -> R.string.ux_reserve_basic
            ReserveTestAds.PRODUCTION_ENABLED -> R.string.ux_reserve_pro
            else -> R.string.ux_reserve_test_active
        })
        if (nativeState.text.toString() != state) nativeState.text = state
        nativeState.setTextColor(if (pro) NewEraPalette.success else NewEraPalette.textPrimary)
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
        }
    }
}
