package com.headswap.desk.embed

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Process
import com.headswap.desk.component.DesktopComponentPolicy
import com.headswap.desk.component.DesktopComponentEntry
import com.headswap.desk.component.DesktopComponents
import android.util.Log
import android.view.Surface
import com.headswap.desk.AppLog
import com.headswap.desk.CarLifeState
import com.headswap.desk.cluster.ShellManeuverSample
import com.headswap.desk.cluster.YandexGuidanceCard
import com.headswap.desk.aa.DesktopGeometryPolicy
import com.headswap.desk.desktop.AppScale
import com.headswap.desk.dex.AppFill
import com.headswap.desk.dex.DelegatedDesktopInstrumentation
import com.headswap.desk.dex.DesktopModePolicy
import com.headswap.desk.dex.FrontTask
import com.headswap.desk.dex.EmbeddedDisplayPolicy
import com.headswap.desk.dex.IDexUserService
import com.headswap.desk.dex.DesktopTouchState
import com.headswap.desk.dex.canBeStarted
import com.headswap.desk.shared.DesktopRenderPolicy
import java.util.concurrent.Executors
import java.util.concurrent.ExecutorService
import java.util.concurrent.ExecutionException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Written by the host UI. Each reveal invalidates samples started before the pane was covered. */
internal class GuidancePaneVisibility {
    @Volatile var visibleEpoch: Any? = Any()
        private set
    private var closed = false

    fun show(shown: Boolean) {
        if (!closed && shown != (visibleEpoch != null)) visibleEpoch = if (shown) Any() else null
    }

    fun close() {
        closed = true
        visibleEpoch = null
    }
}

/** Session authority stays in HeadSwap. Public handles are unrelated to Android display IDs. */
internal object EmbeddedSessionRegistry {
    private class Parent(val owner: Any, val remote: IDexUserService, val displayId: Int, val calls: ExecutorService,
        val mode: Int, @Volatile var density: Int, @Volatile var scales: Map<String, AppScale>, val shizuku: Boolean,
        val nativeLifetime: IBinder, val densityChanged: (Int) -> Unit) {
        // Another publisher may ask for its own density only while an app has a size of its own.
        fun bufferDensity(requested: Int): Int = if (scales.isNotEmpty()) requested else density
    }
    private class Lease(val handle: Int, val uid: Int, val parent: Parent, val token: IBinder, val fullscreen: Boolean,
        val guidanceVisibility: GuidancePaneVisibility?) {
        lateinit var death: IBinder.DeathRecipient
        @Volatile var displayId = -1
        @Volatile var linked = false
        @Volatile var packageName: String? = null
        var closing: CompletableFuture<Unit>? = null // Guarded by lock.
    }
    private val lock = Any()
    private var parent: Parent? = null
    private val leases = HashMap<Int, Lease>()
    private val nextHandle = AtomicInteger(1000)
    private val cleanup = Executors.newSingleThreadExecutor { r ->
        Thread(r, "headswap-embedded-cleanup").apply { isDaemon = true }
    }

    fun activate(owner: Any, remote: IDexUserService, displayId: Int, calls: ExecutorService, mode: Int,
        density: Int, scales: Map<String, AppScale> = emptyMap(), shizuku: Boolean = false, nativeLifetime: IBinder = remote.asBinder(),
        densityChanged: (Int) -> Unit = {}) = synchronized(lock) {
        require(displayId > 0)
        DesktopGeometryPolicy.requireDensity(density)
        check(parent == null || parent?.owner === owner) { "The previous desktop is still active" }
        check(nativeLifetime.isBinderAlive) { "The desktop provider has exited" }
        parent = Parent(owner, remote, displayId, calls, mode, density, scales.toMap(), shizuku, nativeLifetime, densityChanged)
    }

    /** The user's new choice reaches a running car screen at once, an open app included. */
    fun updateScales(scales: Map<String, AppScale>) {
        synchronized(lock) { parent?.let { it.scales = scales.toMap() } }
        sizesChanged?.invoke()
    }

    /** The user's new size of the bar, for the page that is on the car screen now. */
    fun barChanged() { sizesChanged?.invoke() }

    /** Set by the page on the car screen while it is there. Called on any thread. */
    @Volatile var sizesChanged: (() -> Unit)? = null

