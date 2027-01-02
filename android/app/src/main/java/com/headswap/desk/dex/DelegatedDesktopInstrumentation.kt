package com.headswap.desk.dex

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.app.UiAutomation
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.AtomicFile
import android.util.Log
import androidx.annotation.Keep
import com.headswap.desk.AppLog
import com.headswap.desk.cluster.CarLifeForegroundGuidance
import com.headswap.desk.reserve.DriveReserve
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * How often the running activation says that it lives. The one who started it lets go and then waits for a sign that is
 * younger: with a sign only every 5 seconds each activation would take up to 5 seconds longer for nothing.
 */
internal object ActivationHeartbeatPolicy {
    const val STEADY_MS = 5_000L
    const val TURNS_A_MINUTE = (60_000L / STEADY_MS).toInt()
    private const val BEGINNING_MS = 15_000L
    fun everyMs(sinceReady: Long): Long = if (sinceReady < BEGINNING_MS) 500L else STEADY_MS
}

/** PC-started, main-process lifetime for a narrowly scoped, temporary UID delegation. */
@Keep
class DelegatedDesktopInstrumentation : Instrumentation() {
    companion object {
        /** Last live route check, shared with the main screen without blocking UI on a helper call. */
        @Volatile internal var keyboardRoutingReady = false
            private set
        /** Private process-local lease identity, never a persisted grant or a public status field. */
        @Volatile internal var activationIdentity: String? = null
            private set
        /** Only while an activation is ready. Android keeps one set of permissions, so whoever changes it takes turns. */
        private var grants: Grants? = null

        /**
         * Runs [work] with [more] than the activation holds, and gives it back at once. For what is needed for a moment
         * only. Without a running activation [work] sees the permissions that the process has. Several may borrow at once:
         * nobody waits for another, and each keeps what it needs until it is done.
         */
        internal fun <T> lending(more: List<String>, work: () -> T): T {
            val now = synchronized(this) { grants?.also { loans += more; try { it.adopt() } catch (e: Throwable) { loans.removeIf { one -> one === more }; throw e } } }
                ?: return work()
            try { return work() }
            finally { synchronized(this) {
                val at = loans.indexOfFirst { it === more }
                if (at >= 0) loans.removeAt(at)
                // After the end of the activation nothing may take the permissions again.
                if (grants === now) now.adopt()
            } }
        }
        private val loans = ArrayList<List<String>>()
        private fun Grants.adopt() = automation.adoptShellPermissionIdentity(*(always + loans.flatten()).distinct().toTypedArray())
        @Synchronized internal fun grants(now: Grants?) { grants = now; loans.clear() }
        /** Whether [lending] gives more than the process has. */
        internal val lends: Boolean @Synchronized get() = grants != null
    }
    internal class Grants(val automation: UiAutomation, val always: List<String>)

