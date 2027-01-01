package com.headswap.desk.desktop

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import com.headswap.desk.component.DesktopComponentEntry
import android.util.Log
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import com.headswap.desk.dex.FrontTask
import com.headswap.desk.dex.canBeStarted
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.headswap.desk.embed.FullscreenSlotBusyException
import com.headswap.desk.embed.GuidancePaneVisibility
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The rail stays in the parent Activity. Android owns app tasks in this second, viewport-sized display. */
internal class DesktopAppPane(
    private val activity: Activity,
    private val onOpened: () -> Unit,
    private val onHome: () -> Unit,
    private val onError: (String) -> Unit,
    private val fullscreenDriveDeck: Boolean = false,
    private val ownDesktopProfile: Boolean = !fullscreenDriveDeck,
    private val guidanceVisibility: GuidancePaneVisibility? = null,
) : TextureView.SurfaceTextureListener {
    val view = TextureView(activity).apply {
        surfaceTextureListener = this@DesktopAppPane
        contentDescription = "App window"
        setOnTouchListener { _, event -> forwardTouch(event) }
    }
    private val motionQueue = com.headswap.desk.shared.MotionDispatchBuffer(work)
    private val inputTiming = com.headswap.desk.dex.DesktopInputDiagnostics("child-pane")
    private val uid = Process.myUid()
    private val handover = AppHandover()
    @Volatile private var current: Output? = null
    private var wanted: DesktopAppCatalog.Entry? = null
    private var fromPanel = false
    private var notification: com.headswap.desk.notify.HuNotificationLaunch.Ticket? = null
    data class DashboardLaunch(val provider: DesktopComponentEntry, val current: () -> Boolean)
    private var dashboardLaunch: DashboardLaunch? = null
    @Volatile private var component: DesktopComponentEntry? = null
    private var attachSession: ((Intent) -> Unit)? = null
    @Volatile private var request = 0L

    private class Output(val texture: SurfaceTexture) {
        val token = Binder()
        val surface = Surface(texture)
        @Volatile var retired = false
        @Volatile var handle = 0 // Written only on the serial worker.
        @Volatile var buffer: Buffer? = null
        var appPackage: String? = null
        var dashboardTarget: ComponentName? = null
        var needsFreshChild = false
    }

    private data class Buffer(val width: Int, val height: Int, val density: Int)

    fun open(entry: DesktopAppCatalog.Entry, requestedByPanel: Boolean = false, dashboard: DashboardLaunch? = null) {
        notification = null
        dashboardLaunch = dashboard
        fromPanel = requestedByPanel
        if (component != null) resetChild()
        component = null
        attachSession = null
        wanted = entry
        request++
        current?.let { launch(it, entry) }
    }

    fun openNotification(ticket: com.headswap.desk.notify.HuNotificationLaunch.Ticket) {
        resetChild()
        notification = ticket
        component = null
        attachSession = null
        dashboardLaunch = null
        fromPanel = false
        val entry = DesktopAppCatalog.Entry(ticket.action.packageName, "", ticket.action.packageName)
        wanted = entry
        request++
        current?.let { launch(it, entry) }
    }

    fun openComponent(entry: DesktopComponentEntry, attach: (Intent) -> Unit) {
        resetChild()
        notification = null
        dashboardLaunch = null
        fromPanel = false
        component = entry
        attachSession = attach
        val target = DesktopAppCatalog.Entry(entry.packageName, entry.componentName.className, entry.label)
        wanted = target
        request++
        current?.let { launch(it, target) }
    }

    fun ifComponentForeground(entry: DesktopComponentEntry, action: () -> Unit) {
        val output = current ?: return
        val serial = request
        if (component != entry) return
        work.execute {
            if (output.retired || request != serial || output.handle == 0) return@execute
            if (inFront(output.handle, entry))
                main.post { if (!output.retired && request == serial && component == entry) action() }
        }
    }

    // Called from the media Binder worker; it never waits on the UI thread or returns task data.
    fun isComponentForeground(entry: DesktopComponentEntry): Boolean {
        val serial = request
        val output = current ?: return false
        val handle = output.handle
        if (output.retired || handle <= 0 || component != entry) return false
        return inFront(handle, entry) &&
            !output.retired && output === current && output.handle == handle && component == entry && request == serial
    }

    /** A busy phone may not answer what is in front, and the tap of the driver would be lost without a word.
     * Another publisher needs that proof. The launcher of this app needs only its own live window. */
    private fun inFront(handle: Int, entry: DesktopComponentEntry): Boolean =
        if (entry.builtIn) EmbeddedSessionRegistry.isComponentLeaseAlive(uid, handle)
        else runCatching { EmbeddedSessionRegistry.taskState(uid, handle, entry.packageName) }.getOrNull() == 2

    /** Author reports pixels of its full child, which may use an app-specific render buffer. */
    fun viewportPixels(childPixels: Int): Int {
        val childHeight = current?.buffer?.height ?: return childPixels
        return ((childPixels.toLong() * view.height) / childHeight.coerceAtLeast(1)).toInt()
    }

    fun closeApp() {
        if (component == null) resetChild()
        home()
    }

    /**
     * Ends the app that the driver sees and empties the window. Other open apps stay for their next turn.
     * Waits for Android, so never on the main thread. Its package, or null if nothing was closed.
     */
    fun closeShown(): String? {
        val output = current ?: return null
        val serial = request
        if (component != null || output.retired) return null
        return work.submit(java.util.concurrent.Callable {
            if (output.retired || request != serial || output.handle <= 0) return@Callable null
            EmbeddedSessionRegistry.closeApp(uid, output.handle)?.also {
                main.post { if (!output.retired && request == serial) home() }
            }
        }).get(8, TimeUnit.SECONDS)
    }

    /** An app that the driver opened is in the window, not the panel of another publisher. */
    val showsApp: Boolean get() = component == null && wanted != null

    /**
     * The same for a button: the driver is back on the app page at once, and hears on the main thread whether
     * Android really closed the app. An app chosen meanwhile opens after that, so it is never the one that closes.
     */
    fun closeShown(done: (Boolean) -> Unit) {
        val output = current?.takeIf { showsApp && !it.retired }
        home()
        if (output == null) { done(false); return }
        work.execute {
            val closed = !output.retired && output.handle > 0 &&
                runCatching { EmbeddedSessionRegistry.closeApp(uid, output.handle) }
                    .onFailure { Log.w(TAG, "The app could not be closed", it) }.getOrNull() != null
            main.post { if (!output.retired) done(closed) }
        }
    }

    fun home() {
        notification = null
        dashboardLaunch = null
        if (component != null) resetChild()
        component = null
        attachSession = null
        wanted = null
        request++
        onHome()
    }

    // Do not retain a provider's old tasks under the stock catalog or another app.
    private fun resetChild() {
        val output = current ?: return
        work.execute {
            if (output.retired) return@execute
            output.needsFreshChild = true
            runCatching { releaseChild(output) }.onFailure { Log.w(TAG, "Child release pending", it) }
        }
    }

    private fun releaseChild(output: Output) {
        EmbeddedSessionRegistry.releaseOwnSurface(uid, output.token)
        output.handle = 0
        output.buffer = null
        output.appPackage = null
        output.dashboardTarget = null
        output.needsFreshChild = false
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        texture.setDefaultBufferSize(width, height)
        val output = Output(texture)
        current = output
        wanted?.let { launch(output, it) }
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
        if (current?.texture === texture) refreshBuffer(width, height)
    }

    fun refreshBuffer(width: Int = view.width, height: Int = view.height) {
        val output = current ?: return
        val parent = activity.display?.displayId ?: return
        if (width <= 0 || height <= 0) return
        work.execute {
            val pkg = output.appPackage
            if (!output.retired && pkg != null) runCatching {
                configure(output, parent, pkg, width, height)
            }.onFailure { Log.w(TAG, "Viewport resize failed", it) }
        }
    }

    // Runs on the serial worker. Both the texture size and Android's child display have
    // to switch before input is mapped to the new coordinate space.
    private fun configure(output: Output, parent: Int, pkg: String, width: Int, height: Int) {
        if (output.needsFreshChild) releaseChild(output)
        val g = EmbeddedSessionRegistry.renderGeometry(parent, ownDesktop = ownDesktopProfile, packageName = pkg, width, height)
        val next = Buffer(g[0], g[1], g[2])
        val previous = output.buffer
        output.texture.setDefaultBufferSize(next.width, next.height)
        try {
            if (output.handle == 0) {
                EmbeddedSessionRegistry.releaseOwnSurface(uid, output.token)
                output.handle = EmbeddedSessionRegistry.create(uid, output.surface, output.token,
                    parent, next.width, next.height, next.density, ownDesktop = ownDesktopProfile,
                    fullscreen = fullscreenDriveDeck, guidanceVisibility = guidanceVisibility)
                if (PaneGroundActivity.NEEDED && !fullscreenDriveDeck && component == null)
                    runCatching { EmbeddedSessionRegistry.launchGround(activity, output.handle) }.onFailure { Log.w(TAG, "No ground below the apps", it) }
            } else if (previous != next) {
                EmbeddedSessionRegistry.resize(uid, output.handle, next.width, next.height, next.density)
            }
            output.buffer = next
            if (component == null) EmbeddedSessionRegistry.letFill(activity, output.handle, pkg)
        } catch (error: Exception) {
            if (previous != null) output.texture.setDefaultBufferSize(previous.width, previous.height)
            throw error
        }
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        val output = current ?: return true
        current = null
        output.retired = true
        if (component != null) home()
        work.execute { retire(output) }
        return false // The consumer stays alive until the remote producer has released the Surface.
    }

    private fun retire(output: Output) {
        try {
            EmbeddedSessionRegistry.releaseOwnSurface(uid, output.token)
            output.surface.release()
            output.texture.release()
        } catch (error: Exception) {
            Log.w(TAG, "Waiting for desktop viewport release", error)
            work.schedule({ retire(output) }, 1, TimeUnit.SECONDS)
        }
    }

    private fun launch(output: Output, entry: DesktopAppCatalog.Entry, retry: Int = 0) {
        val serial = request
        val provider = component
        val publicLaunch = fromPanel
        val dashboard = dashboardLaunch
        val attach = attachSession
        val notificationTicket = notification
        val parent = activity.display?.displayId ?: -1
        val width = view.width
        val height = view.height
        work.execute {
            if (output.retired || request != serial) return@execute
            try {
                if (notificationTicket != null) {
                    check(notificationTicket.current(activity))
                    configure(output, parent, entry.packageName, width, height)
                    check(request == serial && !output.retired && notificationTicket.current(activity))
                    EmbeddedSessionRegistry.launchNotification(activity, output.handle, notificationTicket)
                    output.appPackage = entry.packageName
                    awaitNotificationPlacement(output, entry, serial, SystemClock.elapsedRealtime() + 7_000)
                    return@execute
                }
                if (provider != null) {
                    configure(output, parent, entry.packageName, width, height)
                    EmbeddedSessionRegistry.launchDesktopComponent(activity, output.handle, provider) { intent, _ ->
                        check(request == serial && !output.retired)
                        checkNotNull(attach)(intent)
                    }
                    output.appPackage = entry.packageName
                    watchComponent(output, entry, serial, false, SystemClock.elapsedRealtime() + 7_000)
                    return@execute
                }
                if (dashboard != null) {
                    check(dashboard.current()) { "The launcher is not on the car screen" }
                    configure(output, parent, entry.packageName, width, height)
                    if (request != serial || output.retired) return@execute
                    val target = ComponentName(entry.packageName, entry.className)
                    if (output.dashboardTarget == target &&
                        EmbeddedSessionRegistry.taskState(uid, output.handle, entry.packageName) == 2) {
                        main.post { if (!output.retired && request == serial) onOpened() }
                        return@execute
                    }
                    open(output, Attempt(entry, serial, dashboard, front(output)))
                    return@execute
                }
                if (publicLaunch) {
                    configure(output, parent, entry.packageName, width, height)
                    if (request != serial || output.retired) return@execute
                    EmbeddedSessionRegistry.launchPanelApp(activity, output.handle, ComponentName(entry.packageName, entry.className))
                    output.appPackage = entry.packageName
                    main.post { if (!output.retired && request == serial) onOpened() }
                    return@execute
                }
                // The Shizuku producer runs as shell; it must not use a protected entry unavailable to this app.
                val pm = activity.packageManager
                val target = ComponentName(entry.packageName, entry.className)
                val info = pm.getActivityInfo(target, 0)
                val permission = info.permission
                check(info.canBeStarted() &&
                    (permission == null || pm.checkPermission(permission, activity.packageName) == PackageManager.PERMISSION_GRANTED))
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(entry.packageName)
                check(pm.queryIntentActivities(intent, 0).any { it.activityInfo?.name == entry.className })
                configure(output, parent, entry.packageName, width, height)
                if (request != serial || output.retired) return@execute
                if (fullscreenDriveDeck) {
                    EmbeddedSessionRegistry.launch(uid, output.handle, entry.packageName, entry.className)
                    output.appPackage = entry.packageName
                    main.post { if (!output.retired && request == serial) onOpened() }
                } else open(output, Attempt(entry, serial, null, front(output)))
            } catch (error: Exception) {
                if (fullscreenDriveDeck && error is FullscreenSlotBusyException && retry < 10) {
                    main.postDelayed({
                        if (!output.retired && request == serial && current === output) launch(output, entry, retry + 1)
                    }, 150)
                    return@execute
                }
                if (notificationTicket != null) Log.w(TAG, "Notification launch failed: ${error.javaClass.simpleName}")
                else report(entry, "refused", error)
                main.post {
                    if (!output.retired && request == serial) {
                        if (fullscreenDriveDeck) { wanted = null; request++ } else home()
                        onError("“${entry.label}” $NOT_OPENED")
                    }
                }
            }
        }
    }

    /** One tap on an app. [before]: what was in front in this window when it was made. */
    private inner class Attempt(val entry: DesktopAppCatalog.Entry, val serial: Long, val dashboard: DashboardLaunch?,
        val before: FrontTask?) {
        val target = ComponentName(entry.packageName, entry.className)
        fun current(output: Output) = !output.retired && request == serial && dashboard?.current?.invoke() != false
    }

    private fun front(output: Output): FrontTask? =
        runCatching { EmbeddedSessionRegistry.front(output.handle) }.getOrNull()
            ?.let { if (PaneGroundActivity.isIt(activity, it)) FrontTask.NOTHING else it }

    private fun state(output: Output, entry: DesktopAppCatalog.Entry): Int? =
        runCatching { EmbeddedSessionRegistry.taskState(uid, output.handle, entry.packageName) }.getOrNull()

    private fun open(output: Output, attempt: Attempt) {
        try { start(output, attempt, newWindow = false) }
        catch (error: Exception) {
            if (!attempt.current(output)) throw error
            report(attempt.entry, "first way refused", error)
            start(output, attempt, newWindow = true)
        }
    }

    private fun start(output: Output, attempt: Attempt, newWindow: Boolean) {
        val current = { attempt.current(output) }
        output.dashboardTarget = null
        when {
            attempt.dashboard != null -> EmbeddedSessionRegistry.launchDashboardApp(activity, output.handle,
                attempt.dashboard.provider, attempt.target, newWindow, current)
            newWindow -> EmbeddedSessionRegistry.launchInNewTask(activity, output.handle, attempt.target, current)
            else -> EmbeddedSessionRegistry.launch(uid, output.handle, attempt.entry.packageName, attempt.entry.className)
        }
        output.appPackage = attempt.entry.packageName
        awaitApp(output, attempt, newWindow, SystemClock.elapsedRealtime())
    }

    /** The driver sees the app when it is there, or is told that it is not. A tap never ends in silence. */
    private fun awaitApp(output: Output, attempt: Attempt, newWindow: Boolean, since: Long) {
        val entry = attempt.entry
        if (output.retired || request != attempt.serial || output.handle <= 0) return
        val state = state(output, entry)
        val handedOver = state in 0..1 && handover.came(entry.packageName, attempt.before, front(output))
        when (AppPlacement.step(state, SystemClock.elapsedRealtime() - since, lastWay = newWindow, handedOver = handedOver,
            covered = attempt.dashboard != null)) {
            AppPlacement.Step.OPENED -> {
                if (attempt.dashboard != null) output.dashboardTarget = attempt.target
                main.post { if (!output.retired && request == attempt.serial) onOpened() }
                work.schedule({ settle(output, attempt) }, AppPlacement.SETTLE_MS, TimeUnit.MILLISECONDS)
            }
            AppPlacement.Step.WAIT -> work.schedule({ awaitApp(output, attempt, newWindow, since) },
                AppPlacement.POLL_MS, TimeUnit.MILLISECONDS)
            AppPlacement.Step.OTHER_WAY -> {
                report(entry, "not on the car screen yet, trying the other way")
                runCatching { start(output, attempt, newWindow = true) }
                    .onFailure { report(entry, "second way refused", it); failed(output, attempt, NOT_OPENED) }
            }
            AppPlacement.Step.FAILED -> {
                report(entry, "did not appear on the car screen, something else in front=${front(output)?.isEmpty == false}")
                failed(output, attempt, NOT_OPENED)
            }
        }
    }

    /** An app that crashes or ends at once would leave the driver in front of an empty window. */
    private fun settle(output: Output, attempt: Attempt) {
        if (output.retired || request != attempt.serial || output.handle <= 0) return
        val state = state(output, attempt.entry)
        if (state != 0) return
        val front = front(output)
        handover.came(attempt.entry.packageName, attempt.before, front)
        if (!AppPlacement.leftEmpty(state, front)) return
        report(attempt.entry, "ended right after it was opened")
        failed(output, attempt, ENDED)
    }

    /** Why an app did not open, for the log that the driver may send. Apps that open are not written down. */
    private fun report(entry: DesktopAppCatalog.Entry, what: String, error: Throwable? = null) {
        val reason = error?.let { ": ${it.javaClass.simpleName}: ${it.message?.take(300)}" }.orEmpty()
        com.headswap.desk.AppLog.i("APP NOT OPENED: ${entry.key} (Android ${android.os.Build.VERSION.SDK_INT}): $what$reason", false)
    }

    private fun failed(output: Output, attempt: Attempt, what: String) {
        main.post {
            if (!output.retired && request == attempt.serial) {
                home()
                onError("“${attempt.entry.label}” $what")
            }
        }
    }

    private fun awaitNotificationPlacement(output: Output, entry: DesktopAppCatalog.Entry, serial: Long, deadline: Long) {
        if (output.retired || request != serial || output.handle <= 0) return
        val state = runCatching { EmbeddedSessionRegistry.taskState(uid, output.handle, entry.packageName) }.getOrNull()
        if (state == 2) {
            main.post { if (!output.retired && request == serial) onOpened() }
        } else if (SystemClock.elapsedRealtime() >= deadline) {
            main.post { if (!output.retired && request == serial) {
                wanted = null; request++
                onError("The notification's app did not appear on the head unit screen.")
            } }
        } else work.schedule({ awaitNotificationPlacement(output, entry, serial, deadline) }, 200, TimeUnit.MILLISECONDS)
    }

    // Launch success alone does not prove placement. ActivityManager observations are
    // bounded by the existing task query; a crash/missing task returns to stock without relaunch.
    private fun watchComponent(output: Output, entry: DesktopAppCatalog.Entry, serial: Long,
        confirmed: Boolean, initialDeadline: Long, previousDelay: Long = 300) {
        if (output.retired || request != serial || output.handle <= 0) return
        val state = runCatching { EmbeddedSessionRegistry.taskState(uid, output.handle, entry.packageName) }.getOrNull()
        val leaseAlive = EmbeddedSessionRegistry.isComponentLeaseAlive(uid, output.handle)
        if (PanelPlacement.lost(confirmed, state, leaseAlive, SystemClock.elapsedRealtime() >= initialDeadline)) {
            Log.w(TAG, "Panel placement lost: package=${entry.packageName} state=$state confirmed=$confirmed")
            main.post {
                if (!output.retired && request == serial) {
                    home()
                    onError("“${entry.label}” exited or did not appear in its window.")
                }
            }
            return
        }
        if (!confirmed && state == 2) main.post { if (!output.retired && request == serial) onOpened() }
        val placed = confirmed || state == 2
        val delay = PanelPlacement.pollDelay(placed, state, previousDelay)
        work.schedule({ watchComponent(output, entry, serial, placed, initialDeadline, delay) },
            delay, TimeUnit.MILLISECONDS)
    }

    private val looking = java.util.concurrent.atomic.AtomicBoolean()

    /** The page in front of the open app, told on the main thread. Never holds up the touches of the driver. */
    fun look(done: (FrontTask?) -> Unit) {
        val output = current ?: return
        val serial = request
        if (!showsApp || output.handle <= 0 || !looking.compareAndSet(false, true)) return
        looks.execute {
            val now = try { if (output.retired) null else front(output) } finally { looking.set(false) }
            main.post { if (!output.retired && request == serial) done(now) }
        }
    }

    /** The app in this window for the voice input, as long as nothing else has taken its place. */
    fun voiceScreen(): com.headswap.desk.voice.VoiceScreen? {
        val entry = wanted ?: return null
        val output = current ?: return null
        if (component != null || output.handle <= 0) return null
        return PaneVoiceScreen(activity, entry.packageName, output.handle) { !output.retired && current === output && wanted === entry }
    }

    /** Snapshot only our output/request identity; never query another application's UI. */
    fun captureBackOwner(): () -> Boolean {
        val serial = request
        val output = current
        val entry = wanted
        return { request == serial && current === output && wanted === entry && output?.retired != true }
    }

    fun back() {
        motionQueue.barrier()
        val entry = wanted ?: return home()
        val output = current ?: return home()
        val serial = request
        work.execute {
            if (output.retired || output.handle <= 0) return@execute
            runCatching {
                val before = front(output)
                EmbeddedSessionRegistry.back(uid, output.handle)
                if (fullscreenDriveDeck) work.schedule({
                    if (!output.retired && state(output, entry) in 0..1) main.post { if (!output.retired && request == serial) home() }
                }, 500, TimeUnit.MILLISECONDS)
                else work.schedule({ awaitBack(output, entry, serial, before, SystemClock.elapsedRealtime(), seen = false) },
                    PaneBack.POLL_MS, TimeUnit.MILLISECONDS)
            }.onFailure { Log.w(TAG, "Desktop Back failed", it) }
        }
    }

    /** [seen]: the app had left at the look before this one. One look alone may fall between two pages. */
    private fun awaitBack(output: Output, entry: DesktopAppCatalog.Entry, serial: Long, before: FrontTask?, since: Long, seen: Boolean) {
        if (output.retired || request != serial || output.handle <= 0) return
        val now = front(output)
        val left = PaneBack.left(before, now, handover.standsIn(entry.packageName, now))
        if (left && seen) { main.post { if (!output.retired && request == serial) home() }; return }
        if (!left && SystemClock.elapsedRealtime() - since > PaneBack.PATIENCE_MS) return
        work.schedule({ awaitBack(output, entry, serial, before, since, left) }, PaneBack.POLL_MS, TimeUnit.MILLISECONDS)
    }

    private fun forwardTouch(event: MotionEvent): Boolean {
        val output = current ?: return false
        if (wanted == null || event.pointerCount !in 1..2 || event.actionMasked !in TOUCH_ACTIONS) return false
        val action = event.actionMasked
        val index = event.actionIndex
        val ids = IntArray(event.pointerCount) { event.getPointerId(it) }
        val xs = FloatArray(ids.size) { event.getX(it) }
        val ys = FloatArray(ids.size) { event.getY(it) }
        val width = view.width
        val height = view.height
        if (width <= 0 || height <= 0) return false
        val serial = request
        val coordinates = output.buffer ?: return true
        val arrivedNs = SystemClock.elapsedRealtimeNanos()
        val key = if (action == MotionEvent.ACTION_MOVE) listOf(output.token, serial, coordinates, width, height, ids.toList()) else null
        motionQueue.submit(key) {
            if (!output.retired && output === current && request == serial && output.buffer == coordinates && output.handle > 0) runCatching {
                val startedNs = SystemClock.elapsedRealtimeNanos()
                val buffer = coordinates
                for (i in xs.indices) {
                    xs[i] = (xs[i] * buffer.width / width).coerceIn(0f, (buffer.width - 1).toFloat())
                    ys[i] = (ys[i] * buffer.height / height).coerceIn(0f, (buffer.height - 1).toFloat())
                }
                var succeeded = false
                try {
                    EmbeddedSessionRegistry.touchPoints(uid, output.handle, action, index, ids, xs, ys)
                    succeeded = true
                } finally {
                    inputTiming.completed(serial, arrivedNs, startedNs, SystemClock.elapsedRealtimeNanos(), 0, succeeded)
                        ?.let { com.headswap.desk.AppLog.i(it + " coalescedMoves=${motionQueue.coalescedCount()}", false) }
                }
            }.onFailure { Log.w(TAG, "Desktop touch rejected", it) }
        }
        return true
    }

    private companion object {
        const val TAG = "HeadSwapDesktopPane"
        const val NOT_OPENED = "could not be opened on the car screen."
        const val ENDED = "closed by itself."
        val main = Handler(Looper.getMainLooper())
        val work = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "headswap-desktop-pane").apply { isDaemon = true }
        }
        val looks = Executors.newSingleThreadExecutor { r -> Thread(r, "headswap-desktop-look").apply { isDaemon = true } }
        val TOUCH_ACTIONS = setOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_MOVE,
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP)
    }
}