    /** A car screen is running that can take another size of text and buttons without a new connection. */
    val takesDensity: Boolean get() = synchronized(lock) {
        parent?.let { it.mode != DesktopModePolicy.SAMSUNG_DEX && it.nativeLifetime.isBinderAlive } == true
    }

    /** Another size of everything on the running car screen. [done] tells on a worker whether Android took it. */
    fun changeDensity(density: Int, done: (Boolean) -> Unit) {
        DesktopGeometryPolicy.requireDensity(density)
        val active = synchronized(lock) { parent } ?: return done(false)
        cleanup.execute {
            val before = active.density
            val changed = runCatching {
                // First here: the page on the car screen starts again as soon as the display has changed.
                active.density = density
                call(active) { it.setDesktopDensity(density) }
            }.onFailure { active.density = before; Log.w("HeadSwapEmbedded", "Density not changed", it) }.isSuccess
            if (changed) active.densityChanged(density) // A picture that starts anew in this connection keeps it.
            AppLog.i("DESKTOP density $before -> $density: ${if (changed) "changed" else "not changed"}", false)
            done(changed)
        }
    }

    /** Buffer width, height and density of this app in a window of this size. */
    fun renderGeometry(parentId: Int, ownDesktop: Boolean, packageName: String, width: Int, height: Int): IntArray = synchronized(lock) {
        val active = checkNotNull(parent) { "The desktop isn't ready yet" }
        EmbeddedGatewayPolicy.requireParent(active.mode, parentId, active.displayId, ownDesktop)
        EmbeddedDisplayPolicy.requirePackage(packageName)
        AppScale.geometry(active.scales[packageName], width, height, active.density)
    }

    /** In-process capability. A reused numeric display ID never authenticates a successor session. */
    fun captureParent(parentId: Int): Any? = synchronized(lock) {
        parent?.takeIf { it.displayId == parentId && it.nativeLifetime.isBinderAlive }
    }
    fun isCurrentParent(parentId: Int, proof: Any): Boolean = synchronized(lock) {
        parent === proof && parent?.displayId == parentId && parent?.nativeLifetime?.isBinderAlive == true
    }
    fun parentMode(parentId: Int): Int? = synchronized(lock) { parent?.takeIf { it.displayId == parentId }?.mode }
    /** Uses the producer's existing Home/profile path; no UI intent guesses the selected component. */
    fun requestHome(parentId: Int, proof: Any): Boolean {
        val active = synchronized(lock) { parent?.takeIf { it === proof && it.displayId == parentId && it.nativeLifetime.isBinderAlive } } ?: return false
        cleanup.execute {
            runCatching { call(active) { remote ->
                check(isCurrentParent(parentId, proof))
                remote.showDesktop()
            } }
        }
        return true
    }


    fun renderConfig(parentId: Int, ownDesktop: Boolean, packageName: String? = null): IntArray = synchronized(lock) {
        val active = checkNotNull(parent) { "The desktop isn't ready yet" }
        EmbeddedGatewayPolicy.requireParent(active.mode, parentId, active.displayId, ownDesktop)
        // Older companions have one flag for both maps. Never turn on a package the user removed.
        val corrected = if (packageName == null) DesktopRenderPolicy.DEFAULT_PACKAGES.all { active.scales[it] == AppScale.FINER }
            else {
                EmbeddedDisplayPolicy.requirePackage(packageName)
                active.scales[packageName] == AppScale.FINER
            }
        intArrayOf(active.density, if (corrected) 1 else 0)
    }

    /** UI overlays can target only the current live parent, never display 0 or an unrelated monitor. */
    fun ownsParentDisplay(id: Int): Boolean = synchronized(lock) {
        id > 0 && parent?.let { it.displayId == id && it.remote.asBinder().isBinderAlive } == true
    }

    fun isAndroidDesktop(id: Int): Boolean = synchronized(lock) {
        id > 0 && parent?.let { it.displayId == id && it.mode == DesktopModePolicy.ANDROID_DESKTOP } == true
    }

    private data class GuidanceTarget(val parent: Parent, val displayId: Int, val child: Lease?, val pkg: String?,
        val visibleEpoch: Any? = null)

