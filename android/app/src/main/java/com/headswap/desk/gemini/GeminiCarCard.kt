package com.headswap.desk.gemini

import android.app.Activity
import android.app.ActivityOptions
import android.appwidget.AppWidgetHostView
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.SizeF
import android.view.Display
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.headswap.desk.AppLog

/**
 * The car-screen Gemini card: Google's Gemini widget (Live starts from its own button) and, while
 * Live runs, large Hold/Resume/End buttons taken from Live's notification.
 */
internal class GeminiCarCard(private val activity: Activity) {
    private val density = activity.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density + 0.5f).toInt()

    private val host = GeminiWidget.host(activity)
    private var widgetId: Int? = null
    private var widgetView: AppWidgetHostView? = null
    private var stopObserving: (() -> Unit)? = null
    private var listening = false

    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(dp(8), 0, dp(8), dp(12))
    }
    private val widgetFrame = FrameLayout(activity).apply {
        background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(Color.rgb(23, 30, 39)) }
        clipToOutline = true
    }
    private val setupButton = Button(activity).apply {
        isAllCaps = false
        text = "Gemini Live: add the Gemini widget on your phone"
        textSize = 16f
        setOnClickListener { openSetupOnPhone() }
    }
    private val liveRow = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(Color.rgb(20, 52, 38)) }
    }
    private val liveLabel = TextView(activity).apply {
        textSize = 17f
        setTextColor(Color.WHITE)
        setTypeface(typeface, Typeface.BOLD)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    init {
        view.addView(widgetFrame, LinearLayout.LayoutParams(-1, dp(WIDGET_HEIGHT_DP)))
        widgetFrame.addView(setupButton, FrameLayout.LayoutParams(-1, -1))
        liveRow.addView(liveLabel, LinearLayout.LayoutParams(0, -2, 1f))
        view.addView(liveRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        widgetFrame.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) reportSize()
        }
    }

    /** Call from the car Activity's onResume. */
    fun start() {
        if (!GeminiWidget.installed(activity)) { view.visibility = View.GONE; return }
        view.visibility = View.VISIBLE
        if (!listening) { runCatching { host.startListening() }; listening = true }
        refreshWidget()
        if (stopObserving == null) stopObserving = GeminiLive.observe(::renderLive)
        GeminiLive.resync(activity)
        renderLive()
    }

    /** Call from the car Activity's onPause. */
    fun stop() {
        stopObserving?.invoke()
        stopObserving = null
        if (listening) { runCatching { host.stopListening() }; listening = false }
    }

    private fun refreshWidget() {
        val id = GeminiWidget.boundId(activity)
        if (id == widgetId && (id == null || widgetView != null)) return
        widgetFrame.removeAllViews()
        widgetView = null
        widgetId = id
        val created = id?.let { GeminiWidget.createView(activity, host, it) }
        if (created == null) {
            widgetFrame.addView(setupButton, FrameLayout.LayoutParams(-1, -1))
            return
        }
        widgetView = created
        widgetFrame.addView(created, FrameLayout.LayoutParams(-1, -1))
        reportSize()
    }

    private fun reportSize() {
        val hostView = widgetView ?: return
        val w = widgetFrame.width / density
        val h = widgetFrame.height / density
        if (w <= 0f || h <= 0f) return
        runCatching { hostView.updateAppWidgetSize(Bundle(), listOf(SizeF(w, h))) }
    }

    private fun renderLive() {
        val session = GeminiLive.session
        while (liveRow.childCount > 1) liveRow.removeViewAt(1)
        if (session == null) { liveRow.visibility = View.GONE; return }
        liveRow.visibility = View.VISIBLE
        liveLabel.text = "● ${session.title}"
        session.controls.filter { it.kind != GeminiLivePolicy.ControlKind.OTHER }.forEach { control ->
            liveRow.addView(Button(activity).apply {
                isAllCaps = false
                text = control.title
                textSize = 16f
                minWidth = dp(120)
                minHeight = dp(56)
                if (control.kind == GeminiLivePolicy.ControlKind.END) setTextColor(Color.rgb(255, 120, 120))
                setOnClickListener { GeminiLive.send(control) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        }
    }

    private fun openSetupOnPhone() {
        runCatching {
            activity.startActivity(Intent(activity, GeminiWidgetSetupActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle())
            android.widget.Toast.makeText(activity, "Continue on your phone.", android.widget.Toast.LENGTH_SHORT).show()
        }.onFailure { AppLog.i("GEMINI WIDGET: setup unavailable (${it.javaClass.simpleName})", false) }
    }

    companion object { const val WIDGET_HEIGHT_DP = 132 }
}
