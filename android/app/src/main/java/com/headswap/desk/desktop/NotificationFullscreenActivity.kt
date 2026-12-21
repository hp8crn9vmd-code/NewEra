package com.headswap.desk.desktop

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import com.headswap.desk.ui.InterfaceDesign
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.Toast
import com.headswap.desk.AppLocale
import com.headswap.desk.R
import com.headswap.desk.dex.DesktopModePolicy
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.headswap.desk.notify.HuNotificationLaunch

/** Private managed fullscreen child; neither a component nor a notification supplies an Intent. */
class NotificationFullscreenActivity : Activity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    private lateinit var pane: DesktopAppPane
    private var hardwareBack: FullscreenHardwareBack? = null
    private var proof: Any? = null
    private var mode = -1
    @Volatile internal var launchVisible = false
        private set
    private val parentId get() = display?.displayId ?: -1
    private fun current() = proof?.let { EmbeddedSessionRegistry.isCurrentParent(parentId, it) } == true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ticket = HuNotificationLaunch.consume(intent, parentId, this) ?: run { finish(); return }
        proof = ticket.parentProof
        mode = EmbeddedSessionRegistry.parentMode(parentId) ?: run { finish(); return }
        if (mode != DesktopModePolicy.ANDROID_DESKTOP && mode != DesktopModePolicy.DRIVEDECK) { finish(); return }
        setShowWhenLocked(true)
        if (Build.VERSION.SDK_INT == 33) window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        window.setDecorFitsSystemWindows(false)
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            setOnApplyWindowInsetsListener { view, insets ->
                val safe = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                insets
            }
        }
        pane = DesktopAppPane(this, onOpened = {}, onHome = ::home,
            onError = { Toast.makeText(this, "The notification is no longer available, or the app did not open on the head unit", Toast.LENGTH_LONG).show(); home() },
            fullscreenDriveDeck = true, ownDesktopProfile = mode == DesktopModePolicy.ANDROID_DESKTOP)
        root.addView(pane.view, FrameLayout.LayoutParams(-1, -1))
        root.addView(button("Back", R.drawable.desktop_back) { pane.back() }, position(1))
        root.addView(button("Home", R.drawable.desktop_home, ::home), position(0))
        setContentView(root)
        hardwareBack = FullscreenHardwareBack.attach(this, pane, ::current)
            ?: run { finish(); return }
        pane.openNotification(ticket)
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!::pane.isInitialized || !current()) { finish(); return }
        val ticket = HuNotificationLaunch.consume(intent, parentId, this) ?: return
        pane.openNotification(ticket)
    }
    override fun onResume() {
        super.onResume()
        if (!current()) { finish(); return }
        launchVisible = true
        hardwareBack?.resume()
        window.insetsController?.hide(WindowInsets.Type.systemBars())
        if (::pane.isInitialized) pane.refreshBuffer()
    }
    override fun onPause() {
        launchVisible = false
        hardwareBack?.pause()
        super.onPause()
    }
    override fun onDestroy() {
        hardwareBack?.close()
        hardwareBack = null
        super.onDestroy()
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) hardwareBack?.touchDown()
        return super.dispatchTouchEvent(event)
    }
    @Deprecated("Back belongs to this exact managed child")
    override fun onBackPressed() { if (::pane.isInitialized && current()) pane.back() else finish() }
    private fun home() {
        if (isFinishing) return
        proof?.let { EmbeddedSessionRegistry.requestHome(parentId, it) }
        finish()
    }
    private fun button(label: String, resource: Int, action: () -> Unit) = ImageButton(this).apply {
        contentDescription = label
        setImageResource(resource)
        val visualInset = ((overlayDiameter() - dp(48)) / 2).coerceAtLeast(0)
        val circle = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xE9212932.toInt()); setStroke(dp(1), 0x66FFFFFF) }
        background = InsetDrawable(RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), circle, null), visualInset)
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        val inset = minOf(dp(12) + visualInset, overlayDiameter() / 3)
        setPadding(inset, inset, inset, inset)
        setOnClickListener { if (current()) action() else finish() }
    }
    private fun overlayDiameter() = InterfaceDesign.carOverlayDiameter(
        resources.displayMetrics.widthPixels.coerceAtLeast(1),
        resources.displayMetrics.heightPixels.coerceAtLeast(1),
        dp(InterfaceDesign.CAR_TARGET_DP).coerceAtLeast(1), dp(12), dp(8))

    private fun position(row: Int) = FrameLayout.LayoutParams(overlayDiameter(), overlayDiameter(), Gravity.BOTTOM or Gravity.START).apply {
        marginStart = dp(12); bottomMargin = dp(12) + row * (overlayDiameter() + dp(8))
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density + 0.5f).toInt()
}