    /** Called with lock. Never query the phone display or tiles hidden behind a fullscreen app. */
    private fun guidanceTargets(packages: Set<String> = YandexGuidanceCard.PACKAGES): List<GuidanceTarget> {
        if (!CarLifeState.running) return emptyList()
        val active = parent?.takeIf { it.remote.asBinder().isBinderAlive && it.nativeLifetime.isBinderAlive } ?: return emptyList()
        val current = leases.values.filter { it.parent === active }
        if (current.isEmpty()) return listOf(GuidanceTarget(active, active.displayId, null, null))
        val foreground = current.filter { it.fullscreen }.ifEmpty { current }
        return foreground.mapNotNull { lease ->
            val pkg = lease.packageName
            val visibleEpoch = lease.guidanceVisibility?.let { it.visibleEpoch ?: return@mapNotNull null }
            if (lease.displayId <= 0 || lease.closing != null || !lease.token.isBinderAlive || pkg !in packages) null
            else GuidanceTarget(active, lease.displayId, lease, pkg, visibleEpoch)
        }.sortedBy { it.child?.handle }
    }

    fun guidanceDisplayIds(): List<Int> = synchronized(lock) { guidanceTargets().map { it.displayId } }

    /** A provider reads only its own visible Activity. Capture leases before IPC and validate them after. */
    fun adapterGuidanceScope(pkg: String): Map<Int, Any> = synchronized(lock) {
        guidanceTargets(setOf(pkg)).associate { it.displayId to it }
    }

    /** Capture the active lease around the bounded shell read. A replacement task, display or
     * connection cannot supply a late result to a new session. The caller is a HUD worker. */
    private fun readGuidance(displayId: Int, shizuku: Boolean,
        read: (IDexUserService) -> ShellManeuverSample): ShellManeuverSample {
        val target = synchronized(lock) { guidanceTargets().find { it.parent.shizuku == shizuku && it.displayId == displayId } }
            ?: return ShellManeuverSample.Unavailable
        val result = try { read(target.parent.remote) }
        catch (_: android.os.RemoteException) { return ShellManeuverSample.Unavailable }
        catch (_: RuntimeException) { return ShellManeuverSample.Unavailable }
        if (result is ShellManeuverSample.Card && !YandexGuidanceScope.allows(target.pkg, result.packageName))
            return ShellManeuverSample.Unavailable
        return synchronized(lock) { if (target in guidanceTargets()) result else ShellManeuverSample.Unavailable }
    }

    fun readShizukuGuidance(displayId: Int, includeRoad: Boolean = false): ShellManeuverSample = readGuidance(displayId, true) {
        ShellManeuverSample.decode(if (includeRoad) it.readShizukuGuidanceWithRoad(displayId) else it.readShizukuGuidance(displayId))
    }

    fun readDelegatedGuidance(displayId: Int, read: () -> ShellManeuverSample): ShellManeuverSample =
        readGuidance(displayId, false) { read() }

    /** Revalidate the captured pane before every asynchronous Assist callback, including hide/reveal. */
    fun readDelegatedGuidanceScoped(displayId: Int, read: (() -> Unit) -> ShellManeuverSample): ShellManeuverSample {
        val target = synchronized(lock) { guidanceTargets().find { !it.parent.shizuku && it.displayId == displayId } }
            ?: return ShellManeuverSample.Unavailable
        val requireCurrent = { check(synchronized(lock) { target in guidanceTargets() }) { "Guidance pane changed" } }
        return readDelegatedGuidance(displayId) { read(requireCurrent) }
    }

    /** Reject new operations immediately; retained leases can still acknowledge producer release. */
    fun deactivate(owner: Any) = synchronized(lock) {
        if (parent?.owner === owner) parent = null
    }

    /** Called only after stop ACK or confirmed shell process death. */
    fun producerStopped(owner: Any) {
        val completed = synchronized(lock) {
            if (parent?.owner === owner) parent = null
            leases.values.filter { it.parent.owner === owner }.also { list -> list.forEach { leases.remove(it.handle) } }
        }
        completed.forEach { it.closing?.complete(Unit); unlink(it) }
    }

