package com.headswap.desk.dex

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import com.headswap.desk.AppLog

/**
 * A black page over every app of the phone while the car shows NewEra. It needs the permission to display over other apps;
 * without it only NewEra's own page can go dark ([PhoneScreenIdleController]). One car session owns it. Main thread only.
 *
 * A call always wins: its screen lies below overlays, so the page goes away as soon as the phone rings.
 */
internal class PhoneCurtain(private val context: Context, private val sessionReady: () -> Boolean) {
    private val main = Handler(Looper.getMainLooper())
    private val prefs = DexPrefs(context)
    private val power = context.getSystemService(PowerManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val windows: WindowManager? = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.let {
        context.createDisplayContext(it).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    }?.getSystemService(WindowManager::class.java)
    private val policy = PhoneCurtainPolicy()
    private var timeout: PhoneIdleTimeout? = null
    private var watcher: View? = null
    private var curtain: View? = null
    private var started = false
    private val tick = Runnable { refresh() }
    private val callObserver = AudioManager.OnModeChangedListener { refresh() }

    fun start() {
        if (started) return
        started = true
        current = this
        audio.addOnModeChangedListener(context.mainExecutor, callObserver)
        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        if (current === this) current = null
        main.removeCallbacks(tick)
        audio.removeOnModeChangedListener(callObserver)
        apply(policy.refresh(ready = false, timed = false, now(), 0))
    }

    /** The page can be shown now, or it is shown. */
    fun ready(): Boolean = started && windows != null && Settings.canDrawOverlays(context) && prefs.desktopPanelControl &&
        prefs.phoneScreenMode == PhoneIdleMode.CURTAIN && sessionReady() && audio.mode == AudioManager.MODE_NORMAL &&
        power.isInteractive && !keyguard.isKeyguardLocked && !keyguard.isDeviceLocked

    val shown: Boolean get() = curtain != null

    fun show(on: Boolean): Boolean {
        if (!on) policy.wake(now()) else if (ready()) policy.show() else return false
        refresh()
        return shown == on
    }

    private fun refresh() {
        main.removeCallbacks(tick)
        if (!started) return
        val selected = prefs.phoneIdleTimeout
        if (selected != timeout) { timeout = selected; policy.touched(now()) }
        apply(policy.refresh(ready(), prefs.phoneTimerEnabled, now(), selected.effectiveMs(
            Settings.System.getLong(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 0))))
        main.postDelayed(tick, TICK_MS)
    }

    private fun apply(state: PhoneCurtainPolicy.State) {
        if (state.curtain != shown) {
            curtain = if (state.curtain) add(PhoneCurtainView(context, "NewEra turned the screen black. Double-tap to turn it on.", "Turn on") {
                show(false)
            }, curtainWindow())?.also(::darkenBars) else remove(curtain)
            if (state.curtain && curtain == null) policy.wake(now()) // Android refused the window.
            AppLog.i("DESKTOP PANEL: curtain over all apps=$shown; ${phoneDisplayStatus(context)}", false)
        }
        if (state.watch != (watcher != null)) watcher = if (state.watch) add(TouchWatcher(context) { policy.touched(now()) }, watcherWindow()) else remove(watcher)
    }

    private fun <T : View> add(view: T, params: WindowManager.LayoutParams): T? = try {
        windows?.addView(view, params)
        view
    } catch (e: RuntimeException) { AppLog.e("DESKTOP PANEL: overlay window refused", e); null }

    private fun remove(view: View?): View? {
        if (view != null) runCatching { windows?.removeView(view) }
        return null
    }

    /** Hiding the navigation bar as well would open Android's first-use hint for full-screen pages. */
    private fun darkenBars(view: View) {
        val bars = view.windowInsetsController ?: return
        bars.setSystemBarsAppearance(LIGHT_BARS, LIGHT_BARS)
        bars.hide(WindowInsets.Type.statusBars())
    }

    private fun curtainWindow() = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS, PixelFormat.OPAQUE).apply {
        title = "NewEra phone curtain"
        screenBrightness = 0f
        buttonBrightness = 0f
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    /** One transparent pixel. Android tells it that the phone is touched somewhere, never where or in which app. */
    private fun watcherWindow() = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
        PixelFormat.TRANSPARENT).apply {
        title = "NewEra idle watcher"
        gravity = android.view.Gravity.TOP or android.view.Gravity.START
    }

    private class TouchWatcher(context: Context, private val touched: () -> Unit) : View(context) {
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        @SuppressLint("ClickableViewAccessibility") // Nothing here can be clicked.
        override fun onTouchEvent(event: MotionEvent): Boolean { touched(); return false }
    }

    private fun now(): Long = SystemClock.uptimeMillis()

    companion object {
        private const val TICK_MS = 1_000L
        private const val LIGHT_BARS = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS

        /** The curtain of the running car session. */
        var current: PhoneCurtain? = null
            private set
        /** It covers every app, so NewEra's own page doesn't need one. */
        fun available(context: Context): Boolean = current != null && Settings.canDrawOverlays(context)
    }
}
