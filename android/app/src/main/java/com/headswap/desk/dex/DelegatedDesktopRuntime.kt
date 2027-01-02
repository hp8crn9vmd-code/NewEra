package com.headswap.desk.dex

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Build
import android.os.IBinder
import android.view.InputEvent
import android.view.KeyEvent
import android.view.Surface

/** Real app Context only: no shell attribution, app_process workarounds, commands or UiAutomation IPC. */
internal class DelegatedDesktopRuntime(private val context: Context, private val inputGateway: IDelegatedInputGateway) : DesktopRuntimeAccess {
    private val displays = checkNotNull(context.getSystemService(DisplayManager::class.java))
    private val independentLock = DelegatedDesktopAccess.canKeepDisplayUnlocked(context)
    // TestApi input access is process-local. Only the instrumented main process may
    // set display/actionButton; this ordinary helper owns and releases the producers.
    private val inputLeases = HashMap<Int, IBinder>() // Worker only, just like the display leases.

    override fun createDisplay(surface: Surface, width: Int, height: Int, density: Int, mode: Int,
        producerLifetime: IBinder, sessionToken: IBinder): OwnedDesktopDisplay {
        DelegatedDesktopPolicy.requireMode(mode)
        val name = "HeadSwap ${DesktopModePolicy.label(mode)}"
        val flags = DesktopModePolicy.displayFlags(mode, Build.VERSION.SDK_INT, independentLock)
        if (DesktopDisplayBackendPolicy.requiresVdm(Build.VERSION.SDK_INT, mode)) {
            val family = VdmDisplayFamily(context, inputGateway.openVdmSession(producerLifetime, sessionToken))
            return family.create(name, surface, width, height, density, flags, parent = true)
        }
        return LocalDesktopDisplay(create(name, surface, width, height, density, DesktopModePolicy.displayFlags(mode, Build.VERSION.SDK_INT, true)), producerLifetime)
    }

    override fun createChildDisplay(parent: OwnedDesktopDisplay, name: String, surface: Surface,
        width: Int, height: Int, density: Int): OwnedDesktopDisplay {
        val flags = EmbeddedDisplayPolicy.displayFlags(Build.VERSION.SDK_INT, independentLock)
        return parent.family?.create(name, surface, width, height, density, flags, parent = false)
            ?: LocalDesktopDisplay(create(name, surface, width, height, density, EmbeddedDisplayPolicy.displayFlags(Build.VERSION.SDK_INT, true)), parent.nativeLifetime)
    }

    // Permission-gated flags are intentionally absent from the SDK IntDef. Independence is always asked for: Android's
    // own answer counts, not what a look at the permission says beforehand. A vendor refusing
    // lock isolation must still permit normal projection with the previously supported flags.
    @SuppressLint("WrongConstant")
    private fun create(name: String, surface: Surface, width: Int, height: Int, density: Int, flags: Int): VirtualDisplay {
        var refused: SecurityException? = null
        for (attempt in DesktopModePolicy.isolationAttempts(flags)) {
            try {
                return checkNotNull(displays.createVirtualDisplay(name, width, height, density, surface, attempt)) { "Android rejected the trusted virtual display" }
            } catch (denied: SecurityException) {
                refused = denied
                com.headswap.desk.AppLog.i("DESKTOP LOCK: display flags 0x${attempt.toString(16)} refused by Android", false)
            }
        }
        throw checkNotNull(refused)
    }

    override fun inject(event: InputEvent, id: Int, actionButton: Int) {
        check(id > 0) { "Input to the main display is not allowed" }
        inputGateway.injectInput(id, checkNotNull(inputLeases[id]) { "Input display already closed" }, event, actionButton)
    }

    override fun injectAndWait(key: KeyEvent, id: Int): Boolean =
        inputGateway.injectKeyAndWait(id, checkNotNull(inputLeases[id]) { "Input display already closed" }, key)

    override fun registerParentDisplay(id: Int, token: IBinder, width: Int, height: Int) {
        check(id > 0 && !inputLeases.containsKey(id)) { "Invalid own input display" }
        // Remember before IPC: if registration succeeded but its reply was lost, cleanup
        // must still revoke this exact token before releasing the producer.
        inputLeases[id] = token
        inputGateway.registerParent(id, token, width, height)
    }

    override fun registerChildDisplay(parentId: Int, id: Int, token: IBinder, width: Int, height: Int, fullscreen: Boolean) {
        EmbeddedDisplayPolicy.requireChildId(id, parentId)
        check(inputLeases.containsKey(parentId) && !inputLeases.containsKey(id)) { "Parent input display already closed" }
        inputLeases[id] = token
        if (fullscreen) inputGateway.registerFullscreenChild(parentId, id, token, width, height)
        else inputGateway.registerChild(parentId, id, token, width, height)
    }