    fun create(uid: Int, surface: Surface, token: IBinder, requestedParent: Int,
        width: Int, height: Int, density: Int, ownDesktop: Boolean = false, fullscreen: Boolean = false,
        guidanceVisibility: GuidancePaneVisibility? = null): Int {
        EmbeddedGatewayPolicy.requireGeometry(width, height, density)
        require(surface.isValid && token.isBinderAlive) { "Embedded app surface unavailable" }
        val lease = synchronized(lock) {
            val active = checkNotNull(parent) { "The desktop isn't ready yet" }
            EmbeddedGatewayPolicy.requireParent(active.mode, requestedParent, active.displayId, ownDesktop)
            check(active.remote.asBinder().isBinderAlive) { "The desktop service has ended" }
            require(leases.values.none { it.token == token }) { "Surface token already in use" }
            if (fullscreen) {
                EmbeddedGatewayPolicy.requireFullscreenCaller(active.mode, uid, android.os.Process.myUid())
                if (leases.values.any { it.fullscreen }) throw FullscreenSlotBusyException()
            } else EmbeddedGatewayPolicy.requireCanAllocate(leases.values.count { !it.fullscreen })
            Lease(nextHandle.incrementAndGet(), uid, active, token, fullscreen, guidanceVisibility).also { leases[it.handle] = it }
        }
        lease.death = IBinder.DeathRecipient {
            cleanup.execute { runCatching { close(lease) }.onFailure { Log.w("HeadSwapEmbed", "Companion cleanup pending", it) } }
        }
        try {
            token.linkToDeath(lease.death, 0)
            lease.linked = true
            activeCall(lease) {
                val bufferDpi = lease.parent.bufferDensity(density)
                val id = if (fullscreen) it.createFullscreenChildDisplay(surface, token, width, height, bufferDpi)
                else it.createChildDisplay(surface, token, width, height, bufferDpi)
                check(id > 0 && id != requestedParent) { "The app didn't get a separate display" }
                lease.displayId = id
            }
            synchronized(lock) {
                check(parent === lease.parent && leases[lease.handle] === lease && token.isBinderAlive) {
                    "Desktop session ended"
                }
            }
            return lease.handle
        } catch (error: Throwable) {
            // Never claim that a Surface can be freed if its producer might still be alive.
            runCatching { close(lease) }.onFailure { Log.w("HeadSwapEmbed", "Failed creation cleanup pending", it) }
            throw error
        }
    }

    private fun active(uid: Int, handle: Int): Lease = synchronized(lock) {
        val lease = checkNotNull(leases[handle]) { "Embedded window already closed" }
        if (lease.uid != uid) throw SecurityException("Embedded window belongs to someone else")
        check(parent === lease.parent && lease.token.isBinderAlive) { "Desktop session ended" }
        lease
    }

    /** Local lease liveness is independent of a delayed or unavailable ActivityManager observation. */
    fun isComponentLeaseAlive(uid: Int, handle: Int): Boolean = synchronized(lock) {
        val lease = leases[handle] ?: return@synchronized false
        lease.uid == uid && parent === lease.parent && lease.parent.mode == DesktopModePolicy.ANDROID_DESKTOP &&
            !lease.fullscreen && lease.displayId > 0 && lease.closing == null && lease.token.isBinderAlive &&
            lease.parent.remote.asBinder().isBinderAlive
    }