    private var requestAudio = false
    private var requestScreen = false
    private var requestHudApi = false
    private var activationToken: String? = null
    /** NewEra was running and goes on, so the end of the activation is not the end of its process either. */
    private var stays = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        requestAudio = DesktopAudioPolicy.requestFromArgument(arguments?.getString(DesktopAudioPolicy.ACTIVATION_ARGUMENT))
        requestScreen = DelegatedPanelAccess.requestFromArgument(arguments?.getString(DelegatedPanelAccess.ACTIVATION_ARGUMENT))
        activationToken = arguments?.getString("headswap_activation_token")
        stays = arguments?.getString(ManualAccessPolicy.STAY_ARGUMENT) == "true"
        // Base-only manual activation verifies the saved HUD preference and listener access
        // in the launcher. Full activation and direct instrumentation check them here as before.
        requestHudApi = arguments?.getString(ManualAccessPolicy.HUD_ARGUMENT) != "false"
        start()
    }

    /**
     * [finish] first asks the shell that started the activation, and that one is gone by then: the answer is an error, and
     * only the end of the whole process would take the permissions back. Android's own end of an activation does it alone.
     */
    @SuppressLint("SoonBlockedPrivateApi") // The activation is started with access to it, and the caller falls back to [finish].
    private fun finishAlone(code: Int, result: Bundle) {
        val type = Class.forName("android.app.ActivityThread")
        type.getDeclaredMethod("finishInstrumentation", Int::class.javaPrimitiveType, Bundle::class.java).apply { isAccessible = true }
            .invoke(type.getMethod("currentActivityThread").invoke(null), code, result)
    }

    // The SDK IntDef omits FLAG_DONT_USE_ACCESSIBILITY; this public flag was verified
    // on the target phone and prevents engaging/suppressing accessibility services.
    @SuppressLint("WrongConstant")
    override fun onStart() {
        val context = targetContext
        val stop = CountDownLatch(1)
        var lease: DelegatedBootstrapState.Lease? = null
        var automation: UiAutomation? = null
        var adoptedHere = false
        var ready = false
        var panelReady = false
        var failureReason: String? = null
        val heartbeat = AtomicFile(File(context.filesDir, "computer-access-status.json"))
        val recoveryFile = AtomicFile(File(context.noBackupFilesDir, DisplayHelperRendezvous.FILE_NAME))
        var recovery: DisplayHelperRendezvous? = null
        fun writeHeartbeat(active: Boolean) {
            val permissions = DelegatedDesktopAccess.hasPermissions(context)
            keyboardRoutingReady = active && permissions && DelegatedInputGateway.imeRoutesReady() &&
                (ShellPanelClient.isConnected || ShellDisplayIme.availableInActivation(context))
            val bytes = JSONObject().put("protocol", DelegatedDesktopAccess.PROTOCOL)
                .put("ready", active && permissions).put("pid", Process.myPid())
                .put("elapsedRealtimeMs", SystemClock.elapsedRealtime())
                .put("permissionsChecked", permissions)
                .put("helperSession", if (active) recovery?.fingerprint() else null)
                .put("keyboardRouting", keyboardRoutingReady)
                .put("displayHelper", active && ShellPanelClient.isConnected)
                .put("panelNeedsHelper", active && panelReady && DelegatedPanelAccess.usesShellBackend())
                .put("mediaControl", active && context.checkSelfPermission(DelegatedDesktopAccess.MEDIA_CONTENT_CONTROL) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                .put("playbackAudio", active && requestAudio && DesktopAudioAccess.hasPermission(context))
                .put("panelControl", active && panelReady && DelegatedPanelAccess.hasPermission(context))
                .put("panelUnsupported", active && DelegatedPanelAccess.unsupportedThisActivation)
                .put("independentDisplayPermission", active && DelegatedDesktopAccess.canKeepDisplayUnlocked(context))
                .toString().toByteArray(Charsets.UTF_8)
            runCatching {
                val output = heartbeat.startWrite()
                try { output.write(bytes); heartbeat.finishWrite(output) }
                catch (error: Throwable) { heartbeat.failWrite(output); throw error }
            }.onFailure { Log.w(DelegatedDesktopAccess.LOG_TAG, "Heartbeat write failed", it) }
        }
        try {
            check(Application.getProcessName() == context.packageName) { "Activation requires the main app process" }
            activationIdentity = activationToken ?: DisplayHelperRendezvous.newToken()
            AppLog.init(context)
            check(DexPrefs(context).desktopMode != DesktopModePolicy.SAMSUNG_DEX) {
                "To grant NewEra access, choose the Android Desktop or DriveDeck profile"
            }
            check(!stays || HiddenAccess.open) { "Android holds back what the car screen needs" }
            AppLog.i("ACTIVATION start: audio=$requestAudio screen=$requestScreen stays=$stays", false)
            automation = checkNotNull(getUiAutomation(UiAutomation.FLAG_DONT_USE_ACCESSIBILITY or
                UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES))
            check(!requestAudio || DexPrefs(context).usbPlaybackAudio) {
                "First turn on “USB audio” in NewEra; permission not added"
            }
            check(!requestScreen || DexPrefs(context).desktopPanelControl) {
                "First turn on panel control in NewEra; permission not added"
            }
            val permissions = mutableListOf(DelegatedDesktopAccess.ADD_TRUSTED_DISPLAY,
                DelegatedDesktopAccess.INJECT_EVENTS, DelegatedDesktopAccess.REAL_GET_TASKS,
                DelegatedDesktopAccess.MEDIA_CONTENT_CONTROL, ShellDisplayIme.PERMISSION,
                DelegatedDesktopAccess.ADD_ALWAYS_UNLOCKED_DISPLAY, DelegatedDesktopAccess.REMOVE_TASKS)
            if (requestHudApi && CarLifeForegroundGuidance.requestedForActivation(context)) {
                permissions.add(CarLifeForegroundGuidance.TASK_ASSIST_PERMISSION)
            }
            if (requestAudio) {
                permissions.add(DesktopAudioPolicy.PERMISSION)
                permissions.add(DesktopAudioPolicy.ROUTING_PERMISSION)
            }
            if (requestScreen) {
                DelegatedPanelAccess.permission()?.let(permissions::add)
                permissions.add(PhonePowerActivity.PERMISSION)
            }
            automation.adoptShellPermissionIdentity(*permissions.toTypedArray())
            adoptedHere = true
            check(DelegatedDesktopAccess.hasPermissions(context)) { "Android did not grant all desktop and music control permissions. Repeat explicit NewEra activation." }
            check(!requestAudio || DesktopAudioAccess.hasPermission(context)) { "Android did not allow capturing app audio" }
            // Some ROMs retire the helper together with the ADB process group on USB handoff.
            // The gateway can still set LOCAL using the live activation and its own display leases.
            activationToken?.let { token ->
                try { ShellPanelClient.connect(token) }
                catch (error: Exception) { AppLog.e("DESKTOP IME: the keyboard service is unavailable", error) }
            }
            if (requestScreen) {
                try {
                    // A previous build may have died with an active DMS override. Reset only
                    // that matched internal panel. The normal capture/gesture path has no such grant.
                    val interrupted = AndroidPanelPower.pending(context)
                    if (interrupted != null) {
                        try {
                            automation.adoptShellPermissionIdentity(*(permissions + AndroidPanelPower.PERMISSION).toTypedArray())
                            AndroidPanelPower.recover(context, interrupted)
                        } finally {
                            automation.adoptShellPermissionIdentity(*permissions.toTypedArray())
                        }
                    }
                    check(context.checkSelfPermission(PhonePowerActivity.PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        "No permission to read the screen timeout"
                    }
                    DelegatedPanelAccess.preflight(context)
                    panelReady = true
                } catch (error: Exception) {
                    AppLog.e("DESKTOP PANEL: preflight failed", error.cause ?: error)
                } catch (error: LinkageError) {
                    AppLog.e("DESKTOP PANEL: backend unavailable", error)
                }
                if (!panelReady) {
                    // Keep only the confirmed desktop/audio capabilities; no screen or timer grants.
                    DelegatedPanelAccess.permission()?.let(permissions::remove)
                    permissions.remove(PhonePowerActivity.PERMISSION)
                    automation.adoptShellPermissionIdentity(*permissions.toTypedArray())
                    check(DelegatedDesktopAccess.hasPermissions(context) &&
                        (!requestAudio || DesktopAudioAccess.hasPermission(context))) { "Couldn't save NewEra's main access" }
                    DelegatedPanelAccess.unsupportedThisActivation = true
                }
            }
            lease = DelegatedDesktopAccess.begin { stop.countDown() }
            DexPrefs(context).useDelegated = true
            val token = activationToken ?: DisplayHelperRendezvous.newToken().also { activationToken = it }
            if (android.os.Build.VERSION.SDK_INT >= 37) VdmHostLink.beginActivation(token)
            // Direct instrumentation entry can issue a token for a later authorized repair, but cannot spawn a shell itself.
            try {
                val ticks = File("/proc/self/stat").readText().substringAfterLast(')').trim().split(Regex("\\s+"))[19].toLong()
                val bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
                val record = DisplayHelperRendezvous(Process.myUid(), Process.myPid(), ticks, bootCount, SystemClock.elapsedRealtime(),
                    panelReady && requestScreen && DelegatedPanelAccess.usesShellBackend(), token)
                val output = recoveryFile.startWrite()
                try {
                    android.system.Os.fchmod(output.fd, 0x180) // 0600, readable by the shell only through ShellBridgeProvider.
                    output.write(record.encode().toByteArray(Charsets.US_ASCII))
                    recoveryFile.finishWrite(output)
                    recovery = record
                } catch (error: Throwable) { recoveryFile.failWrite(output); throw error }
            } catch (_: Exception) { AppLog.i("ACTIVATION: could not save the keyboard recovery data", false) }
            grants(Grants(checkNotNull(automation), permissions.toList()))
            ready = true
            writeHeartbeat(true)
            PhoneActivationStatus.clearPriorFailure(context)
            AppLog.i("ACTIVATION ready: audio=$requestAudio panel=$panelReady", false)
            if (!DexState.running) AppFill.tidy(context)
            Log.i(DelegatedDesktopAccess.LOG_TAG, "READY protocol=1 uid=${Process.myUid()} pid=${Process.myPid()} permissions=${permissions.joinToString(",")} playbackAudio=$requestAudio panelControl=$panelReady")
            runCatching { sendStatus(0, Bundle().apply { putString("headswap_access", "ready") }) }
            var unattended = PhoneActivationStatus.quiet(context, activationToken)
            var turn = 0
            val began = SystemClock.elapsedRealtime()
            // USB detach and producer/service shutdown must never count this latch down.
            var pause = ActivationHeartbeatPolicy.everyMs(0)
            while (!stop.await(pause, TimeUnit.MILLISECONDS)) {
                pause = ActivationHeartbeatPolicy.everyMs(SystemClock.elapsedRealtime() - began)
                check(DelegatedDesktopAccess.hasPermissions(context)) { "Desktop permissions were revoked" }
                activationToken?.let(ShellPanelClient::reconnect)
                runCatching {
                    if (pause == ActivationHeartbeatPolicy.STEADY_MS && turn++ % ActivationHeartbeatPolicy.TURNS_A_MINUTE == 0 && DriveReserve.recordDue(context)) // Once a minute.
                        lending(listOf(WirelessDebugging.PERMISSION)) { DriveReserve.writeRecord(context) }
                }.onFailure { AppLog.i("drive time: the activation could not keep it, ${it.javaClass.simpleName}", false) }
                DelegatedInputGateway.refreshImeRoutes()
                writeHeartbeat(true)
                // A page would continue the activation when it opens. After a restart there is none.
                if (unattended && PhonePairingService.resumeCommittedActivation(context)) unattended = false
            }
        } catch (error: Throwable) {
            if (error is InterruptedException) Thread.currentThread().interrupt()
            failureReason = ManualAccessPolicy.conciseFailure(error)
            AppLog.i("ACTIVATION failed: ${PhoneActivationPolicy.logMessage(failureReason)}", false)
            Log.e(DelegatedDesktopAccess.LOG_TAG, "FAILED protocol=1 ${error.javaClass.simpleName}", error)
        } finally {
            AppFill.tidy(context)
            grants(null) // Nothing may take the permissions again after they are dropped below.
            VdmHostLink.endActivation()
            lease?.let(DelegatedDesktopAccess::end) // reject new panel leases before cleanup snapshot
            activationIdentity = null
            DesktopMusicPlayback.cancel("activation ended")
            DelegatedPanelAccess.restoreAll()
            ShellPanelClient.close()
            if (lease?.stopping == true || failureReason != null) IndependentRecoveryAccess.restoreOwnedAfterActivation(context)
            writeHeartbeat(false)
            recovery?.let { record ->
                runCatching {
                    if (recoveryFile.readFully().toString(Charsets.US_ASCII) == record.encode()) recoveryFile.delete()
                }
            }
            DelegatedPanelAccess.unsupportedThisActivation = false
            // A failed adoption must not drop another package's active delegation.
            if (adoptedHere) runCatching { automation?.dropShellPermissionIdentity() }
            Log.i(DelegatedDesktopAccess.LOG_TAG, "STOPPED protocol=1")
            // Report failure only after cleanup: the CLI may retire its launcher once it reads this result.
            val result = Bundle().apply {
                failureReason?.let { putString("headswap_access", "failed"); putString("headswap_access_error", it) }
            }
            val code = if (ready && failureReason == null) Activity.RESULT_OK else Activity.RESULT_CANCELED
            if (stays && runCatching { finishAlone(code, result) }
                    .onFailure { Log.w(DelegatedDesktopAccess.LOG_TAG, "Android did not take the end of the activation", it) }.isSuccess) return
            try { finish(code, result) }
            catch (error: Throwable) {
                // UiAutomation's original shell binder may be gone. Target death then
                // makes ActivityManager finish instrumentation and remove its delegate.
                Log.w(DelegatedDesktopAccess.LOG_TAG, "Launcher unavailable; ending only the instrumentation process", error)
                Process.killProcess(Process.myPid())
            }
        }
    }
}
