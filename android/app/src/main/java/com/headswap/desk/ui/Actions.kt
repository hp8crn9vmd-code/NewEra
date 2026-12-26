package com.headswap.desk.ui

import android.Manifest
import android.app.PendingIntent
import android.content.ComponentName
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbAccessory
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.headswap.desk.MainActivity
import com.headswap.desk.AppLog
import com.headswap.desk.BridgeService
import com.headswap.desk.CarLifeState
import com.headswap.desk.R
import com.headswap.desk.aa.AaCreds
import com.headswap.desk.aa.AaServerCheck
import com.headswap.desk.aa.ManualServerCheck
import com.headswap.desk.aa.ProbeResult
import com.headswap.desk.aa.TranscodeSelfCheck
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.dex.DesktopAccess
import com.headswap.desk.dex.DexAutoConnectPolicy
import com.headswap.desk.link.car.CarLifeConnectionMode
import com.headswap.desk.link.car.WirelessPrefs
import com.headswap.desk.link.carlink.CarLinkEnd
import com.headswap.desk.link.carlink.CarLinkLauncher
import com.headswap.desk.link.carlink.CarLinkPairing
import com.headswap.desk.link.carlink.CarLinkRetry
import com.headswap.desk.link.carlink.CarLinkState
import com.headswap.desk.reserve.DriveReserve

/**
 * Actions that used to live directly in MainActivity (UI buttons and intent commands):
 * USB scan, bridge service start/stop, HU server start, diagnostics.
 */
object Actions {
    private const val AA_PACKAGE = "com.google.android.projection.gearhead"
    private const val AA_SETTINGS_ACTIVITY = "com.google.android.projection.gearhead.companion.settings.DefaultSettingsActivity"

    enum class UsbScanState { DETACHED, WAITING_FOR_ACCESSORY, PERMISSION_REQUESTED, PIN_REQUIRED, STARTING, ALREADY_RUNNING, FAILED }

    /** [detail] goes to the log; [hint] tells the user what to do when the state alone doesn't. */
    data class UsbScanResult(val state: UsbScanState, val detail: String? = null, val hint: String? = null)
    private const val WAITING = "Phone ready. Waiting for the head unit"
    @Volatile var lastUsbResult = UsbScanResult(UsbScanState.WAITING_FOR_ACCESSORY, WAITING)
        private set
    private val usbGate = UsbScanGate { SystemClock.elapsedRealtime() }
    private val carLinkRetry = CarLinkRetry()
    /** Why the last connection over the cable ended: shown until Connect, a new cable or a new start. */
    private var held: String? = null
    private val autoConnect = DexAutoConnectPolicy()
    private val detachedIdle = UsbDetachedIdle()
    private var observingUsb = false
    private var manualRequest = false
    private var observedAccessory: String? = null

    @Synchronized fun hasManualConnectionRequest() = manualRequest
    @Synchronized fun clearManualConnectionRequest() { manualRequest = false }
    @Synchronized fun mayStart(ctx: Context): Boolean = DriveReserve.allowed(ctx) &&
        (CarLifeState.running || manualRequest || DexPrefs(ctx).autoConnectUsb && !autoConnect.stopped)

    private const val USB_PERMISSION_TOKEN = "headswap.usb.permission.token"

    /** Null when the cable leads to something that is not a head unit NewEra speaks to. */
    fun headUnit(accessory: UsbAccessory): HeadUnitKind? =
        UsbAccessoryPolicy.kind(accessory.manufacturer, accessory.model, accessory.version)
    fun isHeadUnit(accessory: UsbAccessory): Boolean = headUnit(accessory) != null
    fun isCarLife(accessory: UsbAccessory): Boolean = headUnit(accessory) == HeadUnitKind.CARLIFE
    private fun accessoryKey(accessory: UsbAccessory): String = UsbAccessoryPolicy.key(
        accessory.manufacturer, accessory.model, accessory.description, accessory.version, accessory.uri)

    @Synchronized fun isUsbAutoStartStopped(): Boolean = autoConnect.stopped

    @Synchronized fun isManualConnect(): Boolean = autoConnect.manual

    @Synchronized fun isUsbDetachedIdle(): Boolean = detachedIdle.idle