    fun resize(uid: Int, handle: Int, width: Int, height: Int, density: Int) {
        EmbeddedGatewayPolicy.requireGeometry(width, height, density)
        val lease = active(uid, handle)
        activeCall(lease) { it.resizeChildDisplay(lease.token, width, height, lease.parent.bufferDensity(density)) }
    }
    fun launch(uid: Int, handle: Int, packageName: String, className: String) {
        EmbeddedGatewayPolicy.requireComponent(packageName, className)
        val lease = active(uid, handle)
        activeCall(lease) {
            val settings = packageName == "com.android.settings"
            try {
                it.launchChildApp(lease.token, packageName, className)
                lease.packageName = packageName
                if (settings) AppLog.i("SYSTEM SETTINGS: launch accepted component=$className display=${lease.displayId}", false)
            } catch (error: Exception) {
                if (settings) AppLog.e("SYSTEM SETTINGS: launch failed component=$className display=${lease.displayId}", error)
                throw error
            }
        }
    }
    /** Internal-only: providers never receive this gateway or the child display ID. Start as our
     * ordinary Activity UID, including when the producer of this particular display runs as shell. */
    fun launchDesktopComponent(activity: Activity, handle: Int, target: DesktopComponentEntry,
        decorate: (Intent, Int) -> Unit) {
        launchHostChild(activity, handle, target.componentName, decorate) {
            val selected = DesktopComponents.selected(activity)
            check(selected == target) {
                "The desktop component has changed"
            }
            // A warm provider also opened on the phone keeps its own task there.
            Intent(DesktopComponents.ACTION).addCategory(Intent.CATEGORY_DEFAULT).addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
    }

    /** A panel request cannot inherit Shizuku's launch permissions. Resolve it at dispatch
     * on the ordinary host UID, exactly as a public MAIN/LAUNCHER entry in this Android user. */
    fun launchPanelApp(activity: Activity, handle: Int, target: ComponentName) {
        launchHostChild(activity, handle, target, { _, _ -> }) {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(target.packageName)
            check(activity.packageManager.queryIntentActivities(launcher, 0).any {
                val info = it.activityInfo
                info.packageName == target.packageName && info.name == target.className && info.canBeStarted() &&
                    info.permission.isNullOrEmpty() &&
                    DesktopComponentPolicy.supportsIsolatedTask(info.launchMode, info.documentLaunchMode,
                        info.flags and ActivityInfo.FLAG_ALLOW_TASK_REPARENTING != 0)
            }) { "The app doesn't support an independent task in the panel window" }
            launcher.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
    }

    /** Opens an app that the selected launcher asked for. The tap is the driver's choice, so nothing is
     * asked: like in Android Desktop, an app that is open on the phone continues on the car screen.
     * Only a public launcher entry is accepted, whichever of the two ways starts it.
     * [newWindow]: the second way, a separate task started as the ordinary host UID. */
    fun launchDashboardApp(activity: Activity, handle: Int, provider: DesktopComponentEntry,
        target: ComponentName, newWindow: Boolean, stillCurrent: () -> Boolean) {
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(target.packageName)
        val pm = activity.packageManager
        fun requireCurrent() = check(stillCurrent() && provider.profileChrome &&
            provider == DesktopComponents.selected(activity)) { "The launcher has changed" }
        requireCurrent()
        check(EmbeddedGatewayPolicy.allowsLauncherPackage(target.packageName, activity.packageName) &&
            target.packageName != provider.packageName)
        // The activity behind an alias is not looked up: it may be switched off while its alias works.
        check(pm.queryIntentActivities(query, 0).mapNotNull { it.activityInfo }.any {
            it.packageName == target.packageName && it.name == target.className && it.canBeStarted() &&
                it.permission.isNullOrEmpty()
        }) { "The app is unavailable on the desktop" }
        if (newWindow) {
            launchHostChild(activity, handle, target, { _, _ -> requireCurrent() }) {
                query.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
            return
        }
        val lease = active(Process.myUid(), handle)
        EmbeddedGatewayPolicy.requireComponentChild(lease.parent.mode, lease.fullscreen,
            activity.display?.displayId ?: -1, lease.parent.displayId, lease.displayId)
        requireCurrent()
        launch(Process.myUid(), handle, target.packageName, target.className)
    }

    /** The second way for an app of Android Desktop: a task of its own, started as the ordinary host UID. */
    fun launchInNewTask(activity: Activity, handle: Int, target: ComponentName, stillCurrent: () -> Boolean) {
        launchHostChild(activity, handle, target, { _, _ -> check(stillCurrent()) { "Another app was chosen" } }) {
            check(EmbeddedGatewayPolicy.allowsLauncherPackage(target.packageName, activity.packageName))
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(target.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
    }

    /** NewEra's own empty page below the apps of a window, see [com.headswap.desk.desktop.PaneGroundActivity]. */
    fun launchGround(activity: Activity, handle: Int) {
        launchHostChild(activity, handle, ComponentName(activity, com.headswap.desk.desktop.PaneGroundActivity::class.java), { _, _ -> }) {
            Intent().addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
    }

    /** A search that the driver spoke, through a door that the app in this window publishes for everybody. */
    fun launchQuery(activity: Activity, handle: Int, query: Intent, stillCurrent: () -> Boolean) {
        val target = checkNotNull(query.component)
        launchHostChild(activity, handle, target, { _, _ -> check(stillCurrent()) { "Another app was chosen" } }) {
            check(EmbeddedGatewayPolicy.allowsLauncherPackage(target.packageName, activity.packageName))
            Intent(query)
        }
    }

    private fun launchHostChild(activity: Activity, handle: Int, target: ComponentName,
        decorate: (Intent, Int) -> Unit, resolve: () -> Intent) {
        val lease = active(Process.myUid(), handle)
        activeCall(lease) { remote ->
            val id = lease.displayId
            EmbeddedGatewayPolicy.requireComponentChild(lease.parent.mode, lease.fullscreen,
                activity.display?.displayId ?: -1, lease.parent.displayId, id)
            val context = activity.applicationContext
            val intent = resolve().setComponent(target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            check(context.packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS) &&
                context.getSystemService(ActivityManager::class.java).isActivityStartAllowedOnDisplay(context, id, intent)) {
                "Android didn't allow launching on the desktop's child display"
            }
            decorate(intent, id)
            remote.trackDesktopChildLaunch(lease.token, target.packageName)
            synchronized(lock) {
                check(parent === lease.parent && leases[handle] === lease && lease.closing == null &&
                    lease.token.isBinderAlive && !activity.isDestroyed)
            }
            context.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle())
            lease.packageName = target.packageName
        }
    }

    /**
     * The page that a notification leads to, in the window where its app is open already. The app itself starts it, so
     * only its own pages come, and Android lets it do so because it is on this display.
     */
    @Suppress("DEPRECATION") // MODE_BACKGROUND_ACTIVITY_START_ALLOWED: Android 14 and 15 know no other
    fun launchNotice(activity: Activity, handle: Int, packageName: String, page: android.app.PendingIntent, stillCurrent: () -> Boolean) {
        check(page.isActivity && page.creatorPackage == packageName)
        val lease = active(Process.myUid(), handle)
        activeCall(lease) { remote ->
            EmbeddedGatewayPolicy.requireComponentChild(lease.parent.mode, lease.fullscreen,
                activity.display?.displayId ?: -1, lease.parent.displayId, lease.displayId)
            remote.trackDesktopChildLaunch(lease.token, packageName)
            check(stillCurrent() && lease.packageName == packageName && !activity.isDestroyed) { "Another app was chosen" }
            val options = ActivityOptions.makeBasic().setLaunchDisplayId(lease.displayId)
            if (android.os.Build.VERSION.SDK_INT >= 36)
                options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
            else if (android.os.Build.VERSION.SDK_INT >= 34)
                options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            page.send(activity, 0, null, null, null, null, options.toBundle())
        }
    }

    /**
     * From now on this app takes the shape of its window, see [AppFill]. Before it is opened: a page that is there keeps
     * its shape. Where Android refuses, the app opens as Android shows it.
     */
    internal fun letFill(context: android.content.Context, handle: Int, packageName: String) {
        if (packageName == context.packageName) return
        runCatching {
            val lease = active(Process.myUid(), handle)
            AppFill.Record(context).opened(packageName) { apps, on ->
                if (lease.parent.shizuku) activeCall(lease) { it.letAppsFill(apps.toTypedArray(), on) }
                else DelegatedDesktopInstrumentation.lending(AppFill.PERMISSIONS) { AppFill.switch(apps, on) }
            }
        }.onFailure { AppLog.i("APP SHAPES: an app keeps its own: ${(it.cause ?: it).javaClass.simpleName}", false) }
    }

    fun touch(uid: Int, handle: Int, action: Int, x: Float, y: Float) {
        val lease = active(uid, handle)
        activeCall(lease) { it.injectChildTouch(lease.token, action, x, y) }
    }
    fun touchPoints(uid: Int, handle: Int, action: Int, actionIndex: Int, pointerIds: IntArray,
        xs: FloatArray, ys: FloatArray) {
        DesktopTouchState.validate(action, actionIndex, pointerIds, xs, ys)
        val lease = active(uid, handle)
        activeCall(lease) { it.injectChildTouchPoints(lease.token, action, actionIndex, pointerIds, xs, ys) }
    }
    fun back(uid: Int, handle: Int) {
        val lease = active(uid, handle)
        activeCall(lease) { it.injectChildBack(lease.token) }
    }
    fun producerLifetime(uid: Int, handle: Int): IBinder {
        val lease = active(uid, handle)
        return activeCall(lease) { it.childProducerLifetime(lease.token) }
    }
    fun taskState(uid: Int, handle: Int, packageName: String): Int {
        val lease = active(uid, handle)
        if (lease.packageName == null) return 0 // A newly created owned display has no app task yet.
        if (lease.packageName != packageName) return 0 // Only the app explicitly launched into this lease is tracked.
        return activeCall(lease) { it.childTaskState(lease.token, packageName) }
    }
    /** What is in front in this window, whoever it is. null if unknown. For the host alone, never for a companion. */
    internal fun front(handle: Int): FrontTask? {
        val lease = active(Process.myUid(), handle)
        if (lease.packageName == null) return FrontTask.NOTHING
        return FrontTask.decode(activeCall(lease) { it.childFront(lease.token) })
    }
    /** Where words can go in the app in front in this window. null if unknown. For the voice input of the host alone. */
    internal fun fields(handle: Int): List<com.headswap.desk.voice.ScreenField>? {
        val lease = active(Process.myUid(), handle)
        if (lease.packageName == null) return null
        requireOpen(lease)
        // Not among the calls that touches wait for: an app can take seconds to describe its page.
        return com.headswap.desk.voice.ScreenField.decode(lease.parent.remote.childFields(lease.token))
    }
    /** The keyboard in this window. null if unknown. For the voice input of the host alone. */
    internal fun keyboard(handle: Int): com.headswap.desk.voice.CarKeyboard? {
        val lease = active(Process.myUid(), handle)
        if (lease.packageName == null) return null
        requireOpen(lease)
        return com.headswap.desk.voice.CarKeyboard.decode(lease.parent.remote.childKeyboard(lease.token))
    }
    /** One of the [com.headswap.desk.dex.ChildEditKeys]. True when the app has dealt with it. Waits for it, so never on the main thread. */
    internal fun edit(handle: Int, key: Int): Boolean {
        val lease = active(Process.myUid(), handle)
        requireOpen(lease)
        return lease.parent.remote.injectChildEdit(lease.token, key)
    }
    private fun requireOpen(lease: Lease) = synchronized(lock) {
        check(parent === lease.parent && leases[lease.handle] === lease && lease.closing == null &&
            lease.token.isBinderAlive) { "Embedded window already closed" }
    }
    /** Ends the app in front in this window. Its package, or null if nothing was closed. */
    fun closeApp(uid: Int, handle: Int): String? {
        val lease = active(uid, handle)
        return activeCall(lease) { it.closeChildApp(lease.token) }
    }
    fun release(uid: Int, handle: Int) {
        val lease = synchronized(lock) { leases[handle] } ?: return // Already stopped with ACK.
        if (lease.uid != uid) throw SecurityException("Embedded window belongs to someone else")
        close(lease)
    }
    /** Also acknowledges a partially created producer whose original create() reply was lost. */
    fun releaseOwnSurface(uid: Int, token: IBinder) {
        val lease = synchronized(lock) { leases.values.firstOrNull { it.uid == uid && it.token == token } } ?: return
        close(lease)
    }

    private fun close(lease: Lease) {
        var leader = false
        val done = synchronized(lock) {
            if (leases[lease.handle] !== lease) { unlink(lease); return }
            lease.closing ?: CompletableFuture<Unit>().also { lease.closing = it; leader = true }
        }
        if (!leader) { done.get(30, TimeUnit.SECONDS); return }
        try {
            if (lease.parent.remote.asBinder().isBinderAlive) {
                val stop: (IDexUserService) -> Unit = { remote ->
                    if (synchronized(lock) { leases[lease.handle] === lease }) remote.closeChildDisplay(lease.token)
                }
                try {
                    try { call(lease.parent, stop) }
                    catch (_: RejectedExecutionException) { stop(lease.parent.remote) }
                } catch (error: Exception) { if (lease.parent.nativeLifetime.isBinderAlive) throw error }
            } else {
                check(!lease.parent.nativeLifetime.isBinderAlive) {
                    "The native provider hasn't confirmed the window was closed"
                }
            }
            synchronized(lock) { if (leases[lease.handle] === lease) leases.remove(lease.handle) }
            unlink(lease)
            done.complete(Unit)
        } catch (error: Throwable) {
            synchronized(lock) { if (lease.closing === done) lease.closing = null }
            done.completeExceptionally(error)
            throw error
        }
    }

    private fun <T> activeCall(lease: Lease, action: (IDexUserService) -> T): T = call(lease.parent) { remote ->
        requireOpen(lease)
        action(remote)
    }
    private fun unlink(lease: Lease) {
        if (lease.linked) {
            runCatching { lease.token.unlinkToDeath(lease.death, 0) }
            lease.linked = false
        }
    }

    /** Child app starts cannot overlap parent input RPCs and trip its shorter input timeout. */
    private fun <T> call(parent: Parent, action: (IDexUserService) -> T): T {
        val result = parent.calls.submit<T> { action(parent.remote) }
        try { return result.get(30, TimeUnit.SECONDS) }
        catch (error: ExecutionException) { throw error.cause ?: error }
        // Do not cancel a running Binder call: its producer must still acknowledge Surface release.
    }
}