    override fun resizeRegisteredDisplay(id: Int, token: IBinder, width: Int, height: Int) {
        check(inputLeases[id] == token) { "Input display already closed" }
        inputGateway.resizeDisplay(id, token, width, height)
    }

    override fun unregisterDisplay(id: Int, token: IBinder) {
        if (inputLeases[id] != token) return
        inputLeases.remove(id)
        inputGateway.unregisterDisplay(id, token)
    }

    override fun launchDesktop(mode: Int, id: Int) {
        val component = DelegatedDesktopPolicy.desktopComponent(mode, id, context.packageName)
        launch(id, ComponentName(component.packageName, component.className), component.ownActivity, requireLauncher = false)
    }

    override fun launchChild(parentId: Int, id: Int, packageName: String, className: String, desktopPane: Boolean) {
        // Reuse explicit component validation without executing the resulting shell arguments.
        EmbeddedDisplayPolicy.launchCommand(id, parentId, context.applicationInfo.uid / 100000, packageName, className)
        val fullClassName = if (className.startsWith('.')) packageName + className else className
        launch(id, ComponentName(packageName, fullClassName), ownActivity = false, requireLauncher = true, desktopPane = desktopPane)
    }

    private fun launch(id: Int, component: ComponentName, ownActivity: Boolean, requireLauncher: Boolean, desktopPane: Boolean = false) {
        require(id > 0) { "Launching on the main display is not allowed" }
        val pm = context.packageManager
        val info = pm.getActivityInfo(component, 0)
        check(info.canBeStarted() || (info.applicationInfo.enabled && ownActivity &&
            info.applicationInfo.uid == context.applicationInfo.uid && component.packageName == context.packageName)) {
            "The desktop app is disabled or doesn't allow external launch"
        }
        if (requireLauncher) {
            val candidates = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(component.packageName), 0)
            check(candidates.any { it.activityInfo?.let { candidate ->
                candidate.packageName == component.packageName && candidate.name == component.className &&
                    candidate.canBeStarted()
            } == true }) { "The widget only accepts an available app from the launcher list" }
        }
        // Android Desktop resumes the app's task like a launcher (including its current page).
        val taskFlags = if (desktopPane) Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            else Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        val intent = Intent(Intent.ACTION_MAIN).setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or taskFlags)
        if (requireLauncher || component.packageName == DesktopModePolicy.DRIVEDECK_PACKAGE) {
            intent.addCategory(Intent.CATEGORY_LAUNCHER)
        }
        check(context.getSystemService(ActivityManager::class.java).isActivityStartAllowedOnDisplay(context, id, intent)) {
            "Android didn't allow launching the app on its own display"
        }
        context.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle())
    }

    override fun setPhonePanelOff(parentId: Int, off: Boolean) {
        check(parentId > 0) { "Unknown own desktop" }
        inputGateway.setPhonePanelOff(parentId, checkNotNull(inputLeases[parentId]) { "Desktop already closed" }, off)
    }

    override fun childTaskState(id: Int, packageName: String) = childTaskQuery(id, packageName)()
    override fun childImeVisibilityQuery(id: Int): () -> Boolean? {
        val token = inputLeases[id] ?: return { null }
        return { when (inputGateway.childImeVisibility(id, token)) { 1 -> true; 0 -> false; else -> null } }
    }
    override fun childClose(id: Int): () -> String? {
        check(id > 0) { "Closing an app on the main display is not allowed" }
        val token = inputLeases[id] ?: return { null }
        return { inputGateway.closeChildApp(id, token) }
    }
    override fun childFrontQuery(id: Int): () -> Array<String>? {
        check(id > 0) { "Checking the main display is not allowed" }
        val token = inputLeases[id] ?: return { null }
        return { inputGateway.childFront(id, token) }
    }
    override fun childFieldsQuery(id: Int): () -> IntArray? {
        check(id > 0) { "Reading the main display is not allowed" }
        val token = inputLeases[id] ?: return { null }
        return { inputGateway.childFields(id, token) }
    }
    override fun childKeyboardQuery(id: Int): () -> IntArray? {
        check(id > 0) { "Checking the main display is not allowed" }
        val token = inputLeases[id] ?: return { null }
        return { inputGateway.childKeyboard(id, token) }
    }
    override fun childTaskQuery(id: Int, packageName: String): () -> Int {
        check(id > 0) { "Checking the main display is not allowed" }
        val token = inputLeases[id] ?: return { -1 }
        return { inputGateway.childTaskState(id, token, packageName) }
    }
}