    @Synchronized internal fun connectDecision(explicit: Boolean, serviceAlive: Boolean, sessionReady: Boolean): DexAutoConnectPolicy.Decision {
        if (explicit) { manualRequest = true; detachedIdle.explicitConnect() }
        return autoConnect.decide(explicit, serviceAlive, sessionReady)
    }

    @Synchronized fun resumeUsbAutoStart(explicit: Boolean = true) {
        if (explicit) manualRequest = true
        detachedIdle.explicitConnect(); autoConnect.resume()
    }

    /** Observe only; never launch background work from this receiver. */
    @Synchronized fun observeUsbConnection(ctx: Context) {
        autoConnect.manual = !DexPrefs(ctx).autoConnectUsb
        if (!observingUsb) {
            val app = ctx.applicationContext
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    // Use current system state: a queued old detach must not rearm
                    // a stopped connection that is still physically present.
                    observeUsbConnection(context)
                }
            }, IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_ACCESSORY_ATTACHED)
                addAction(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
            }, Context.RECEIVER_NOT_EXPORTED)
            observingUsb = true
        }
        // A failed query is not evidence that the physical accessory was detached.
        runCatching {
            ctx.getSystemService(UsbManager::class.java).accessoryList.orEmpty()
                .firstOrNull(::isHeadUnit)?.let(::accessoryKey)
        }.onSuccess { key ->
            if (observedAccessory != null && key == null) {
                manualRequest = false
                forgetHold()
                // A question or a refusal belongs to the cable that is gone.
                if (lastUsbResult.state == UsbScanState.PIN_REQUIRED || lastUsbResult.state == UsbScanState.FAILED) {
                    usbGate.reset()
                    publish(UsbScanState.WAITING_FOR_ACCESSORY, WAITING, "head unit removed")
                }
            }
            observedAccessory = key
            val reconnected = detachedIdle.idle && key != null
            autoConnect.observeAccessory(key)
            detachedIdle.observeCompatibleAccessory(key != null)
            if (reconnected) publish(UsbScanState.WAITING_FOR_ACCESSORY,
                "Head unit detected. The connection can be restored", "new accessory after detach")
        }
    }

    private fun forgetHold() { held = null; carLinkRetry.reset() }

    /** The PIN from the head unit's screen. It goes to this one connection in memory and nowhere else. */
    @Synchronized fun connectWithPin(ctx: Context, pin: String): UsbScanResult {
        resumeUsbAutoStart(explicit = true)
        return scan(ctx, "PIN entered", retryPermission = true, pin = pin)
    }

    /**
     * Finds the head unit on the cable and starts it in the way it speaks, CarLife or CarLink.
     * Repeated refresh/attach events reuse a pending request. Explicit Connect may retry a denial.
     */
    @Synchronized fun scan(ctx: Context, reason: String, retryPermission: Boolean = false, pin: String? = null): UsbScanResult {
        try {
            observeUsbConnection(ctx)
            // A running CarLink connection is not this scan's: leave its status alone.
            if (CarLifeState.running && CarLifeState.carLink)
                return publish(UsbScanState.ALREADY_RUNNING, "Head unit connected", reason)
            if (WirelessPrefs(ctx).mode == CarLifeConnectionMode.WIFI) {
                usbGate.reset()
                return publish(UsbScanState.WAITING_FOR_ACCESSORY, "Wi-Fi selected", reason)
            }
            if (!CarLifeState.running) {
                if (!DriveReserve.allowed(ctx)) {
                    val car = ctx.getSystemService(UsbManager::class.java).accessoryList.orEmpty().any(::isHeadUnit)
                    if (car && DexPrefs(ctx).autoConnectUsb && !DriveReserve.showing) DriveReserve.remind(ctx)
                    return publish(UsbScanState.WAITING_FOR_ACCESSORY, DriveReserve.EMPTY, reason)
                }
                if (!mayStart(ctx)) return publish(UsbScanState.WAITING_FOR_ACCESSORY, "Tap Connect to start", reason)
            }
            if (detachedIdle.idle) {
                return publish(UsbScanState.DETACHED, "USB disconnected. Waiting to reconnect; access retained", reason)
            }
            if (autoConnect.stopped) {
                return publish(UsbScanState.WAITING_FOR_ACCESSORY,
                    if (autoConnect.manual) "Tap “Connect” to start" else "Connection stopped", reason)
            }
            if (com.headswap.desk.dex.PhonePairingService.blocksProjectionForCommittedActivation(ctx)) {
                usbGate.reset()
                return publish(UsbScanState.WAITING_FOR_ACCESSORY, "Finishing desktop activation check…", reason)
            }
            if (DexPrefs(ctx).useDesktopService && !DesktopAccess.isReady(ctx)) {
                usbGate.reset() // A late USB grant must not bypass the selected backend's permission.
                return publish(UsbScanState.FAILED, if (DexPrefs(ctx).useDelegated) "Open NewEra and complete activation" else "Start Shizuku and grant access to NewEra", reason)
            }
            val usb = ctx.getSystemService(UsbManager::class.java)
            val list = usb.accessoryList.orEmpty()
            val acc = list.firstOrNull(::isHeadUnit)
            val carLink = acc != null && headUnit(acc) == HeadUnitKind.CARLINK
            val granted = acc?.let(usb::hasPermission) == true
            // A CarLink cable never takes over from a running wireless connection.
            if (carLink && CarLifeState.running) return publish(UsbScanState.ALREADY_RUNNING, "Head unit connected", reason)
            if (retryPermission) forgetHold()
            if (carLink && granted && !usbGate.isStarting) {
                held?.let { return publish(UsbScanState.FAILED, it, reason, hint = it) }
                CarLinkLauncher.blocker(ctx)?.let { return publish(UsbScanState.FAILED, it, reason, hint = it) }
                // CarLink shows a PIN on the car screen. It is asked for once and remembered as a pairing, not as a PIN.
                if (pin == null && !CarLinkPairing.usbPaired(ctx)) {
                    val known = lastUsbResult.takeIf { it.state == UsbScanState.PIN_REQUIRED }?.hint
                    return publish(UsbScanState.PIN_REQUIRED, "Head unit PIN needed", reason, hint = known ?: CarLinkRetry.FIRST_PIN)
                }
            }
            val active = BridgeService.alive && CarLifeState.running && !CarLifeState.wirelessSession
            val step = usbGate.decide(acc?.let(::accessoryKey), granted, active, retryPermission)
            if (acc != null) CarLifeState.accessory = MainActivity.describe(acc)
            return when (step) {
                UsbScanGate.Step.WAITING -> {
                    CarLifeState.accessory = "not found"
                    val other = list.firstOrNull()?.let { UsbAccessoryPolicy.otherHint(it.manufacturer, it.model) }
                    CarLifeState.status = other ?: WAITING
                    publish(UsbScanState.WAITING_FOR_ACCESSORY, other ?: WAITING, reason, hint = other)
                }
                UsbScanGate.Step.ACTIVE -> publish(UsbScanState.ALREADY_RUNNING, "Head unit connected", reason)
                UsbScanGate.Step.STARTING -> publish(UsbScanState.STARTING, "Starting…", reason)
                UsbScanGate.Step.PERMISSION_PENDING -> publish(UsbScanState.PERMISSION_REQUESTED, "Allow USB access in the system dialog", reason)
                UsbScanGate.Step.DENIED -> publish(UsbScanState.FAILED, "USB access was not granted. Tap “Connect” to try again", reason)
                UsbScanGate.Step.PERMISSION_TIMEOUT -> publish(UsbScanState.FAILED, "No response to the USB request. Close the system dialog and tap “Connect”", reason)
                UsbScanGate.Step.START_FAILED -> publish(UsbScanState.FAILED, "The head unit didn't start. Check the cable, then tap “Connect”", reason)
                UsbScanGate.Step.REQUEST_PERMISSION -> {
                    val token = usbGate.pendingToken!!
                    val pi = PendingIntent.getBroadcast(ctx, token.toInt(),
                        Intent(MainActivity.ACTION_PERMISSION).setPackage(ctx.packageName).putExtra(USB_PERMISSION_TOKEN, token),
                        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    usb.requestPermission(acc!!, pi)
                    publish(UsbScanState.PERMISSION_REQUESTED, "Allow USB access in the system dialog", reason)
                }
                UsbScanGate.Step.START -> {
                    held = null
                    CarLinkState.note = null
                    if (!carLink) ctx.startForegroundService(Intent(ctx, BridgeService::class.java))
                    else if (!CarLinkLauncher.usb(ctx, acc!!, pin)) {
                        usbGate.failed()
                        return publish(UsbScanState.FAILED, "CarLink not started", reason, hint = CarLinkState.note)
                    }
                    publish(UsbScanState.STARTING, if (carLink) "Starting CarLink…" else "Starting CarLife…", reason)
                }
            }
        } catch (e: Exception) {
            usbGate.failed()
            AppLog.i("USB scan failed: ${e.javaClass.simpleName}")
            return publish(UsbScanState.FAILED, "Couldn't open the head unit (${e.javaClass.simpleName}). Check the connection and USB permission", reason)
        }
    }

    /** Verify the actual USB grant, ignore stale callbacks, then continue without another tap. */
    @Synchronized fun handleUsbPermissionResult(ctx: Context, intent: Intent): UsbScanResult? {
        if (intent.action != MainActivity.ACTION_PERMISSION) return null
        try {
            val token = intent.getLongExtra(USB_PERMISSION_TOKEN, -1)
            if (usbGate.pendingToken != token) return null
            val acc = if (android.os.Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra<UsbAccessory>(UsbManager.EXTRA_ACCESSORY)
            if (acc == null) return null
            if (!isHeadUnit(acc)) return null
            val usb = ctx.getSystemService(UsbManager::class.java)
            // UsbAccessory.equals() reads protected serials and throws after permission denial;
            // toString() contains a Binder proxy identity that changes between parcels.
            val key = accessoryKey(acc)
            val present = usb.accessoryList.orEmpty().any { accessoryKey(it) == key }
            val granted = present && intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && usb.hasPermission(acc)
            if (!usbGate.permissionResult(key, token, granted)) return null
            return if (!present || granted) scan(ctx, "USB permission result")
                else publish(UsbScanState.FAILED, "USB access was not granted. Tap “Connect” to try again", "USB permission denied")
        } catch (e: Exception) {
            usbGate.failed()
            AppLog.i("USB permission result failed: ${e.javaClass.simpleName}")
            return publish(UsbScanState.FAILED, "Couldn't verify USB permission. Reconnect the cable and tap “Connect”", "USB permission check")
        }
    }

    /** Service lifecycle hooks keep the activity informed after scan() has returned. */
    @Synchronized fun onUsbSessionStarted() {
        detachedIdle.observeCompatibleAccessory(true)
        usbGate.started()
        publish(UsbScanState.ALREADY_RUNNING, "Head unit connected", "session started")
    }

    @Synchronized fun onUsbStartFailed(detail: String) {
        if (!usbGate.isStarting) return
        usbGate.failed()
        publish(UsbScanState.FAILED, detail, "service not running")
    }

    /**
     * [end] is set when a CarLink connection over the cable ended by itself. True asks the caller to try again: nothing
     * else would, because the head unit is still on the cable.
     */
    @Synchronized internal fun onUsbSessionClosed(end: CarLinkEnd? = null): Boolean {
        manualRequest = false
        if (detachedIdle.idle) {
            usbGate.reset()
            publish(UsbScanState.DETACHED, "USB disconnected. Waiting to reconnect; access retained", "session closed after USB detach")
            return false
        }
        when (end?.let(carLinkRetry::next)) {
            CarLinkRetry.Next.PIN -> {
                usbGate.reset()
                publish(UsbScanState.PIN_REQUIRED, end.text, "session closed", hint = CarLinkRetry.pinText(end.reason))
            }
            CarLinkRetry.Next.HOLD -> {
                // Trying again would only repeat the answer: wait for Connect or for a new cable.
                held = end.text
                usbGate.failed()
                publish(UsbScanState.FAILED, end.text, "session closed", hint = end.text)
            }
            CarLinkRetry.Next.AGAIN -> {
                usbGate.reset()
                publish(UsbScanState.WAITING_FOR_ACCESSORY, end.text, "session closed")
                return true
            }
            null -> {
                usbGate.reset()
                publish(UsbScanState.WAITING_FOR_ACCESSORY, WAITING, "session closed")
            }
        }
        return false
    }

    /** Only BridgeService calls this after confirming physical accessory absence. No privilege teardown. */
    @Synchronized fun onUsbDetached() {
        manualRequest = false
        detachedIdle.detached()
        autoConnect.observeAccessory(null)
        forgetHold()
        usbGate.reset() // Late USB grants cannot restart an absent accessory.
        publish(UsbScanState.DETACHED, "USB disconnected. Waiting to reconnect; access retained", "USB physically disconnected")
    }

    private fun publish(state: UsbScanState, detail: String, reason: String, hint: String? = null): UsbScanResult {
        val result = UsbScanResult(state, detail, hint)
        if (result != lastUsbResult) AppLog.i("USB state=$state ($reason): $detail")
        lastUsbResult = result
        return result
    }

    fun startBridge(ctx: Context) { scan(ctx, "starting bridge") }

    @Synchronized fun stopBridge(ctx: Context, userInitiated: Boolean = true) {
        if (userInitiated) {
            manualRequest = false
            com.headswap.desk.dex.DesktopMusicPlayback.cancel("explicit Stop")
            observeUsbConnection(ctx)
            autoConnect.stop()
            detachedIdle.explicitConnect() // Keep explicit Stop distinct from passive detached idle.
        }
        AppLog.i(if (userInitiated) "Stop button" else "stopped to restore the connection")
        val serviceRequested = BridgeService.alive || usbGate.isStarting
        usbGate.reset() // Any outstanding system USB permission callback is now stale.
        publish(UsbScanState.WAITING_FOR_ACCESSORY, "Connection stopped", "stop")
        if (serviceRequested) ctx.startForegroundService(Intent(ctx, BridgeService::class.java).setAction(BridgeService.ACTION_STOP))
    }

    /** Offline self-check of the AA certificates and TLS: the result goes to the log and AaState.selftest. */
    fun aaSelftest(ctx: Context) {
        val app = ctx.applicationContext
        Thread({ AaCreds.selfTest(app) }, "aa-selftest").start()
    }

    fun transcodeTest(ctx: Context, opts: String) = TranscodeSelfCheck.run(ctx, opts)

    /** Android Auto settings (head unit server): HyperOS hides them from the system settings. */
    fun openAaSettings(ctx: Context) {
        try {
            ctx.startActivity(
                Intent().setComponent(ComponentName(AA_PACKAGE, AA_SETTINGS_ACTIVITY))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            AppLog.i("Android Auto settings opened")
        } catch (e: Exception) {
            AppLog.e("could not open the Android Auto settings", e)
            Toast.makeText(ctx, ctx.getString(R.string.act_open_aa_failed, "${e.javaClass.simpleName}: ${e.message}"), Toast.LENGTH_LONG).show()
        }
    }

    /**
     * The "Open Android Auto" button on the home screen and in onboarding: the user turns the head unit server on (⋮ →
     * "Start head unit server"), so only clear "Car disconnected" and open the AA settings.
     */
    fun startServerFromUi(ctx: Context) {
        HeadswapStatus.markServerRequested()
        openAaSettings(ctx)
    }

    /**
     * A manual check of the head unit server ("For developers"): one attempt with a full handshake, the result as a
     * toast and SRVCHECK lines in the log. Only without the bridge and USB: the check disturbs Android Auto. It does
     * not affect the home screen state.
     */
    fun checkServer(ctx: Context) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        fun toast(text: String) = main.post { Toast.makeText(app, text, Toast.LENGTH_LONG).show() }
        val refusal = AaServerCheck.start(app) { result, detail ->
            toast(
                when (result) {
                    ProbeResult.ALIVE -> app.getString(R.string.dev_check_server_alive)
                    ProbeResult.REFUSED -> app.getString(R.string.dev_check_server_refused)
                    ProbeResult.HUNG -> app.getString(R.string.dev_check_server_hung)
                    ProbeResult.ERROR -> app.getString(R.string.dev_check_server_error, detail ?: "?")
                },
            )
        }
        if (refusal != null) {
            toast(
                app.getString(
                    when (refusal) {
                        ManualServerCheck.Refusal.BRIDGE -> R.string.dev_check_server_bridge
                        ManualServerCheck.Refusal.USB -> R.string.dev_check_server_usb
                        ManualServerCheck.Refusal.RUNNING -> R.string.dev_check_server_running
                    },
                ),
            )
        }
    }

    /** Legacy AA diagnostics entry; this fork never records microphone audio. */
    fun micTest(ctx: Context) {
        AppLog.i("HeadSwap DeX: microphone recording is not supported")
    }
}
