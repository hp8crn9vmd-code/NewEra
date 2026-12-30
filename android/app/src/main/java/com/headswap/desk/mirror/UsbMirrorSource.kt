package com.headswap.desk.mirror

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Path
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import com.headswap.desk.aa.AaBridgeCore
import com.headswap.desk.aa.AaLifecycle
import com.headswap.desk.aa.AaPeer
import com.headswap.desk.aa.DesktopSurfaceListener
import com.headswap.desk.aa.SurfaceVideoInput
import com.headswap.desk.aa.TerminalSource
import com.headswap.desk.aa.TouchPoint
import com.headswap.desk.dex.DesktopConnectionState
import com.headswap.desk.dex.DexState

/** Owns one Android capture grant and one wired head-unit session. */
internal class UsbMirrorSource(
    private val context: Context,
    private val core: AaBridgeCore,
    private val projection: MediaProjection,
    private val attachment: Long,
    private val onLost: (String) -> Unit,
) : AaLifecycle, AaPeer, DesktopSurfaceListener, TerminalSource {
    private val main = Handler(Looper.getMainLooper())
    private val surfaceLock = Any()
    private val screen = checkNotNull(context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY))
    private val windows = context.createDisplayContext(screen)
        .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION, null)
        .getSystemService(WindowManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    // A screen flag on NewEra's Activity would stop working as soon as the user opens another app.
    @Suppress("DEPRECATION")
    private val screenLock = power.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "newera:usb-mirror-screen")
        .apply { setReferenceCounted(false) }
    private var screenRenewAt = 0L
    private var display: VirtualDisplay? = null
    private var surfaceGeneration = 0L
    private var lastPictureAt = 0L

    @Volatile private var input: SurfaceVideoInput? = null
    @Volatile private var ready = false
    @Volatile private var stopped = false
    override val isTerminated: Boolean get() = stopped

    // The touch stream arrives on a transport worker. Keep only a bounded path and dispatch on release.
    private val gestureLock = Any()
    private var stroke: Stroke? = null
    private var pendingGesture = false
    private var lastDispatch = 0L
    @Volatile private var contentSize: Pair<Int, Int>? = null

    private class Stroke(
        val geometry: MirrorGeometry,
        val started: Long,
        val id: Int,
        val path: Path,
        var points: Int = 1,
    )

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() = lost("Screen sharing ended. Tap Connect to share again")
        override fun onCapturedContentResize(width: Int, height: Int) {
            contentSize = width to height
            clearTouch()
        }
    }

    private val watch = object : Runnable {
        override fun run() {
            if (stopped) return
            val now = SystemClock.elapsedRealtime()
            val pictureIsLive = ready && DesktopConnectionState.aliveForIdleTimer(now)
            if (pictureIsLive) lastPictureAt = now
            val message = when {
                !UsbMirrorTouchService.isEnabled -> UsbMirrorAccess.ENABLE_TOUCH
                !cableAttached() -> "USB disconnected"
                !power.isInteractive || keyguard.isKeyguardLocked -> "Unlock the phone and tap Connect to share again"
                core.desktopFirstFrameOverdue() || now - lastPictureAt >= PICTURE_TIMEOUT_MS ->
                    "The car screen stopped receiving video. Tap Connect to share again"
                else -> null
            }
            if (message != null) {
                lost(message)
                return
            }
            if (pictureIsLive && now >= screenRenewAt) synchronized(surfaceLock) {
                if (!stopped) {
                    screenLock.acquire(SCREEN_WAKE_TIMEOUT_MS)
                    screenRenewAt = now + SCREEN_WAKE_TIMEOUT_MS / 2
                }
            }
            main.postDelayed(this, 500)
        }
    }

    override fun start() {
        try {
            synchronized(surfaceLock) {
                if (stopped) return
                projection.registerCallback(projectionCallback, main)
                DexState.running = false
                DexState.displayId = -1
                DexState.independentPhoneLock = null
                DexState.error = null
                DexState.status = "Sharing the phone screen over USB…"
                core.onAaConnecting()
                core.peer = this
                core.enableDesktopSurface(this)
            }
            lastPictureAt = SystemClock.elapsedRealtime()
            main.post(watch)
        } catch (e: RuntimeException) {
            lost("Couldn't start Android screen sharing")
        }
    }

    override fun onSurfaceAvailable(generation: Long, input: SurfaceVideoInput) {
        try {
            synchronized(surfaceLock) {
                if (stopped) return
                val density = context.resources.displayMetrics.densityDpi
                val existing = display
                if (existing == null) {
                    display = checkNotNull(projection.createVirtualDisplay(
                        "NewEra USB screen sharing", input.width, input.height, density,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, input.surface, null, main,
                    ))
                } else {
                    existing.resize(input.width, input.height, density)
                    existing.surface = input.surface
                }
                surfaceGeneration = generation
                this.input = input
            }
            if (!core.desktopSurfaceReady(generation)) onSurfaceClosing(generation)
        } catch (e: RuntimeException) {
            lost("Android couldn't attach screen sharing to the USB picture")
        }
    }

    override fun onSurfaceClosing(generation: Long) {
        synchronized(surfaceLock) {
            if (surfaceGeneration != generation) return
            ready = false
            input = null
            display?.surface = null
            surfaceGeneration = 0
            clearTouch()
        }
    }

    override fun onFirstFrame(generation: Long) {
        synchronized(surfaceLock) {
            if (stopped || surfaceGeneration != generation) return
            ready = true
            DexState.running = true
            DexState.status = "Phone screen · USB"
        }
    }

    private fun touchGeometry(): MirrorGeometry? {
        val output = input ?: return null
        if (!ready || stopped || !DesktopConnectionState.aliveForIdleTimer(SystemClock.elapsedRealtime()) ||
            !power.isInteractive || keyguard.isKeyguardLocked ||
            !UsbMirrorTouchService.isEnabled) return null
        val size = windows.maximumWindowMetrics.bounds
        if (size.width() <= 0 || size.height() <= 0) return null
        // Reject stale geometry and app-window capture rather than mapping touches to another screen area.
        val captured = contentSize
        if (captured != null && (captured.first != size.width() || captured.second != size.height())) return null
        return MirrorGeometry(output.width, output.height, size.width(), size.height(), screen.rotation)
    }

    override fun sendTouch(action: Int, actionIndex: Int, points: List<TouchPoint>) {
        synchronized(gestureLock) {
            val point = points.singleOrNull()
            val geometry = if (action == MotionEvent.ACTION_DOWN) touchGeometry() else stroke?.geometry
            val mapped = point?.let { geometry?.map(it.x, it.y) }
            if (point == null || geometry == null || mapped == null) {
                stroke = null
                return
            }
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    if (stroke != null || pendingGesture) return
                    val path = Path().apply { moveTo(mapped.x, mapped.y) }
                    stroke = Stroke(geometry, SystemClock.elapsedRealtime(), point.id, path)
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    val current = stroke ?: return
                    if (current.id != point.id) {
                        stroke = null
                        return
                    }
                    if (current.points < MAX_POINTS || action == MotionEvent.ACTION_UP) {
                        current.path.lineTo(mapped.x, mapped.y)
                        current.points++
                    }
                    if (action == MotionEvent.ACTION_UP) {
                        stroke = null
                        dispatch(current)
                    }
                }
                else -> stroke = null
            }
        }
    }

    private fun dispatch(stroke: Stroke) {
        if (pendingGesture) return
        pendingGesture = true
        val duration = (SystemClock.elapsedRealtime() - stroke.started).coerceIn(40, 800)
        main.post {
            synchronized(gestureLock) {
                pendingGesture = false
                val now = SystemClock.elapsedRealtime()
                if (now < lastDispatch || touchGeometry() != stroke.geometry || !cableAttached()) return@post
                val gesture = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(stroke.path, 0, duration)).build()
                if (UsbMirrorTouchService.gesture(gesture)) lastDispatch = now + duration
            }
        }
    }

    override fun sendKey(keycode: Int) {
        val action = when (keycode) {
            KeyEvent.KEYCODE_BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            KeyEvent.KEYCODE_HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            else -> return
        }
        main.post {
            if (touchGeometry() != null && cableAttached()) {
                clearTouch()
                UsbMirrorTouchService.navigate(action)
            }
        }
    }

    override fun requestKeyFrame() = Unit

    private fun cableAttached() = UsbMirrorAccess.attachment(context) == attachment

    private fun clearTouch() = synchronized(gestureLock) { stroke = null }

    private fun lost(message: String) {
        main.post { if (!stopped) onLost(message) }
    }

    fun closeCapture() {
        synchronized(surfaceLock) {
            if (stopped) return
            stopped = true
            ready = false
            input = null
            surfaceGeneration = 0
            main.removeCallbacks(watch)
            runCatching { if (screenLock.isHeld) screenLock.release() }
            clearTouch()
            runCatching { display?.release() }
            display = null
            runCatching { projection.unregisterCallback(projectionCallback) }
            runCatching { projection.stop() }
        }
    }

    override fun stop(onDone: () -> Unit) {
        closeCapture()
        if (core.peer === this) core.peer = null
        DexState.running = false
        core.stopDesktopSurface {
            core.onAaEnded(false)
            onDone()
        }
    }

    private companion object {
        const val MAX_POINTS = 128
        const val PICTURE_TIMEOUT_MS = 35_000L
        const val SCREEN_WAKE_TIMEOUT_MS = 60_000L
    }
}
