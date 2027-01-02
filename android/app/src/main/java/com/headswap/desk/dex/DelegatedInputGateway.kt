package com.headswap.desk.dex

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Binder
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import com.headswap.desk.AppLog
import com.headswap.desk.voice.ShellFields
import com.headswap.desk.voice.ShellKeyboard

/** TestApi calls stay in the already instrumented main process, not in ordinary helper ART. */
internal class DelegatedInputGateway(context: Context,
    private val onNativeProducer: (IBinder) -> Unit = {}) : IDelegatedInputGateway.Stub() {
    private val context = context.applicationContext
    private val registry = DelegatedInputRegistry()
    private val imeRoutes = DelegatedImeRoutes()
    private val displayWakeLocks = DesktopDisplayWakeLocks(this.context)
    @Volatile private var liveDisplayIds: Set<Int> = emptySet()
    @Volatile private var panelParent: DelegatedInputRegistry.Entry? = null
    private val phonePanel = DelegatedPanelController(this.context)
    private val displays = checkNotNull(context.getSystemService(DisplayManager::class.java))
    private val inputManager = checkNotNull(context.getSystemService(InputManager::class.java))
    private val inject by lazy { InputManager::class.java.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType) }
    private val displayEvents = DisplayEventAccess()
    // The Samsung firmware groups CarLife and the internal display together. Tag only
    // the events this gateway has validated and will inject into the active USB desktop.
    private val huActivity = if (android.os.Build.MANUFACTURER.equals("samsung", true) &&
        DexPrefs(this.context).desktopPanelControl &&
        this.context.checkSelfPermission(PhonePowerActivity.PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        SamsungHuActivity(MotionEvent::class.java, KeyEvent::class.java) else null
    private var reportedActivityMarker = false
    @Volatile private var vdmSession: IVdmDesktopSession? = null
    @Volatile var nativeProducerLifetime: IBinder? = null
        private set
    private val setActionButton by lazy { MotionEvent::class.java.getMethod("setActionButton", Int::class.javaPrimitiveType) }

    fun preflight() {
        try { inject; displayEvents.preflight(); setActionButton }
        catch (error: ReflectiveOperationException) {
            throw IllegalStateException("Android did not allow control of a separate display during activation: ${error.message}", error)
        }
    }

    @Synchronized fun beginGeneration(generation: Long, token: IBinder, allowFullscreen: Boolean) {
        displayWakeLocks.close()
        registry.begin(generation, token, allowFullscreen)
        vdmSession = null
        nativeProducerLifetime = null
        imeRoutes.clear()
        panelParent = null
        DexState.independentPhoneLock = null
        liveDisplayIds = emptySet()
        activeGateway.set(this)
    }
    @Synchronized fun deactivate() {
        displayWakeLocks.close()
        imeRoutes.clear()
        panelParent = null
        DexState.independentPhoneLock = null
        liveDisplayIds = emptySet()
        activeGateway.compareAndSet(this, null)
        phonePanel.restoreBestEffort()
        registry.deactivate()
    }

    @Synchronized override fun openVdmSession(producerLifetime: IBinder, parentToken: IBinder): IVdmDesktopSession {
        requireActive()
        registry.requirePendingParent(parentToken)
        check(vdmSession == null && producerLifetime.isBinderAlive) { "Display family already open" }
        val opened = VdmHostLink.openSession(producerLifetime, Binder.getCallingPid())
        vdmSession = opened
        val lifetime = checkNotNull(opened.lifetime)
        nativeProducerLifetime = lifetime
        // Observed before the producer can submit its first Surface/create transaction.
        onNativeProducer(lifetime)
        return opened
    }

    @Synchronized override fun registerParent(displayId: Int, token: IBinder, width: Int, height: Int) {
        requireActive(); requireTrustedDisplay(displayId)
        registry.registerParent(displayId, token, width, height)
        val entry = registry.requireDisplay(displayId, token)
        panelParent = entry
        DexState.independentPhoneLock = displays.getDisplay(displayId)?.let(DesktopDisplayIsolation::confirmedIndependence)
        registerIme(entry)
        displayWakeLocks.hold(displayId)
        liveDisplayIds = registry.registeredDisplayIds()
    }

    override fun registerChild(parentId: Int, displayId: Int, token: IBinder, width: Int, height: Int) {
        registerChild(parentId, displayId, token, width, height, fullscreen = false)
        keepShape(displayId)
    }

    override fun registerFullscreenChild(parentId: Int, displayId: Int, token: IBinder, width: Int, height: Int) {
        registerChild(parentId, displayId, token, width, height, fullscreen = true)
        keepShape(displayId)
    }

    /** Never with the lock of the gateway: whoever borrows a permission may be waiting for it. */
    private fun keepShape(displayId: Int) {
        runCatching { DelegatedDesktopInstrumentation.lending(listOf(AppFill.SHAPE_PERMISSION)) { AppFill.keepShape(displayId, displayOwnerUid(displayId)) } }
            .onFailure { AppLog.i("APP SHAPES: display $displayId may turn with an app: ${(it.cause ?: it).javaClass.simpleName}", false) }
    }

    @Synchronized private fun registerChild(parentId: Int, displayId: Int, token: IBinder, width: Int, height: Int, fullscreen: Boolean) {
        requireActive(); requireTrustedDisplay(parentId); requireTrustedDisplay(displayId)
        registry.registerChild(parentId, displayId, token, width, height, fullscreen)
        registerIme(registry.requireDisplay(displayId, token))
        displayWakeLocks.hold(displayId)
        liveDisplayIds = registry.registeredDisplayIds()
    }

    private fun registerIme(entry: DelegatedInputRegistry.Entry) {
        imeRoutes.register(entry)
        if (imeBackend() == null) {
            AppLog.i("DESKTOP IME: display ${entry.id} is waiting for the keyboard service", false)
        } else refreshIme(entry)
    }

    // USB handoff can retire the whole ADB process group. The active app still has its
    // desktop lease and can set LOCAL itself before the first app is launched on a new display.
    private fun imeBackend(): Any? =
        ShellPanelClient.imeConnection ?: ShellDisplayIme.takeIf { it.availableInActivation(context) }

    private fun refreshIme(only: DelegatedInputRegistry.Entry? = null) {
        if (activeGateway.get() !== this) return
        val backend = imeBackend()
        imeRoutes.refresh(backend, SystemClock.elapsedRealtime(), only) { entry ->
            val parent = panelParent ?: return@refresh false
            val token = entry.token as IBinder
            if (activeGateway.get() !== this || imeBackend() !== backend ||
                !(parent.token as IBinder).isBinderAlive || !token.isBinderAlive ||
                !DelegatedDesktopAccess.isReady(context)) return@refresh false
            val source = try {
                requireTrustedDisplay(entry.id)
                val ownerUid = displayOwnerUid(entry.id)
                val fromHelper = ownerUid == Process.myUid() && backend !== ShellDisplayIme &&
                    ShellPanelClient.enableLocalIme(entry.id) && ShellPanelClient.imeConnection === backend
                when {
                    fromHelper -> "helper"
                    ShellDisplayIme.availableInActivation(context) -> {
                        ShellDisplayIme.enable(entry.id, ownerUid)
                        "activation"
                    }
                    else -> null
                }
            } catch (e: Exception) {
                android.util.Log.w("NewEra", "IME policy unavailable on display ${entry.id}", e)
                null
            } catch (_: LinkageError) { null }
            val state = if (source != null) "LOCAL confirmed ($source)" else "LOCAL unavailable, retry scheduled"
            AppLog.i("DESKTOP IME: display ${entry.id} — $state", false)
            source != null
        }
    }

    override fun childImeVisibility(displayId: Int, token: IBinder): Int {
        val child = synchronized(this) {
            requireActive()
            requireTrustedDisplay(displayId)
            registry.requireDisplay(displayId, token).also { check(it.parent != null) }
        }
        val ownerUid = synchronized(this) { displayOwnerUid(displayId) }
        val visible = (if (ownerUid == Process.myUid()) ShellPanelClient.imeVisible(displayId) else null)
            ?: if (ShellDisplayIme.availableInActivation(context)) {
            try { ShellDisplayIme.isVisible(displayId, ownerUid) }
            catch (_: Exception) { null }
            catch (_: LinkageError) { null }
        } else null
        return synchronized(this) {
            requireActive()
            check(registry.requireDisplay(displayId, token) === child)
            when (visible) { true -> 1; false -> 0; null -> -1 }
        }
    }

    override fun childKeyboard(displayId: Int, token: IBinder): IntArray? {
        val requireOwnership = {
            synchronized(this) {
                requireActive()
                requireTrustedDisplay(displayId)
                check(registry.requireDisplay(displayId, token).parent != null) { "A widget display was expected" }
            }
        }
        requireOwnership()
        val ownerUid = synchronized(this) { displayOwnerUid(displayId) }
        val cover = (if (ownerUid == Process.myUid()) ShellPanelClient.imeCover(displayId) else null)
            ?: if (ShellDisplayIme.availableInActivation(context)) {
            try { ShellDisplayIme.cover(displayId, ownerUid) }
            catch (_: Exception) { null }
            catch (_: LinkageError) { null }
        } else null
        val userId = context.applicationInfo.uid / 100000
        // Only a keyboard that is there is worth borrowing rights for.
        if (cover == null || cover == 0) return ShellKeyboard.read(displayId, userId, cover, requireOwnership)
        return DelegatedDesktopInstrumentation.lending(ShellFields.permissions) { ShellKeyboard.read(displayId, userId, cover, requireOwnership) }
    }

    @Synchronized override fun resizeDisplay(displayId: Int, token: IBinder, width: Int, height: Int) {
        requireActive(); requireTrustedDisplay(displayId)
        registry.resize(displayId, token, width, height)
    }

    @Synchronized override fun unregisterDisplay(displayId: Int, token: IBinder) {
        requireCaller() // Cleanup remains possible after activation has ended.
        val owned = runCatching { registry.requireDisplay(displayId, token) }.getOrNull()
        if (owned != null) imeRoutes.unregister(owned)
        if (owned?.parent == null && owned != null) {
            panelParent = null
            DexState.independentPhoneLock = null
            phonePanel.restoreBestEffort()
        }
        registry.unregister(displayId, token)
        liveDisplayIds = registry.registeredDisplayIds()
        displayWakeLocks.retain(liveDisplayIds)
    }

    @Synchronized override fun injectInput(displayId: Int, token: IBinder, event: InputEvent, actionButton: Int) {
        try {
            requireActive()
            val owned = registry.requireDisplay(displayId, token)
            requireTrustedDisplay(displayId)
            when (event) {
                is MotionEvent -> {
                    require(event.source == InputDevice.SOURCE_MOUSE || event.source == InputDevice.SOURCE_TOUCHSCREEN)
                    require(event.pointerCount in 1..2 &&
                        (event.source != InputDevice.SOURCE_MOUSE || event.pointerCount == 1))
                    require((0 until event.pointerCount).all { i ->
                        event.getX(i).isFinite() && event.getY(i).isFinite() &&
                            event.getX(i) >= 0 && event.getX(i) < owned.width &&
                            event.getY(i) >= 0 && event.getY(i) < owned.height
                    })
                    if (event.source == InputDevice.SOURCE_TOUCHSCREEN) {
                        require(actionButton == 0 && event.buttonState == 0)
                        DesktopTouchState.validate(event.actionMasked, event.actionIndex,
                            IntArray(event.pointerCount) { event.getPointerId(it) },
                            FloatArray(event.pointerCount) { event.getX(it) },
                            FloatArray(event.pointerCount) { event.getY(it) })
                    }
                    require(actionButton == 0 || actionButton == MotionEvent.BUTTON_PRIMARY)
                    if (actionButton != 0) setActionButton.invoke(event, actionButton)
                }
                is KeyEvent -> require(actionButton == 0 && event.keyCode in 0..1000 &&
                    event.action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
                else -> error("Invalid input type")
            }
            displayEvents.setDisplayId(event, displayId)
            if (huActivity != null && DelegatedPanelAccess.outputIsFresh()) {
                val marked = huActivity.mark(event, displayId, usbOutput = true)
                if (!reportedActivityMarker) {
                    reportedActivityMarker = true
                    android.util.Log.i("HeadSwapInput", "Samsung USB user-activity suppression available=$marked")
                }
            }
            check(inject.invoke(inputManager, event, 0) == true) { "Android rejected input to the separate display" }
        } finally { (event as? MotionEvent)?.recycle() }
    }

    /** Without the lock of the gateway: fingers go on while an app takes its time. */
    override fun injectKeyAndWait(displayId: Int, token: IBinder, key: KeyEvent): Boolean {
        synchronized(this) {
            requireActive()
            requireTrustedDisplay(displayId)
            check(registry.requireDisplay(displayId, token).parent != null) { "A widget display was expected" }
        }
        require(key.keyCode in 0..1000 && key.action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
        displayEvents.setDisplayId(key, displayId)
        return inject.invoke(inputManager, key, WAIT_FOR_FINISH) == true
    }

    @Suppress("DEPRECATION")
    override fun childTaskState(displayId: Int, token: IBinder, packageName: String): Int {
        val owned = synchronized(this) {
            requireActive()
            requireTrustedDisplay(displayId)
            registry.requireDisplay(displayId, token).also { check(it.parent != null) { "A widget display was expected" } }
        }
        EmbeddedDisplayPolicy.requirePackage(packageName)
        val tasks = readTasks()
        return synchronized(this) {
            requireActive()
            check(registry.requireDisplay(displayId, token) === owned) { "The widget display has changed" }
            DelegatedDesktopPolicy.taskState(displayId, context.applicationInfo.uid / 100000, packageName,
                DelegatedDesktopAccess.hasPermissions(context), tasks)
        }
    }

    override fun childFront(displayId: Int, token: IBinder): Array<String>? {
        synchronized(this) {
            requireActive()
            requireTrustedDisplay(displayId)
            check(registry.requireDisplay(displayId, token).parent != null) { "A widget display was expected" }
        }
        return DelegatedDesktopPolicy.front(displayId, context.applicationInfo.uid / 100000,
            DelegatedDesktopAccess.hasPermissions(context), readTasks())?.encode()
    }

    override fun childFields(displayId: Int, token: IBinder): IntArray? {
        val requireOwnership = {
            synchronized(this) {
                check(DelegatedDesktopAccess.isReady(context)) { "Access ended" }
                requireTrustedDisplay(displayId)
                check(registry.requireDisplay(displayId, token).parent != null) { "A widget display was expected" }
            }
        }
        requireActive()
        requireOwnership()
        // Asked for only while the driver speaks, and given back right after.
        return DelegatedDesktopInstrumentation.lending(ShellFields.permissions) {
            ShellFields.readDelegated(displayId, context.applicationInfo.uid / 100000, requireOwnership)
        }
    }

    @Suppress("DEPRECATION")
    private fun readTasks(): List<DelegatedDesktopPolicy.Task>? = runCatching {
        FrameworkTasks.identified(context.getSystemService(ActivityManager::class.java).getRunningTasks(100))
    }.getOrNull()

    override fun closeChildApp(displayId: Int, token: IBinder): String? {
        synchronized(this) {
            requireActive()
            requireTrustedDisplay(displayId)
            check(registry.requireDisplay(displayId, token).parent != null) { "A widget display was expected" }
        }
        // Without the right to see all tasks the list would hold only our own.
        if (!DelegatedDesktopAccess.hasPermissions(context)) return null
        return FrameworkTasks.close(AppClosePolicy.tasks(displayId, context.applicationInfo.uid / 100000, context.packageName, readTasks()))
    }

    internal fun setLocalPanelOff(generation: Long, off: Boolean) {
        val parent = synchronized(this) { registry.requireParent(generation) }
        setPhonePanelOff(parent.id, parent.token as IBinder, off)
    }

    override fun setPhonePanelOff(parentId: Int, token: IBinder, off: Boolean) {
        requireCaller()
        if (off) requireActive() // restoring a lease remains possible after grant/liveness loss
        val parent = synchronized(this) {
            registry.requireDisplay(parentId, token).also {
                check(it === panelParent && it.parent == null) { "The panel is only available to the parent desktop" }
                if (off) requireTrustedDisplay(parentId)
            }
        }
        phonePanel.setOff(parentId, token, off) { panelParent === parent }
    }

    private fun requireCaller() {
        check(Binder.getCallingUid() == Process.myUid()) { "The input gateway is only available to NewEra" }
    }
    private fun requireActive() { requireCaller(); check(DelegatedDesktopAccess.isReady(context)) { "Access ended" } }
    private fun requireTrustedDisplay(id: Int) {
        require(id > 0) { "Input to the phone's main screen is not allowed" }
        val display = checkNotNull(displays.getDisplay(id)) { "Display already closed" }
        check(display.isValid && display.flags and 128 != 0) { "A trusted separate display was expected" }
        check(DesktopDisplayIsolation.ownerUid(display) == displayOwnerUid(id)) {
            "The display belongs to another process"
        }
    }

    private fun displayOwnerUid(id: Int): Int {
        val family = vdmSession ?: return Process.myUid()
        check(nativeProducerLifetime?.isBinderAlive == true &&
            VdmHostLink.ownsDisplay(id, family.asBinder()) && family.ownsDisplay(id)) {
            "The display doesn't belong to the current NewEra service"
        }
        val group = family.displayGroup(id)
        check(group > 0 && DesktopDisplayIsolation.groupId(checkNotNull(displays.getDisplay(id))) == group) {
            "The independent display group has changed"
        }
        return 2000 // Accepted only with the authenticated current family, never by UID alone.
    }

    companion object {
        const val EXTRA_BINDER = "headswap_delegated_input_gateway"
        private val activeGateway = java.util.concurrent.atomic.AtomicReference<DelegatedInputGateway?>()
        /** Instrumentation heartbeat, after attempting to reconnect the authenticated helper. */
        fun refreshImeRoutes() { activeGateway.get()?.refreshIme() }
        fun imeRoutesReady(): Boolean = activeGateway.get()?.imeRoutes?.allApplied() != false
        fun ownedDisplayIds(): Set<Int> = activeGateway.get()?.liveDisplayIds.orEmpty()
        fun ownsFocusedDisplay(id: Int): Boolean = id > 0 && activeGateway.get()?.liveDisplayIds?.contains(id) == true
    }
}
