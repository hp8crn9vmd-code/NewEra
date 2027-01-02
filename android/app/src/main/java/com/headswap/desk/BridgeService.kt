package com.headswap.desk

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import android.net.Network
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.headswap.desk.aa.AaBridgeCore
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.aa.BridgeHost
import com.headswap.desk.aa.CarVolume
import com.headswap.desk.aa.HeadUnitId
import com.headswap.desk.aa.MetaRelay
import com.headswap.desk.aa.MicMode
import com.headswap.desk.aa.RefDecoder
import com.headswap.desk.aa.VideoGeometry
import com.headswap.desk.aa.VideoMode
import com.headswap.desk.cluster.ClusterMediaSource
import com.headswap.desk.cluster.CarLifeForegroundGuidance
import com.headswap.desk.cluster.ClusterNavigationSource
import com.headswap.desk.dex.DexConnector
import com.headswap.desk.dex.ShizukuDexConnector
import com.headswap.desk.dex.DelegatedDexConnector
import com.headswap.desk.dex.DesktopAccess
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.dex.PhoneIdleMode
import com.headswap.desk.dex.DexState
import com.headswap.desk.dex.DesktopRecoveryPolicy
import com.headswap.desk.dex.DesktopAudioCapture
import com.headswap.desk.link.CarTransport
import com.headswap.desk.link.HeadUnitSession
import com.headswap.desk.link.LinkSetupException
import com.headswap.desk.link.PortTakenException
import com.headswap.desk.link.StreamTransport
import com.headswap.desk.link.Tcp6Listener
import com.headswap.desk.link.TransportCaps
import com.headswap.desk.link.carlink.CarLinkAtHand
import com.headswap.desk.link.carlink.CarLinkEnd
import com.headswap.desk.link.carlink.CarLinkKind
import com.headswap.desk.link.carlink.CarLinkLauncher
import com.headswap.desk.link.carlink.CarLinkPairing
import com.headswap.desk.link.carlink.CarLinkRequest
import com.headswap.desk.link.carlink.CarLinkRetry
import com.headswap.desk.link.carlink.CarLinkSearch
import com.headswap.desk.link.carlink.CarLinkSession
import com.headswap.desk.link.carlink.CarLinkState
import com.headswap.desk.link.carlink.KnownHeadUnits
import com.headswap.desk.link.bt.CarBtState
import com.headswap.desk.link.bt.CarlifeBtProbe
import com.headswap.desk.link.car.AutoOffDebounce
import com.headswap.desk.link.car.BT_HINT_MS
import com.headswap.desk.link.car.BtReconnectHint
import com.headswap.desk.link.car.CAR_NET_DELAY_MS
import com.headswap.desk.link.car.CAR_NET_TIMEOUT_MS
import com.headswap.desk.link.car.CarConnMode
import com.headswap.desk.link.car.CarMac
import com.headswap.desk.link.car.CarNetEvent
import com.headswap.desk.link.car.CarNetPolicy
import com.headswap.desk.link.car.CarNetState
import com.headswap.desk.link.car.CarNetwork
import com.headswap.desk.link.car.CarProfile
import com.headswap.desk.link.car.CarWifi
import com.headswap.desk.link.car.WaitRoundPolicy
import com.headswap.desk.link.car.WirelessPrefs
import com.headswap.desk.link.car.CarLifeConnectionMode
import com.headswap.desk.link.car.WirelessCarLife
import com.headswap.desk.link.car.WirelessConnectionPolicy
import com.headswap.desk.link.diag.NetProbe
import com.headswap.desk.link.diag.WLog
import com.headswap.desk.link.wifi.HotspotBeacon
import com.headswap.desk.link.wifi.LanIface
import com.headswap.desk.reserve.DriveReserve
import com.headswap.desk.ui.HeadswapNotification
import com.headswap.desk.ui.Actions
import com.headswap.desk.ui.UsbDetachPolicy
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService

/**
 * Foreground service (connectedDevice): holds the transport (USB accessory or debug TCP) and the session with the HU.
 * The AA side of the bridge (BridgeHost) lives for the lifetime of the service, not of one USB session: a USB drop
 * closes the CarLife session, AA stays alive for BridgeHost.GRACE_MS and is picked up by the next USB session. All
 * service state (session, host, stopRequested) is touched only by the main thread.
 */
class BridgeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var session: HeadUnitSession? = null
    private var clusterMedia: ClusterMediaSource? = null
    private var videoPlayback: com.headswap.desk.dex.VideoPlayback? = null
    private var notificationShade: com.headswap.desk.notify.HuNotificationShade? = null
    private var clusterNavigation: ClusterNavigationSource? = null
    private var foregroundGuidance: CarLifeForegroundGuidance? = null
    private var unobserveNavigationHints: (() -> Unit)? = null
    private var unobserveNavigationStreetNames: (() -> Unit)? = null
    private var unobserveWirelessEnabled: (() -> Unit)? = null
    private var host: BridgeHost? = null
    private var powerDiagnostics: com.headswap.desk.dex.DesktopPowerDiagnostics? = null
    private var phoneIdleTimer: com.headswap.desk.dex.CarLifePhoneIdleTimer? = null
    private var phoneCurtain: com.headswap.desk.dex.PhoneCurtain? = null
    private var phoneSleep: com.headswap.desk.dex.PhoneSleepKeeper? = null
    private val desktopAudio by lazy { DesktopAudioCapture(applicationContext) }
    private var stopRequested = false
    private var lastSessionWasUsb = false
    private var physicalUsbDetached = false
    private val desktopRecovery = DesktopRecoveryPolicy()
    private data class Recovery(val attempt: DesktopRecoveryPolicy.Attempt, val session: HeadUnitSession,
        val owner: BridgeHost, val isolatedSession: Boolean)
    private var pendingDesktopRecovery: Recovery? = null
    /** debug tcp6: the listener waits for 6/6 (debug-tcp6 thread); Stop cancels it. */
    @Volatile private var pendingTcp6: Tcp6Listener? = null
    private val linkLock = Any()
    @Volatile private var linkEpoch = 0L
    /**
     * tcp6/wireless bring-up in progress (from start until 6/6 or failure); the service is not stopped meanwhile. Main
     * thread only.
     */
    private var linkWaiting = false
    /**
     * Wireless (beta, branch B) enabled by the user: after a drop, wait for the car again. Written by the main thread,
     * also read by the connector.
     */
    @Volatile private var wifiBMode = false
    /**
     * Auto mode: the selected car is nearby over Bluetooth (ACL_CONNECTED); Wi-Fi waiting is kept while it is nearby.
     * Written by the main thread, read by status callbacks.
     */
    @Volatile private var autoMode = false
    /** Waiting was started/taken over by auto mode: once the car leaves, it is not resumed. Main thread only. */
    private var autoStarted = false
    /**
     * The USB session ended with the car nearby: after [USB_TO_AIR_MS] start waiting over the air. Main thread only.
     */
    private var usbToAirPending = false
    private var usbHandoffFrom: HeadUnitSession? = null
    private val serviceStarts = ServiceStartOwnership()
    private val usbToAirTick = Runnable { usbToAir() }
    private val autoOff = AutoOffDebounce(AUTO_OFF_DEBOUNCE_MS) { SystemClock.elapsedRealtime() }
    private val autoOffTick = Runnable { if (autoOff.fire()) checkAutoOff() }
    /** A newer word about the car makes an answer that is still on its way worthless. Main thread only. */
    private var autoOffRound = 0
    /** The "connect the phone to the car's Wi-Fi" hint has already been shown (once per auto-mode round). */
    private var hintShown = false
    private val hintTick = Runnable { showWifiHint() }
    /**
     * Joining the car's Wi-Fi (WifiNetworkSpecifier); created on first request: without a car network (and on USB) it
     * does not exist at all.
     */
    private var carNetImpl: CarNetwork? = null
    private val carNet: CarNetwork
        get() = carNetImpl ?: CarNetwork(this).also { carNetImpl = it }
    private val carNetBusy: Boolean
        get() = carNetImpl?.state.let { it == CarNetState.REQUESTING || it == CarNetState.AVAILABLE }
    /** Start of Wi-Fi waiting (auto or manual): [CAR_NET_DELAY_MS] is counted from it. Main thread only. */
    private var waitSince = 0L
    /** When the car was last connected (USB/air session, car network); 0 = never. Main thread only. */
    private var carSeenAt = 0L
    /** During this wait the selected car turned out to be connected over Bluetooth. Main thread only. */
    private var carBtNear = false
    /** 6/6 received, the session is about to start: the car network request is no longer needed. Main thread only. */
    private var sixReady = false
    /**
     * The wait is deliberately aborted for a new beacon on the car network: the failure branch in startTcp6 is not
     * giving up. Main thread only.
     */
    private var restartingForCarNet = false
    private val carNetTick = Runnable { requestCarNet() }
    /** How many times in a row this wait heard that the car network is not there: the pause of [CarNetPolicy.retryMs]. */
    private var carNetFails = 0
    /**
     * During this wait the HU sent TARGET_INFO over Bluetooth: Wi-Fi Direct, the car network is not needed. Main thread
     * only.
     */
    private var p2pThisWait = false
    /**
     * Wi-Fi Direct car (TARGET_INFO in this wait or in the profile): the car network is not requested, the Wi-Fi hint
     * is not shown.
     */
    private val wifiDirectCar: Boolean
        get() = p2pThisWait || CarProfile(this).connMode == CarConnMode.BT_CARLIFE
    /** `car-skip` has already been logged in this wait. Main thread only. */
    private var carSkipLogged = false
    /**
     * HU connections to RFCOMM `carlife` in this wait, and whether the "reconnect Bluetooth" hint was shown. Main
     * thread only.
     */
    private var btAcceptsThisWait = 0
    private var btHintShown = false
    /** The "turn on Wi-Fi" notification is up (Wi-Fi Direct hit Wi-Fi being off). Main thread only. */
    private var wifiOffShown = false
    /** The same for Bluetooth, which the car needs to find this phone. Main thread only. */
    private var bluetoothOffShown = false
    private val btHintTick = Runnable { checkBtHint() }
    /** Bluetooth of the car was ended and begun anew in this wait, because it had not opened its wireless connection. */
    private var btRenewed = false
    private val carReach by lazy { com.headswap.desk.link.bt.CarReach(this) }
    private val awake = StayAwake(this, "headswap:session")
    private val notices by lazy { WaitNotices(this, CHANNEL) }
    private val wifiAwake by lazy { com.headswap.desk.link.WifiAwake(this) }
    private val audioDiag = AudioDiag()
    /**
     * Branch A, diagnostics: listen on RFCOMM `carlife` while waiting for the car over Wi-Fi. Callbacks from the bt
     * thread are posted to the main thread.
     */
    private val btProbe by lazy {
        CarlifeBtProbe(
            this,
            onAccept = { main.post { onBtAccept() } },
            onTargetInfo = { mac -> main.post { onBtTargetInfo(mac) } },
            onP2pBusy = { main.post { onP2pBusy() } },
            onWifi = { on -> main.post { onP2pWifi(on) } },
            onBluetooth = { on -> main.post { onPhoneBluetooth(on) } },
        )
    }
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "bridge-grace").also { it.isDaemon = true } }

    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == MainActivity.ACTION_PERMISSION) {
                val result = Actions.handleUsbPermissionResult(this@BridgeService, intent)
                if (result?.state == Actions.UsbScanState.FAILED && session == null && host == null && !linkWaiting) finish()
                return
            }
            if (intent.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED &&
                WirelessPrefs(this@BridgeService).mode == CarLifeConnectionMode.AUTO && !stopRequested) {
                // The live foreground service can request the standard USB permission without a second transport owner.
                Actions.scan(this@BridgeService, "AUTO: USB attached")
            }
            if (intent.action == UsbManager.ACTION_USB_ACCESSORY_DETACHED) {
                AppLog.i("USB_ACCESSORY_DETACHED")
                // A queued old broadcast must not stop a new accessory or a wireless session.
                observePhysicalUsbDetach("USB accessory detached broadcast")
            }
        }
    }

    /** USB transport stops; the existing desktop grace and separate activation remain intact. */
    private fun observePhysicalUsbDetach(reason: String): Boolean {
        val present = runCatching {
            getSystemService(UsbManager::class.java).accessoryList.orEmpty().any(Actions::isHeadUnit)
        }.getOrNull()
        if (!UsbDetachPolicy.confirmedDetached(lastSessionWasUsb, present)) return false
        if (physicalUsbDetached) return true
        physicalUsbDetached = true
        com.headswap.desk.dex.DesktopMusicPlayback.physicalDetach(this)
        cancelDesktopRecovery()
        Actions.onUsbDetached()
        // Preserve a deliberate wireless opt-in when the already-selected car is still nearby.
        // An unplug from an ordinary computer never arms wireless on its own.
        autoMode = WirelessConnectionPolicy.retainAutoAfterUsbDetach(
            WirelessPrefs(this).enabled, CarProfile(this).isSet, autoMode)
        wifiBMode = false
        autoStarted = false
        usbToAirPending = false
        main.removeCallbacks(usbToAirTick)
        notices.cancel(WaitNotice.CABLE_OUT)
        cancelAutoOff()
        cancelHint()
        stopCarNet(CarNetEvent.STOP, "usb-detach")
        cancelLinkWait()
        CarLifeState.wireless = null
        btProbe.stop("USB disconnected")
        AppLog.i("DESKTOP USB detached: keep 8s desktop grace and activation ($reason)", false)
        val current = session
        if (current != null && overCable(current.transportKind)) current.close("USB physically disconnected")
        else if (host == null) finish() // Existing host grace/teardown owns its own deadline and ACK.
        return true
    }

    private fun overCable(kind: String) = kind == TransportCaps.USB_AOA.kind || kind == CarLinkKind.USB

    override fun onCreate() {
        super.onCreate()
        alive = true
        AppLog.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notif_channel_bridge), NotificationManager.IMPORTANCE_LOW))
        // System broadcasts and our own permission PendingIntent only: no other app may send these.
        registerReceiver(detachReceiver, IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
            addAction(UsbManager.ACTION_USB_ACCESSORY_ATTACHED)
            addAction(MainActivity.ACTION_PERMISSION)
        }, Context.RECEIVER_NOT_EXPORTED)
        audioDiag.start(this)
        notificationShade = com.headswap.desk.notify.HuNotificationShade(this).also { it.start() }
        unobserveWirelessEnabled = WirelessPrefs(this).observeEnabled { enabled ->
            if (!enabled) main.post {
                if (unobserveWirelessEnabled != null && !WirelessPrefs(this).enabled) onWirelessDisabled()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        serviceStarts.delivered(startId)
        if (intent?.action == ACTION_DESKTOP_HOME) {
            val accepted = !stopRequested && session != null && host?.showDesktop() == true
            AppLog.i("DESKTOP home request accepted=$accepted", false)
            if (session == null && host == null && !linkWaiting) stopSelfResult(startId)
            return stickiness()
        }
        // A panel command belongs only to an existing session. A late UI click must
        // never create a foreground service, acquire USB, or start a new desktop.
        if (intent?.action == ACTION_PHONE_SCREEN_OFF || intent?.action == ACTION_PHONE_SCREEN_ON) {
            val off = intent.action == ACTION_PHONE_SCREEN_OFF
            val panelSelected = !off || DexPrefs(this).let { it.desktopPanelControl && it.phoneScreenMode == PhoneIdleMode.PANEL }
            val accepted = panelSelected && !stopRequested && session != null && host?.setPhoneScreenOff(off) == true
            AppLog.i("DEX phone panel request off=$off accepted=$accepted", false)
            if (session == null && host == null && !linkWaiting) stopSelfResult(startId)
            return stickiness()
        }
        // startForegroundService requires startForeground within 5 s, do it right away
        val n = HeadswapNotification.build(this, CHANNEL, NOTIF_ID)
        if (intent == null) {
            // process killed by the system (LMK in the middle of an over-the-air session, h610), Android restarted the
            // service via START_STICKY
            try {
                startForegroundTyped(n)
            } catch (e: Exception) {
                AppLog.e("service: restarted by the system, foreground was not allowed", e)
                WLog.ev(WLog.TRIGGER, "sticky-fail", "err" to e.javaClass.simpleName)
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            onStickyRestart()
            return stickiness()
        }
        startForegroundTyped(n)
        command(intent)
        // Refused or failed before a session existed: the phone shows why.
        if (intent.action == ACTION_CARLINK && session == null) CarLinkState.note = CarLifeState.status
        return stickiness()
    }

    /**
     * Wireless or auto mode is on: after the process is killed Android will restart the service ([onStickyRestart]).
     * ACL_CONNECTED itself will not come - the car's Bluetooth did not drop, and without this the air link did not come
     * up until the next trip (h610).
     */
    private fun stickiness() = if ((wifiBMode || autoMode) && !stopRequested) START_STICKY else START_NOT_STICKY

    /**
     * Restart after the process was killed: the state is lost; if the chosen car is nearby over Bluetooth, wait for it
     * as on ACL_CONNECTED.
     */

    private fun onStickyRestart() {
        if (!DexPrefs(this).autoConnectUsb) { finish(); return }
        AppLog.i("service: restarted by the system after the process was killed")
        val mac = CarProfile(this).btMac
        if (!BuildConfig.WIRELESS_BETA || mac == null || WirelessCarLife.unavailableReason(this) != null) {
            WLog.ev(WLog.TRIGGER, "sticky-restart", "resume" to false, "why" to "no-car")
            finish()
            return
        }
        CarBtState.check(this, mac) { near ->
            WLog.ev(WLog.TRIGGER, "sticky-restart", "near" to near)
            if (session != null || wifiBMode || stopRequested) return@check      // a command arrived while checking (ACL, cable, Stop)
            if (near) onCarAuto() else if (host == null && !linkWaiting) finish()
        }
    }

    private fun command(intent: Intent?) {
        // Taken first: whatever gate refuses it below, a request with a PIN must not wait for a later start.
        val carLink = if (intent?.action == ACTION_CARLINK) CarLinkLauncher.take() else null
        if (intent?.action == ACTION_STOP) {
            AppLog.i("service: stopped by command")
            stopRequested = true
            Actions.clearManualConnectionRequest()
            usbHandoffFrom = null
            com.headswap.desk.dex.DesktopMusicPlayback.cancel("explicit Stop")
            cancelDesktopRecovery()
            cancelWirelessWaiting("stop")
            val s = session
            if (s != null) {
                s.close("stopped by user")        // onSessionClosed will see stopRequested: AA closes immediately
            } else {
                val h = host
                if (h != null) h.shutdown("stopped by user") else finish()
            }
            return
        }
        if (session == null && intent?.action != ACTION_WIFI_B_AUTO_OFF && !DriveReserve.allowed(this)) {
            AppLog.i("service: no drive time left")
            CarLifeState.status = DriveReserve.EMPTY
            if (intent?.action == ACTION_WIFI_B_AUTO) DriveReserve.remind(this)
            failStart()
            return
        }
        // auto start via the car's Bluetooth: handled before the session check; with a running session only the flag is
        // needed
        if (session == null && com.headswap.desk.dex.PhonePairingService.blocksNewProjection(this)) {
            CarLifeState.status = "Finishing desktop activation check…"
            AppLog.i("DESKTOP transport start deferred until phone activation completes", false)
            failStart()
            return
        }
        if (intent?.action == ACTION_WIFI_B_AUTO) {
            onCarAuto()
            return
        }
        if (intent?.action == ACTION_WIFI_B_AUTO_OFF) {
            onCarAutoOff()
            return
        }
        if (session == null && !Actions.mayStart(this)) {
            CarLifeState.status = "Tap Connect to start"
            failStart()
            return
        }
        val existing = session
        if (existing != null && intent?.action == null) {
            val usb = getSystemService(UsbManager::class.java)
            val accessory = usb.accessoryList.orEmpty().firstOrNull(Actions::isCarLife)
            if (WirelessConnectionPolicy.mayHandoffToUsb(WirelessPrefs(this).mode,
                    existing.transportKind == TransportCaps.TCP6.kind, accessory != null,
                    accessory?.let(usb::hasPermission) == true)) {
                if (usbHandoffFrom == null) {
                    usbHandoffFrom = existing
                    cancelWirelessWaiting("automatic switch to USB")
                    existing.close("automatic switch to USB")
                }
                return
            }
        }
        if (session != null) {
            AppLog.i("service: a session is already running, ignoring the repeated start")
            return
        }
        if (intent?.action == ACTION_CARLINK) {
            if (carLink != null) startCarLink(carLink) else failStart()
            return
        }

        // debug build only: instead of the USB accessory, TCP to the HU emulator on the PC (adb reverse); in release
        // port() is always null
        val dbgPort = DebugTransport.port(intent)
        if (dbgPort != null) {
            AppLog.i("service: debug transport, connecting to 127.0.0.1:$dbgPort")
            Thread({
                val pfd = DebugTransport.connect(dbgPort)
                main.post {
                    if (pfd == null) {
                        CarLifeState.status = "debug TCP: no connection"
                        failStart()
                    } else if (session != null) {
                        pfd.close()
                    } else {
                        startSession(StreamTransport.fromPfd(pfd, TransportCaps.TCP_DEBUG, "TCP 127.0.0.1:$dbgPort"))
                    }
                }
            }, "debug-tcp").start()
            return
        }

        // debug build only: wireless format, 6 TCP sockets on 127.0.0.1 (adb forward), the HU connects itself
        if (DebugTransport.tcp6(intent)) {
            startTcp6Debug(DebugTransport.tcp6Bind(intent))
            return
        }
        // wireless, branch B (phone hotspot + beacon): button in the beta build settings or debug entry
        if (intent?.action == ACTION_WIFI_B || DebugTransport.wifiB(intent)) {
            if (WirelessPrefs(this).mode == CarLifeConnectionMode.AUTO && WirelessCarLife.hasCompatibleUsb(this)) {
                Actions.scan(this, "AUTO: USB before wireless start")
                return
            }
            val unavailable = WirelessCarLife.unavailableReason(this)
            if (unavailable != null) {
                CarLifeState.status = unavailable
                failStart()
                return
            }
            if (wifiBMode && linkWaiting && !stopRequested) {
                // repeated press, waiting already in progress: accept/TARGET_INFO counters are not reset (otherwise a
                // false bt hint, h126)
                autoStarted = false
                WLog.ev(WLog.TRIGGER, "manual-mark", "why" to "waiting")
                return
            }
            wifiBMode = true
            autoStarted = false      // manual start: the car leaving over Bluetooth does not stop it
            stopRequested = false
            carLinkAnew()
            beginWait()
            startWifiB()
            btProbe.start()      // after WLog.begin in startWifiB: t= in WL bt lines counted from the start of the attempt
            return
        }

        if (WirelessPrefs(this).mode == CarLifeConnectionMode.WIFI) {
            CarLifeState.status = "Wi-Fi is selected"
            failStart()
            return
        }
        val usb = getSystemService(UsbManager::class.java)
        val acc = usb.accessoryList?.firstOrNull(Actions::isCarLife)
        if (acc == null) {
            AppLog.i("service: no accessory, stopping")
            CarLifeState.status = "no accessory"
            failStart()
            return
        }
        if (!usb.hasPermission(acc)) {
            AppLog.i("service: no permission for the accessory, stopping")
            CarLifeState.status = "no accessory permission"
            failStart()
            return
        }
        val pfd = try {
            usb.openAccessory(acc)
        } catch (e: Exception) {
            AppLog.e("openAccessory", e)
            null
        }
        if (pfd == null) {
            AppLog.i("service: openAccessory returned null")
            CarLifeState.status = "openAccessory: error"
            failStart()
            return
        }
        AppLog.i("service: accessory opened: ${MainActivity.describe(acc)}")
        if (wifiBMode || pendingTcp6 != null) {
            // cable beats air: waiting for the car over Wi-Fi is cancelled; after the USB session it resumes only if
            // the car is nearby over Bluetooth and there is no cable (usbToAir)
            AppLog.i("service: cable connected, cancelling the Wi-Fi wait (USB wins)")
            WLog.ev(WLog.LINK, "usb-wins")
            wifiBMode = false
            autoStarted = false
            cancelHint()
            stopCarNet(CarNetEvent.USB_WINS, "usb")
            CarLifeState.wireless = null
            btProbe.stop("cable")
            cancelLinkWait()
        }
        startSession(StreamTransport.fromPfd(pfd, TransportCaps.USB_AOA, MainActivity.describe(acc)))
    }

    /**
     * debug tcp6: listen on 6 ports on loopback, wait for the HU (pc-headunit --transport tcp6), then a normal session.
     */
    private fun startTcp6Debug(bind: String) {
        stayAwakeForTheCar(TCP6_WAIT_MS)
        startTcp6("tcp6", bind, TCP6_WAIT_MS, beacon = null)
    }

    /**
     * Branch B (phone hotspot): "CarlifeHost" beacon on 7999 and responder on 8999, 6 ports on 0.0.0.0, only addresses
     * from the subnets the beacon goes to are allowed. The user turns the hotspot on. Debug entry only for now (`--ez
     * debug_wifi_b true`).
     */
    private fun startWifiB() {
        if (session == null && !Actions.mayStart(this)) {
            cancelWirelessWaiting("manual connection required")
            if (host == null) finish()
            return
        }
        CarLifeState.wireless = waitingText("…")
        // the phone is already on the car network (WifiNetworkSpecifier): beacon and responder only there, sockets
        // bound to that network
        val carIface = carNetImpl?.ifaceName
        val carNetwork = if (carIface != null) carNetImpl?.current else null
        val beacon = HotspotBeacon(
            ifaces = { LanIface.scan().let { all -> if (carNetwork != null) all.filter { it.name == carIface } else all } },
            bindNetwork = carNetwork,
            onIfaces = { list ->
                // a Wi-Fi Direct car does not need the hotspot, and when on it occupies Wi-Fi Direct (h214): do not ask
                // to turn it on
                if (wifiBMode && !stopRequested) {
                    CarLifeState.wireless = if (list.isEmpty()) {
                        if (wifiDirectCar) waitingText("Wi-Fi Direct") else getString(R.string.wl_state_no_hotspot)
                    } else waitingText(list.joinToString(", ") { it.name })
                }
            },
        )
        startTcp6("wifi-b", "0.0.0.0", WIFI_B_WAIT_MS, beacon)
        if (linkWaiting) WLog.ev(WLog.LINK, "car-wifi", "carWifi" to if (CarWifi(this).isSet) "set" else "unset", "bound" to (carNetwork != null))
        if (autoMode && !hintShown && linkWaiting) {
            main.removeCallbacks(hintTick)
            main.postDelayed(hintTick, AUTO_HINT_MS)
        }
        if (linkWaiting) scheduleCarNet()
        lookForCarLink()
    }

    /**
     * The phone is in a pocket when the car comes: asleep, it would neither tell the network about itself nor answer in time.
     * One full round each time the car shows itself. A car that stays near and never comes over Wi-Fi lets the phone sleep.
     */
    private fun stayAwakeForTheCar(ms: Long = WIFI_B_WAIT_MS) { if (session == null) awake.hold(ms) }

    /** New Wi-Fi wait (auto or manual): reset the counters and the Bluetooth hint timer. */
    private fun beginWait() {
        stayAwakeForTheCar()
        waitSince = SystemClock.elapsedRealtime()
        carNetFails = 0
        carBtNear = false
        p2pThisWait = false
        carSkipLogged = false
        btAcceptsThisWait = 0
        btHintShown = false
        btRenewed = false
        main.removeCallbacks(btHintTick)
        main.postDelayed(btHintTick, BT_HINT_MS)
        reachCar()
    }

    /**
     * The Bluetooth of the car is connected while its screen is used, and while a chosen head unit is awaited over the air:
     * it opens its wireless connection only to a phone that is connected.
     */
    private fun reachCar() {
        if (!stopRequested && alive && (session != null || wifiBMode && CarProfile(this).isSet)) carReach.start() else carReach.stop()
        lookForCarLink()
    }

    // ---------------- CarLink without a cable ----------------

    private val carLinkRetry = CarLinkRetry()
    private val carLinkAtHand = CarLinkAtHand()
    private val carLinkSearch by lazy { CarLinkSearch(this, quiet = true, ::onCarLinkHeard) }
    /** The CarLink connection that runs now. */
    private var carLinkRequest: CarLinkRequest? = null

    /** While NewEra waits for the car over the air, a CarLink head unit that it is paired with may be the one that comes. */
    private fun lookForCarLink() {
        if (alive && wifiBMode && !stopRequested && session == null && KnownHeadUnits(this).anyPaired) carLinkSearch.start() else carLinkSearch.stop()
    }

    /** The person has asked for a connection, or the car has just come: whatever was before doesn't count. */
    private fun carLinkAnew() {
        carLinkRetry.reset()
        carLinkAtHand.clear()
    }

    private fun onCarLinkHeard(target: carlinkpro.wireless.WirelessTarget) {
        if (!wifiBMode || stopRequested || session != null) return
        // The car is already talking CarLife with the phone.
        if (btAcceptsThisWait > 0 || p2pThisWait || sixReady) return
        val unit = KnownHeadUnits(this).find(target)?.takeIf { it.paired } ?: return
        if (!carLinkAtHand.heard(unit.id, SystemClock.elapsedRealtime()) || CarLinkLauncher.blocker(this) != null) return
        WLog.ev(WLog.LINK, "carlink-heard")
        markCarSeen()
        carLinkSearch.stop()
        CarLinkLauncher.wifi(this, target, pin = null, byItself = true)
    }

    /**
     * A head unit without a cable comes back like one with CarLife: the same wait, which also listens for it. One that ended the
     * connection itself, or that fails again and again, has to go silent first. See [CarLinkAtHand].
     */
    private fun waitAgainForCarLink(request: CarLinkRequest, end: CarLinkEnd?) {
        if (stopRequested || end == null) return
        val next = carLinkRetry.next(end)
        if (next != CarLinkRetry.Next.AGAIN) carLinkAtHand.hold(request.unit, SystemClock.elapsedRealtime())
        // The car had come by itself, and has left again while it was connected.
        if (next == CarLinkRetry.Next.PIN || autoStarted && !autoMode) return
        if (!DexPrefs(this).autoConnectUsb || WirelessCarLife.unavailableReason(this) != null) return
        wifiBMode = true
        beginWait()
        btProbe.start()
    }

    /**
     * Nobody has to choose a Bluetooth device for a CarLink head unit, but it is the one that wakes NewEra when the car comes.
     * If exactly one car is connected while the picture is there, it is this one.
     */
    private val rememberCarBluetooth = Runnable {
        if (session?.transportKind != CarLinkKind.WIFI || CarProfile(this).isSet || !DexPrefs(this).autoConnectUsb) return@Runnable
        CarBtState.cars(this) { cars ->
            val car = cars.singleOrNull() ?: return@cars
            if (session?.transportKind != CarLinkKind.WIFI || CarProfile(this).isSet) return@cars
            CarProfile(this).save(car.address, car.name.ifEmpty { null }, -1)
            CarProfile.enableTrigger(this, true)
            WLog.ev(WLog.TRIGGER, "car-learned", "dev" to WLog.maskMac(car.address))
        }
    }

    private fun carLinkHasPicture(request: CarLinkRequest) {
        request.onPicture()
        if (request.kind != CarLinkKind.WIFI) return
        for (delay in CAR_BLUETOOTH_MS) main.postDelayed(rememberCarBluetooth, delay)
    }

    private fun markCarSeen() {
        carSeenAt = SystemClock.elapsedRealtime()
    }

    private fun sinceCarMs(): Long? = if (carSeenAt == 0L) null else SystemClock.elapsedRealtime() - carSeenAt

    /**
     * Car network request: [CAR_NET_DELAY_MS] after the wait starts (if the network is set), or immediately if the car
     * was just connected ([CarNetPolicy.delayMs]). Not needed for a Wi-Fi Direct car.
     */
    private fun scheduleCarNet() {
        main.removeCallbacks(carNetTick)
        if (!CarWifi(this).isSet) return
        if (wifiDirectCar) {
            logCarSkip()
            return
        }
        val since = sinceCarMs()
        val proven = CarWifi(this).proven
        val delay = CarNetPolicy.delayMs(since, carBtNear, proven)
        if (delay == 0L) WLog.ev(WLog.LINK, "car-net-now", "sinceCarMs" to since, "carBt" to carBtNear, "proven" to proven)
        main.postDelayed(carNetTick, (delay - (SystemClock.elapsedRealtime() - waitSince)).coerceAtLeast(0))
        if (delay > 0L) checkCarBtNear()
    }

    /**
     * The selected car is connected over Bluetooth: it is nearby, request the car network right away. Without a
     * selected car we do not look (headphones).
     */
    private fun checkCarBtNear() {
        val mac = CarProfile(this).btMac ?: return
        CarBtState.check(this, mac) { near ->
            if (!near || carBtNear || !wifiBMode || stopRequested || !linkWaiting || session != null) return@check
            carBtNear = true
            scheduleCarNet()
        }
    }

    private fun requestCarNet() {
        val w = CarWifi(this)
        val ssid = w.ssid ?: return
        val ok = CarNetPolicy.shouldRequest(
            carWifiSet = w.isSet,
            autoOrManualWaiting = wifiBMode && linkWaiting && !stopRequested,
            sessionActive = session != null,
            usbActive = session?.transportKind == TransportCaps.USB_AOA.kind,
            alreadyRequesting = carNetBusy,
            waitedMs = SystemClock.elapsedRealtime() - waitSince,
            sixOfSixReady = sixReady,
            wifiDirectCar = wifiDirectCar,
            delayMs = CarNetPolicy.delayMs(sinceCarMs(), carBtNear, w.proven),
        )
        if (!ok) return
        carNet.request(ssid, w.pass, CAR_NET_TIMEOUT_MS, ::onCarNetAvailable, ::onCarNetUnavailable, ::onCarNetLost)
    }

    /**
     * Stop waiting (or service death): cancel the delayed request and, per [CarNetPolicy], the network request itself.
     */
    private fun stopCarNet(event: CarNetEvent, why: String) {
        main.removeCallbacks(carNetTick)
        restartingForCarNet = false
        if (CarNetPolicy.shouldRelease(event)) carNetImpl?.release(why)
    }

    private fun logCarSkip() {
        if (carSkipLogged) return
        carSkipLogged = true
        WLog.ev(WLog.LINK, "car-skip", "why" to "wifi-direct")
    }

    /** The HU sent TARGET_INFO (Wi-Fi Direct): the car network is not needed, nor is the Wi-Fi hint. */
    private fun onBtTargetInfo(mac: String?) {
        if (!wifiBMode || stopRequested) return
        val profile = CarProfile(this)
        // a car is selected and it is this one: remember forever; not selected or a different one - only for this wait
        if (CarMac.same(profile.btMac, mac)) profile.connMode = CarConnMode.BT_CARLIFE
        p2pThisWait = true
        main.removeCallbacks(carNetTick)
        if (carNetBusy) carNetImpl?.release("p2p")      // callbacks are removed without calls: onUnavailable/onLost will not come
        if (CarWifi(this).isSet) logCarSkip()
        cancelHint()
    }

    /** discoverPeers returned BUSY: on Samsung this means the hotspot is on, ask to turn it off. */
    private fun onP2pBusy() {
        if (!wifiBMode || stopRequested || !linkWaiting) return
        CarLifeState.wireless = getString(R.string.wl_state_p2p_busy)
    }

    private fun onBtAccept() {
        if (!wifiBMode || stopRequested) return
        btAcceptsThisWait++
        cancelBtHint()
    }

    private fun onCarNetAvailable(@Suppress("UNUSED_PARAMETER") network: Network) {
        markCarSeen()
        carNetFails = 0
        restartForCarNet()
    }

    /**
     * The car network appeared or disappeared while waiting: restart the wait so the beacon goes (or stops going)
     * through it. The session is not touched.
     */
    private fun restartForCarNet() {
        if (!wifiBMode || stopRequested || session != null || sixReady || !linkWaiting || wifiDirectCar) return
        val l = pendingTcp6
        if (l == null) {      // the listener is still opening (or has already returned a result): retry while waiting
            main.postDelayed({ restartForCarNet() }, 300)
            return
        }
        restartingForCarNet = true
        WLog.ev(WLog.LINK, "rearm", "after" to "car-net")
        l.abort()
    }

    private fun onCarNetUnavailable(reason: String) {
        if (wifiDirectCar) return
        if (autoMode && !hintShown) showWifiHint()      // there will be no car network: let the user connect to Wi-Fi themselves
        if (!wifiBMode || stopRequested || !linkWaiting || session != null) return
        val ms = CarNetPolicy.retryMs(reason, CarWifi(this).proven, carNetFails) ?: return
        carNetFails++
        WLog.ev(WLog.LINK, "car-net-retry", "ms" to ms, "n" to carNetFails)
        main.removeCallbacks(carNetTick)
        main.postDelayed(carNetTick, ms)
    }

    private fun onCarNetLost() {
        markCarSeen()
        if (!wifiBMode || stopRequested || session != null) return
        restartForCarNet()
        scheduleCarNet()
    }

    /** Waiting status; in auto mode marked as the car being nearby over Bluetooth. */
    private fun waitingText(ifaces: String) = getString(if (autoMode) R.string.wl_state_auto else R.string.wl_state_waiting, ifaces)

    /**
     * ACL_CONNECTED of the selected car: wait over Wi-Fi while it is nearby. A running session (USB or air) is not
     * touched.
     */
    private fun onCarAuto() {
        Actions.observeUsbConnection(this)
        if (session == null && (!DexPrefs(this).autoConnectUsb || Actions.isUsbAutoStartStopped())) {
            // Manual connection: the car coming into range never starts CarLife by itself.
            AppLog.i("AUTO trigger ignored: manual connection, waiting for Connect")
            if (session == null && host == null && !linkWaiting) finish()
            return
        }
        if (WirelessPrefs(this).mode == CarLifeConnectionMode.AUTO && WirelessCarLife.hasCompatibleUsb(this)) {
            Actions.scan(this, "AUTO: USB before Bluetooth wireless trigger")
            return
        }
        val unavailable = WirelessCarLife.unavailableReason(this)
        if (unavailable != null) {
            CarLifeState.status = unavailable
            failStart()
            return
        }
        cancelAutoOff()
        autoMode = true
        autoStarted = true
        if (session != null) {
            WLog.ev(WLog.TRIGGER, "auto-mark", "why" to "session", "kind" to session?.transportKind)
            return
        }
        if (wifiBMode && linkWaiting) {
            // ACL burst: waiting is already running. Without RFCOMM and a group, restart the probe - the HU opens SPP
            // on fresh listeners (h211)
            val restart = btProbe.idle()
            WLog.ev(WLog.TRIGGER, "auto-mark", "why" to "waiting", "btRestart" to restart)
            stayAwakeForTheCar()
            if (restart) btProbe.restart("ACL restored")
            return
        }
        hintShown = false
        wifiBMode = true
        stopRequested = false
        carLinkAnew()
        beginWait()
        startWifiB()
        btProbe.start()
        WLog.ev(WLog.TRIGGER, "auto-start")
    }

    /**
     * ACL_DISCONNECTED of the selected car: not stopped immediately (HU ACL bursts), but after [AUTO_OFF_DEBOUNCE_MS].
     */
    private fun onCarAutoOff() {
        if (session == null && host == null && !linkWaiting && !wifiBMode) {
            // the service was started from scratch only for the debounce (process killed, receiver reached an empty
            // service): nothing to stop
            autoMode = false
            finish()
            return
        }
        autoOffRound++
        autoOff.arm()
        main.removeCallbacks(autoOffTick)
        main.postDelayed(autoOffTick, AUTO_OFF_DEBOUNCE_MS)
        WLog.ev(WLog.TRIGGER, "auto-off-armed", "ms" to AUTO_OFF_DEBOUNCE_MS)
    }

    private fun cancelAutoOff() {
        autoOffRound++
        autoOff.cancel()
        main.removeCallbacks(autoOffTick)
    }

    /**
     * A car can hold more than one link, and a phone loses the small one (LE) while music and calls go on. The wait ends only
     * when the car is not connected any more.
     */
    private fun checkAutoOff() {
        val mac = CarProfile(this).btMac ?: return applyAutoOff()
        val round = ++autoOffRound
        CarBtState.check(this, mac) { near ->
            if (round != autoOffRound) return@check
            if (near || btProbe.talksTo(mac)) WLog.ev(WLog.TRIGGER, "auto-off-kept") else applyAutoOff()
        }
    }

    /**
     * The car left over Bluetooth and no new ACL_CONNECTED came: turn auto mode off. The USB session is never touched.
     */
    private fun applyAutoOff() {
        autoMode = false
        cancelHint()
        if (session != null) {
            // a session is running (air: the HU may hold Wi-Fi longer than Bluetooth; cable - not our business);
            // waiting is not resumed after it ends
            WLog.ev(WLog.TRIGGER, "auto-off", "session" to true)
            return
        }
        if (wifiBMode && autoStarted) {
            // order matters: the mode is off before abort, so the failure branch in startTcp6 sees wifiBMode=false
            wifiBMode = false
            autoStarted = false
            CarLifeState.wireless = null
            btProbe.stop("car disconnected")
            stopCarNet(CarNetEvent.AUTO_OFF, "auto-off")
            cancelLinkWait()
            WLog.ev(WLog.TRIGGER, "auto-off", "stopped" to true)
            reachCar()
            failStart()
        } else {
            WLog.ev(WLog.TRIGGER, "auto-off", "stopped" to false)
        }
    }

    /**
     * [USB_TO_AIR_MS] after the end of a USB session: no cable (on G6S an EIO often reconnects the accessory right
     * away), the car is nearby over Bluetooth - a "trying over the air" notification and waiting, as on ACL_CONNECTED.
     */
    private fun usbToAir() {
        usbToAirPending = false
        if (!DexPrefs(this).autoConnectUsb) {
            if (session == null && host == null) finish()
            return
        }
        val fallback = WirelessConnectionPolicy.fallbackAfterUsb(WirelessPrefs(this).mode,
            WirelessCarLife.hasConfiguredCar(this), autoMode)
        if (session != null || wifiBMode || !fallback || stopRequested) {
            if (session == null && host == null && !linkWaiting && !wifiBMode) finish()
            return
        }
        if (getSystemService(UsbManager::class.java).accessoryList?.isNotEmpty() == true) {
            WLog.ev(WLog.LINK, "usb-to-air", "skip" to "cable is present")
            if (session == null && host == null) finish()
            return
        }
        WLog.ev(WLog.LINK, "usb-to-air")
        AppLog.i("service: cable disconnected, the car is nearby over Bluetooth - waiting for it over the air")
        notices.show(WaitNotice.CABLE_OUT)
        onCarAuto()
    }

    /** Clear both waiting hints (Wi-Fi and Bluetooth) and their timers. */
    private fun cancelHint() {
        main.removeCallbacks(hintTick)
        notices.cancel(WaitNotice.JOIN_WIFI)
        cancelBtHint()
    }

    private fun cancelBtHint() {
        main.removeCallbacks(btHintTick)
        notices.cancel(WaitNotice.RENEW_BLUETOOTH)
        cancelWifiOff()
        cancelBluetoothOff()
    }

    private fun cancelBluetoothOff() {
        if (!bluetoothOffShown) return
        bluetoothOffShown = false
        notices.cancel(WaitNotice.BLUETOOTH_OFF)
    }

    /**
     * Bluetooth is off during the wait. The head unit finds the phone over it, so without a word the wait would last for
     * nothing. Once it is on, the listeners are back by themselves ([CarlifeBtProbe]) and the word goes away.
     */
    private fun onPhoneBluetooth(on: Boolean) {
        if (on) {
            if (CarLifeState.wireless == getString(R.string.wl_state_bt_off)) CarLifeState.wireless = waitingText("…")
            cancelBluetoothOff()
            if (wifiBMode && !stopRequested && session == null) {
                // The head unit has its time from now on.
                stayAwakeForTheCar()
                waitSince = SystemClock.elapsedRealtime()
                main.removeCallbacks(btHintTick)
                main.postDelayed(btHintTick, BT_HINT_MS)
            }
            return
        }
        val waiting = wifiBMode && !stopRequested
        if (!com.headswap.desk.link.bt.BtListenPolicy.saysOff(waiting, session != null, CarProfile(this).connMode, CarWifi(this).isSet)) return
        CarLifeState.wireless = getString(R.string.wl_state_bt_off)
        if (autoStarted) return // The car had come by itself. It will again when Bluetooth is on.
        bluetoothOffShown = true
        notices.show(WaitNotice.BLUETOOTH_OFF)
        WLog.ev(WLog.TRIGGER, "bt-off-hint")
    }

    private fun cancelWifiOff() {
        if (!wifiOffShown) return
        wifiOffShown = false
        notices.cancel(WaitNotice.WIFI_OFF)
    }

    /**
     * Joining the HU group hit Wi-Fi being off (Android keeps P2P off, discover answers BUSY): ask to turn on Wi-Fi and
     * turn off the hotspot. Once Wi-Fi is on, the request is cleared and P2pJoin joins by itself. Tapping opens the
     * Wi-Fi panel.
     */
    private fun onP2pWifi(on: Boolean) {
        if (on) {
            if (CarLifeState.wireless == getString(R.string.wl_state_wifi_off)) CarLifeState.wireless = waitingText("…")
            cancelWifiOff()
            return
        }
        if (!wifiBMode || stopRequested || session != null) return
        wifiOffShown = true
        CarLifeState.wireless = getString(R.string.wl_state_wifi_off)
        notices.show(WaitNotice.WIFI_OFF)
        WLog.ev(WLog.TRIGGER, "wifi-off-hint")
    }

    /**
     * 30 s of waiting in auto mode with no 6/6: the HU may not be on the phone's network. Tapping opens the Wi-Fi
     * panel.
     */
    private fun showWifiHint() {
        if (!autoMode || !wifiBMode || !linkWaiting || session != null || hintShown) return
        if (wifiDirectCar) return      // Wi-Fi Direct: the phone joins the HU group itself, no need to connect Wi-Fi
        // the car network is being requested or already obtained: the user does not need to connect Wi-Fi, a hint will
        // come via onUnavailable
        if (carNetBusy) return
        hintShown = true
        notices.show(WaitNotice.JOIN_WIFI)
        WLog.ev(WLog.TRIGGER, "wifi-hint")
    }

    /**
     * 15 s of waiting and the HU has not connected to RFCOMM `carlife`: if the phone is connected to the car over
     * Bluetooth, ask to reconnect it.
     */
    private fun checkBtHint() {
        if (!wifiBMode || stopRequested || session != null || btHintShown || btAcceptsThisWait > 0 || p2pThisWait) return
        CarBtState.check(this, CarProfile(this).btMac) { carBt ->
            val mode = CarProfile(this).connMode
            val show = BtReconnectHint.shouldShow(
                waiting = wifiBMode && linkWaiting && !stopRequested,
                sessionActive = session != null,
                waitedMs = SystemClock.elapsedRealtime() - waitSince,
                acceptsThisWait = btAcceptsThisWait,
                targetInfoThisWait = p2pThisWait,
                carBtConnected = carBt,
                mode = mode,
                alreadyShown = btHintShown,
            )
            if (show && !renewBluetooth()) showBtHint(carBt, mode)
        }
    }

    /** Once in a wait NewEra does by itself what the hint asks for, and only if that does not help the person is asked. */
    private fun renewBluetooth(): Boolean {
        val mac = CarProfile(this).btMac ?: return false
        if (btRenewed) return false
        btRenewed = com.headswap.desk.link.bt.CarReach.renew(this, mac) {
            main.removeCallbacks(btHintTick)
            if (wifiBMode && !stopRequested && session == null) main.postDelayed(btHintTick, BT_HINT_MS)
        }
        return btRenewed
    }

    /** Tapping opens Bluetooth settings. */
    private fun showBtHint(carBt: Boolean, mode: CarConnMode) {
        btHintShown = true
        notices.show(WaitNotice.RENEW_BLUETOOTH)
        WLog.ev(WLog.TRIGGER, "bt-hint", "carBt" to carBt, "mode" to mode.name)
    }

    /** Invalidates both a waiting listener and a worker which has not opened its sockets yet. */
    private fun cancelLinkWait() {
        synchronized(linkLock) {
            linkEpoch++
            pendingTcp6?.abort()
            pendingTcp6 = null
        }
        linkWaiting = false
        restartingForCarNet = false
    }

    /** All wireless startup resources have the same owner and cancellation boundary. */
    private fun cancelWirelessWaiting(reason: String) {
        wifiBMode = false
        autoMode = false
        autoStarted = false
        usbToAirPending = false
        main.removeCallbacks(usbToAirTick)
        notices.cancel(WaitNotice.CABLE_OUT)
        cancelAutoOff()
        cancelHint()
        stopCarNet(CarNetEvent.STOP, reason)
        CarLifeState.wireless = null
        btProbe.stop(reason)
        cancelLinkWait()
        reachCar()
    }

    /** Opting out must cancel pending connections immediately without stopping an active USB link. */
    private fun onWirelessDisabled() {
        AppLog.i("WIRELESS disabled: cancelling wireless output and startup", false)
        if (session?.transportKind.let { it == TransportCaps.TCP6.kind || it == CarLinkKind.WIFI }) {
            command(Intent(this, BridgeService::class.java).setAction(ACTION_STOP))
        } else {
            cancelWirelessWaiting("wireless connection is off")
            // A warm desktop, if any, retains its existing grace period and teardown ACK.
            if (session == null && host == null) finish()
        }
    }

    private fun startTcp6(kind: String, bind: String, waitMs: Long, beacon: HotspotBeacon?) {
        if (linkWaiting) {
            AppLog.i("service: $kind: already waiting for the HU, ignoring the repeated start")
            return
        }
        linkWaiting = true
        val attempt = synchronized(linkLock) { ++linkEpoch }
        sixReady = false
        WLog.begin(kind, "bind" to bind, "ACCESS_LOCAL_NETWORK" to NetProbe.localNetworkGranted(this))
        AppLog.i("service: $kind, listening on 6 ports at $bind, waiting for the HU for ${waitMs / 1000} s")
        CarLifeState.status = "$kind: waiting for head unit"
        val waitStart = SystemClock.elapsedRealtime()
        Thread({
            var hotspotPeer = false      // 6/6 was gathered not by the HU P2P group but by the beacon subnet
            val result: Any = try {
                val peerOk: (java.net.InetAddress) -> Boolean =
                    if (beacon == null) { _ -> true } else { a -> beacon.current.any { it.contains(a) } || btProbe.ownsPeer(a) }
                val l = openPorts(attempt, bind, peerOk, waitStart, waitMs, beacon)
                l.await(waitMs - (SystemClock.elapsedRealtime() - waitStart), "$kind $bind").also { hotspotPeer = beacon != null && l.peerAddress?.let { !btProbe.ownsPeer(it) } == true }
            } catch (e: Exception) {
                e
            } finally {
                synchronized(linkLock) { if (attempt == linkEpoch) pendingTcp6 = null }
            }
            beacon?.stop(if (result is CarTransport) "6/6" else "no head unit")
            main.post {
                if (attempt != linkEpoch || stopRequested) {
                    if (result is CarTransport) result.close()
                    return@post
                }
                linkWaiting = false
                val restarting = restartingForCarNet
                restartingForCarNet = false
                when {
                    result is CarTransport && !WirelessConnectionPolicy.acceptAttempt(attempt, linkEpoch, stopRequested, session != null) -> result.close()
                    result is CarTransport -> {
                        sixReady = true
                        // connection without Wi-Fi Direct: this car does not need P2P (if TARGET_INFO came in this
                        // wait, the mode is left alone)
                        if (hotspotPeer && !p2pThisWait) CarProfile(this).connMode = CarConnMode.HOTSPOT
                        // 6/6 came from the car network (the beacon went only there): from now on request it right
                        // away, without CAR_NET_DELAY_MS
                        if (hotspotPeer && carNetImpl?.current != null) CarWifi(this).let { w ->
                            if (w.isSet && !w.proven) {
                                w.markProven()
                                WLog.ev(WLog.LINK, "car-net-proven")
                            }
                        }
                        if (beacon != null) {
                            cancelHint()      // 6/6: the Wi-Fi hint is no longer needed
                            CarLifeState.wireless = getString(R.string.wl_state_connected)
                        }
                        startSession(result)
                    }
                    // abort for a new beacon on the car network: not giving up, mode and status untouched, wait again
                    // after a pause
                    restarting && beacon != null && wifiBMode && !stopRequested && session == null -> {
                        main.postDelayed({
                            if (wifiBMode && !stopRequested && session == null && !linkWaiting) startWifiB()
                        }, WIFI_B_REARM_MS)
                    }
                    else -> {
                        val msg = (result as Exception).message
                        if (result !is LinkSetupException) AppLog.e(kind, result)
                        AppLog.i("service: $msg")
                        // auto mode: the car is nearby over Bluetooth, a timeout is not giving up but a new waiting
                        // round. An early failure does not land here: otherwise it would loop every 1.5 s
                        val end = WaitRoundPolicy.end(autoMode, result is PortTakenException,
                            SystemClock.elapsedRealtime() - waitStart, waitMs)
                        if (beacon != null && wifiBMode && !stopRequested && session == null && end == WaitRoundPolicy.End.NEXT_ROUND) {
                            WLog.ev(WLog.LINK, "rearm", "after" to "timeout-auto")
                            main.postDelayed({
                                if (wifiBMode && autoMode && !stopRequested && session == null && !linkWaiting) startWifiB()
                            }, WIFI_B_REARM_MS)
                            return@post
                        }
                        if (beacon != null && wifiBMode) {
                            wifiBMode = false
                            autoStarted = false
                            cancelHint()
                            stopCarNet(CarNetEvent.AUTO_OFF, "gave-up")      // waiting is over: the car network is no longer needed
                            btProbe.stop("wait ended: $end")
                            lookForCarLink()
                            CarLifeState.wireless = when (end) {
                                WaitRoundPolicy.End.PORTS_TAKEN -> getString(R.string.wl_state_ports_taken)
                                WaitRoundPolicy.End.FAILED -> getString(R.string.wl_state_failed)
                                else -> getString(R.string.wl_state_gave_up, (WIFI_B_WAIT_MS / 60_000).toString())
                            }
                        }
                        // waiting cancelled by the cable: the status already belongs to the USB session, do not
                        // overwrite it
                        if (session == null) CarLifeState.status =
                            if (end == WaitRoundPolicy.End.PORTS_TAKEN) getString(R.string.wl_ports_taken) else msg ?: "$kind: error"
                        failStart()
                    }
                }
            }
        }, "link-$kind").start()
    }

    /** Worker thread. Another CarLife app may hold the ports for a moment: they are asked for again, [WaitRoundPolicy]. */
    private fun openPorts(attempt: Long, bind: String, peerOk: (java.net.InetAddress) -> Boolean, waitStart: Long, waitMs: Long,
        beacon: HotspotBeacon?): Tcp6Listener {
        var tries = 0
        while (true) {
            try {
                return synchronized(linkLock) {
                    if (attempt != linkEpoch) throw LinkSetupException("connection cancelled")
                    Tcp6Listener(java.net.InetAddress.getByName(bind), peerOk = peerOk).open().also {
                        pendingTcp6 = it
                        beacon?.start()
                    }
                }
            } catch (taken: PortTakenException) {
                val pause = WaitRoundPolicy.portsAgainMs(tries++, autoMode, SystemClock.elapsedRealtime() - waitStart, waitMs) ?: throw taken
                WLog.ev(WLog.LINK, "ports-taken", "n" to tries, "againMs" to pause)
                main.post {
                    if (attempt == linkEpoch && wifiBMode && !stopRequested && session == null)
                        CarLifeState.wireless = getString(R.string.wl_state_ports_taken)
                }
                Thread.sleep(pause)
            }
        }
    }

    private fun startSession(transport: CarTransport) =
        startSession(transport.caps.kind, transport.label, abort = { transport.close() }) { core, cfg, lost, closed ->
            var created: HeadUnitSession? = null
            CarLifeSession(transport, cfg, core, PhoneThermal(this), PhoneCalls(this),
                brandArtwork = BrandArtwork.bitmap(resources),
                onNavigationInterestChanged = { main.post {
                    if (!stopRequested && session === created) clusterNavigation?.subscriptionChanged()
                } },
                onDesktopOutputLost = lost,
                onHeadUnit = { channel ->
                    val prefs = AaPrefs(this)
                    prefs.cars = prefs.cars.connected(channel)
                    prefs.lastHeadUnit = HeadUnitId(channel, System.currentTimeMillis())
                },
                onScreen = { channel, screen -> AaPrefs(this).let { it.screens = it.screens.with(channel, screen) } },
                onClosed = closed).also { created = it }
        }

    /** CarLink (ICCOA): only the head-unit side differs, the desktop and its lifecycle are shared. */
    private fun startCarLink(request: CarLinkRequest) {
        val prefs = DexPrefs(this)
        if (!prefs.useDesktopService) { // The legacy desktop has a fixed size; the screen refuses this earlier.
            CarLifeState.status = "This head unit needs activation by computer or Shizuku"
            failStart()
            return
        }
        // Whether the car came by itself outlives the wait: then it also ends when the car is gone.
        val (auto, started) = autoMode to autoStarted
        cancelWirelessWaiting("CarLink")
        autoMode = auto
        autoStarted = started
        carLinkRequest = request
        val selection = prefs.desktopVideoSelection()
        startSession(request.kind, request.label, abort = {}) { core, cfg, lost, closed ->
            CarLinkSession(request.kind, request.label, request.endpoint, core, selection::densityFor, cfg.desktopBitrateBps,
                { carLinkHasPicture(request) }, PhoneThermal(this), BrandArtwork.bitmap(resources),
                onDesktopOutputLost = lost, onClosed = closed)
        }
    }

    /** [abort] releases what the caller opened when no session is created from it. */
    private fun startSession(kind: String, label: String, abort: () -> Unit,
        create: (AaBridgeCore, SessionConfig, lost: (HeadUnitSession, Boolean) -> Unit, closed: (String) -> Unit) -> HeadUnitSession) {
        if (!Actions.mayStart(this)) {
            abort()
            CarLifeState.status = if (DriveReserve.allowed(this)) "Tap Connect to start" else DriveReserve.EMPTY
            cancelWirelessWaiting("manual connection required")
            failStart()
            return
        }
        lastSessionWasUsb = overCable(kind)
        physicalUsbDetached = false
        main.removeCallbacks(usbToAirTick)
        usbToAirPending = false
        notices.cancel(WaitNotice.CABLE_OUT)
        main.removeCallbacks(carNetTick)      // a session is running: no new car network requests (the request itself is kept, CarNetEvent.SESSION_START)
        cancelBtHint()
        CarLifeState.wirelessSession = kind == TransportCaps.TCP6.kind || kind == CarLinkKind.WIFI
        CarLifeState.carLink = CarLinkKind.owns(kind)
        if (kind != TransportCaps.TCP6.kind) WLog.begin(kind)

        val aaPrefs = AaPrefs(this)
        com.headswap.desk.aa.EqLive.settings = aaPrefs.eq // The process may have started since the user chose it.
        val dexPrefs = DexPrefs(this)
        val desktopSelection = dexPrefs.desktopVideoSelection()
        val desktopVideo = desktopSelection.takeIf { dexPrefs.useDesktopService }
        // NewEra's own picture does not need the phone's screen. A session that begins or comes back while the phone is
        // locked must not tell the car that there is nothing to see.
        val screenOn = desktopVideo != null || getSystemService(PowerManager::class.java).isInteractive
        val carLifeOutput = kind == TransportCaps.USB_AOA.kind || kind == TransportCaps.TCP6.kind
        val desktopOutput = carLifeOutput || CarLinkKind.owns(kind)
        val clusterTransport = carLifeOutput || kind == TransportCaps.TCP_DEBUG.kind
        val cfg = SessionConfig(
            screenOn, false, if (desktopVideo != null) com.headswap.desk.aa.FpsSetting.AUTO else aaPrefs.fpsSetting,
            metaMusic = clusterTransport && aaPrefs.metaMusic, metaNavi = clusterTransport && aaPrefs.metaNavi,
            metaNaviStreetNames = aaPrefs.metaNaviStreetNames,
            naviField6 = aaPrefs.naviField6, desktopVideo = desktopVideo,
            desktopBitrateBps = dexPrefs.desktopBitrateMbps * 1_000_000, screens = aaPrefs.screens,
            receiverAudio = if (desktopVideo != null && !CarLinkKind.owns(kind)) com.headswap.desk.link.ReceiverAudioCalibration(this, kind) else null,
            phoneBluetooth = { answer -> if (dexPrefs.carBluetooth) com.headswap.desk.link.bt.CarReach.phone(this, answer) },
        )
        MetaRelay.PROGRESS_UNIT = if (aaPrefs.progressSeconds) 1 else 1000

        SettingsSummary.log(this)

        // A fresh physical/transport session may retry twice; recovering a helper never resets this budget.
        cancelDesktopRecovery()
        desktopRecovery.newConnection()
        // Keep the DeX source through a short USB reconnect, using BridgeHost's existing grace lifecycle.
        var h = host
        val wantMode: VideoGeometry = desktopVideo?.initialGeometry() ?: VideoMode.R720
        val wantDensity = desktopSelection.densityFor(wantMode)
        // Cancellation and the alive check must hold the same host lock. Otherwise the
        // grace timer can retire it between isDead and the later onUsbSessionStarted call.
        if (h == null || !h.reserveSession()) {
            h = createHost(aaPrefs, wantMode, wantDensity, previous = h)
            host = h
            if (h == null) {
                // Source construction failed; do not leave a USB transport open without a video source.
                abort()
                CarLifeState.status = DexState.error ?: "bridge failed to start"
                failStart()
                return
            }
        } else {
            AppLog.i("DEX: the live source is attached to the new connection")
        }
        // Preserve CarLife pacing, repeated static frames and the established H.264 encoder.
        h.core.transcodeEnabled = true
        h.core.spliceMs = 0L
        h.core.carChoices = aaPrefs.cars
        h.core.carVolume = CarVolume(aaPrefs.carVolume) { aaPrefs.carVolume = it }
        h.core.phoneVolume = { steps ->
            val audio = getSystemService(android.media.AudioManager::class.java)
            repeat(kotlin.math.abs(steps)) { runCatching {
                audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, if (steps > 0) android.media.AudioManager.ADJUST_RAISE
                    else android.media.AudioManager.ADJUST_LOWER, 0)
            } }
        }
        // Every session renews the time limit: the service outlives a session, and an expired lock would let the phone doze.
        awake.hold(WAKE_LOCK_LIMIT_MS)
        main.removeCallbacks(wakeRenew)
        main.postDelayed(wakeRenew, WAKE_RENEW_MS)
        CarLifeState.running = true
        DriveReserve.tripStarted(this)
        com.headswap.desk.diag.ConnectionLog(this).begin()
        stopRequested = false

        val sref = arrayOfNulls<HeadUnitSession>(1)
        val s = create(h.core, cfg, { owner, hadPicture -> main.post {
            if (!stopRequested && session === owner)
                com.headswap.desk.dex.DesktopMusicPlayback.usbOutputLost(this, owner, hadPicture && DexState.running)
        } }, { reason -> main.post { onSessionClosed(sref[0]!!, reason) } })
        sref[0] = s
        session = s
        if (CarLifeState.wirelessSession) wifiAwake.hold()
        com.headswap.desk.dex.DesktopMusicPlayback.attach(applicationContext, this, s,
            desktopOutput,
            ready = { session === s && DexState.running && s.hasFreshDesktopVideo() },
            audioReady = { !desktopAudio.mediaInterrupted && (!DexPrefs(this).usbPlaybackAudio ||
                !h.core.audioViaUsb || !s.acceptsAudio || com.headswap.desk.dex.DesktopAudioState.running) })
        desktopAudio.attach(h.core, desktopOutput) {
            session === s && s.canCaptureDesktopAudio()
        }
        com.headswap.desk.dex.DelegatedPanelAccess.attachOutput(s) {
            session === s && desktopOutput && s.isWritingOutput()
        }
        powerDiagnostics?.stop()
        powerDiagnostics = if (desktopOutput) com.headswap.desk.dex.DesktopPowerDiagnostics(this).also { it.start() } else null
        phoneIdleTimer?.stop()
        phoneCurtain?.stop()
        phoneSleep?.stop()
        val ready = { !stopRequested && session === s && DexState.running && s.healthyDesktopForIdleTimer() }
        phoneIdleTimer = if (desktopOutput) {
            com.headswap.desk.dex.CarLifePhoneIdleTimer(this, sessionReady = ready,
                requestOff = { session === s && h.setPhoneScreenOff(true) }).also { it.start() }
        } else null
        phoneCurtain = if (desktopOutput) com.headswap.desk.dex.PhoneCurtain(this, ready).also { it.start() } else null
        phoneSleep = if (desktopVideo != null) com.headswap.desk.dex.PhoneSleepKeeper(this, ready,
            picture = com.headswap.desk.dex.CarPictureWatch(android.os.Handler(mainLooper), com.headswap.desk.desktop.CarPage::redraw, h.core::lookAtPicture)::ask,
            panelOn = { if (session === s) h.setPhoneScreenOff(false) }).also { it.start() } else null
        s.start()
        if (s is CarLifeSession) startClusterSources(s, cfg, clusterTransport, aaPrefs)
        if (!h.onUsbSessionStarted()) {
            s.close("desktop source exited before connecting")
            h.shutdown("source exited during connection")
            return
        }
        if (overCable(kind)) Actions.onUsbSessionStarted()
        reachCar()
    }

    private fun startClusterSources(owner: CarLifeSession, config: SessionConfig, clusterTransport: Boolean, prefs: AaPrefs) {
        stopClusterSources()
        config.receiverAudio?.let { receiver ->
            val video = runCatching { com.headswap.desk.dex.VideoPlayback(applicationContext) }
                .onFailure { AppLog.e("video playback cannot be seen", it) }.getOrNull()
            videoPlayback = video
            owner.keepPicturesForSound({ receiver.own() }, { video?.playing == true })
        }
        if (config.metaMusic) {
            clusterMedia = ClusterMediaSource(applicationContext) { value ->
                if (!stopRequested && session === owner) owner.onClusterMedia(value)
            }.also { source ->
                runCatching { source.start() }.onFailure { AppLog.e("CLUSTER: music source unavailable", it) }
            }
        }
        if (clusterTransport) {
            unobserveNavigationStreetNames = prefs.observeNavigationStreetNames { enabled ->
                if (!stopRequested && session === owner) {
                    owner.setNavigationStreetNames(enabled)
                    clusterNavigation?.streetNamesChanged()
                }
            }
            unobserveNavigationHints = prefs.observeNavigationHints { enabled ->
                if (!stopRequested && session === owner) updateNavigationHints(owner, enabled)
            }
        }
    }

    private fun updateNavigationHints(owner: CarLifeSession, enabled: Boolean) {
        owner.setNavigationHints(enabled)
        if (!enabled) {
            clusterNavigation?.close()
            clusterNavigation = null
            foregroundGuidance?.close()
            foregroundGuidance = null
        } else if (clusterNavigation == null) {
            val foreground = if (android.os.Build.VERSION.SDK_INT >= 36)
                CarLifeForegroundGuidance(applicationContext) { owner.guidanceInterest } else null
            foregroundGuidance = foreground
            val source = ClusterNavigationSource(applicationContext, { owner.guidanceInterest }, foreground?.let { it::request }) { hint ->
                if (!stopRequested && session === owner) owner.onClusterNavigation(hint)
            }
            runCatching { source.start(); clusterNavigation = source }.onFailure {
                source.close()
                foreground?.close()
                foregroundGuidance = null
                AppLog.e("CLUSTER: navigation source unavailable", it)
            }
        }
    }

    private fun stopClusterSources() {
        unobserveNavigationHints?.invoke()
        unobserveNavigationHints = null
        unobserveNavigationStreetNames?.invoke()
        unobserveNavigationStreetNames = null
        runCatching { clusterMedia?.close() }.onFailure { AppLog.e("CLUSTER: music source cleanup", it) }
        runCatching { clusterNavigation?.close() }.onFailure { AppLog.e("CLUSTER: navigation source cleanup", it) }
        foregroundGuidance?.close()
        foregroundGuidance = null
        clusterMedia = null
        clusterNavigation = null
        runCatching { videoPlayback?.close() }
        videoPlayback = null
    }

    /** DeX uses the existing CarLife video pipeline; Android Auto certificates are not involved. */
    private fun createHost(aaPrefs: AaPrefs, mode: VideoGeometry, densityOverride: Int, previous: BridgeHost?,
        recoveredCore: AaBridgeCore? = null): BridgeHost? {
        return try {
            val log = { line: String, ui: Boolean -> AppLog.i(line, ui) }
            val core = recoveredCore ?: AaBridgeCore(
                log,
                clockUs = { SystemClock.elapsedRealtimeNanos() / 1_000 },
                connectingText = "Connecting DeX…",
                waitingText = "DeX: waiting for frame…",
                disconnectedText = "DeX disconnected. Stop and reconnect.",
            )
            core.micModeProvider = { MicMode.CAR }
            core.phoneMic = null
            core.usbAudioEnabled = false
            core.mapHomeKey = true
            core.desktopInputEnabled = true
            core.touchDecimationProvider = { aaPrefs.touchDecimation }
            core.transcodeEnabled = true
            core.refDecoderFactory = { sink -> RefDecoder(sink) { AppLog.i(it, false) } }
            core.videoMode = mode
            core.densityOverride = densityOverride
            core.marginsAtBottom = false
            core.spliceMs = 0L
            core.expectFeatureConfig = false
            val ref = arrayOfNulls<BridgeHost>(1)
            val access = DexPrefs(applicationContext)
            val conn = when {
                access.useDelegated -> DelegatedDexConnector(applicationContext, core) { reason ->
                    val mapped = when (reason) {
                        DelegatedDexConnector.Failure.HELPER_UNAVAILABLE -> ShizukuDexConnector.Failure.HELPER_UNAVAILABLE
                        DelegatedDexConnector.Failure.NO_FIRST_FRAME -> ShizukuDexConnector.Failure.NO_FIRST_FRAME
                        DelegatedDexConnector.Failure.OTHER -> ShizukuDexConnector.Failure.OTHER
                    }
                    main.post { ref[0]?.let { onDesktopSourceFailed(it, mapped) } }
                }
                access.useShizuku -> ShizukuDexConnector(applicationContext, core) { reason ->
                    main.post { ref[0]?.let { onDesktopSourceFailed(it, reason) } }
                }
                else -> DexConnector(applicationContext, core) {
                    main.post { ref[0]?.let { onDesktopSourceFailed(it, ShizukuDexConnector.Failure.OTHER) } }
                }
            }
            AppLog.i("DEX: video ${mode.outW}x${mode.outH} over CarLife; USB playback audio opt-in; the CarLife microphone is not forwarded")
            val h = BridgeHost(core, conn, scheduler, log, previous = previous, onTornDown = {
                main.post {
                    ref[0]?.let(::onDesktopHostTornDown)
                }
            })
            ref[0] = h
            h
        } catch (e: Exception) {
            AppLog.e("DEX: the bridge did not start", e)
            DexState.error = "${e.javaClass.simpleName}: ${e.message}"
            null
        }
    }

    /** All recovery state belongs to the foreground service, never the setup Activity. */
    private fun canRecoverDesktop(current: HeadUnitSession, isolatedSession: Boolean): Boolean = runCatching {
        alive && !stopRequested && session === current && DexPrefs(this).useDesktopService &&
            (!isolatedSession || com.headswap.desk.dex.DesktopDisplayBackendPolicy.requiresVdm(
                android.os.Build.VERSION.SDK_INT, DexPrefs(this).desktopMode)) &&
            DesktopAccess.isReady(this) && DesktopRecoveryPolicy.phoneStateEligible(
                getSystemService(PowerManager::class.java).isInteractive,
                getSystemService(KeyguardManager::class.java).let { it.isDeviceLocked || it.isKeyguardLocked },
                isolatedSession) &&
            DesktopRecoveryPolicy.transportEligible(current.transportKind, current.outputConnected,
                usbAutoStartStopped = Actions.isUsbAutoStartStopped(),
                permittedAccessoryPresent = current.transportKind == TransportCaps.USB_AOA.kind &&
                    getSystemService(UsbManager::class.java).let { usb ->
                        usb.accessoryList.orEmpty().any { Actions.isCarLife(it) && usb.hasPermission(it) }
                    })
    }.getOrDefault(false)

    private fun onDesktopSourceFailed(owner: BridgeHost, reason: ShizukuDexConnector.Failure) {
        if (host !== owner) {
            // A reconnect may already have replaced the terminal host before this callback.
            // Complete ONLY the old host's latch, which its successor may still be awaiting.
            owner.shutdown("stopping previous source")
            return
        }
        val current = session
        val isolatedSession = desktopRecovery.observeIsolation(owner.canRecoverWhilePhoneLocked)
        val attempt = desktopRecovery.begin(reason != ShizukuDexConnector.Failure.OTHER &&
            current != null && canRecoverDesktop(current, isolatedSession), SystemClock.elapsedRealtime(),
            // A desktop that never drew a frame has not worked, however long it took to find out.
            renew = reason == ShizukuDexConnector.Failure.HELPER_UNAVAILABLE)
        if (attempt != null && current != null) {
            pendingDesktopRecovery = Recovery(attempt, current, owner, isolatedSession)
            AppLog.i("DESKTOP recovery planned attempt=${attempt.number}/2; server ready, keep CarLife transport", false)
        }
        // TerminalSource prevents grace reuse even before this main-looper callback arrives.
        owner.shutdown("desktop source exited")
    }

    private fun onDesktopHostTornDown(owner: BridgeHost) {
        // Its latch is already acknowledged by BridgeHost; a predecessor cannot stop
        // the service or change recovery after a newer source became the owner.
        if (host !== owner) return
        host = null
        AppLog.i("DEX: the source is closed")
        val recovery = pendingDesktopRecovery
        if (recovery != null && recovery.owner === owner && desktopRecovery.isCurrent(recovery.attempt)) {
            // The callback acknowledges BOTH privileged producer closure and encoder/Surface disposal.
            DexState.error = null
            DexState.status = "Restoring desktop (${recovery.attempt.number}/2)…"
            main.postDelayed({ recoverDesktop(recovery) }, recovery.attempt.delayMs)
        }
        if (session == null && host == null && !linkWaiting && !wifiBMode && !usbToAirPending) finish()
    }

    private fun recoverDesktop(recovery: Recovery) {
        if (pendingDesktopRecovery !== recovery || !desktopRecovery.consume(recovery.attempt)) return
        pendingDesktopRecovery = null
        if (host != null || session !== recovery.session || !recovery.owner.isTornDown) return
        // Stop, detach and revoked access cancel even isolated recovery. Phone lock does not.
        if (!canRecoverDesktop(recovery.session, recovery.isolatedSession)) {
            DexState.error = "Recovery stopped. Check the connection to the head unit and desktop access" +
                if (recovery.isolatedSession) "" else "; the phone must be unlocked"
            AppLog.i("DESKTOP recovery cancelled: current session/access no longer eligible", false)
            return
        }
        val core = recovery.owner.core
        if (!core.rearmDesktopSurfaceAfterStop()) {
            DexState.error = "The previous screen has not been released yet; automatic start cancelled"
            return
        }
        val replacement = createHost(AaPrefs(this), core.videoMode, core.densityOverride,
            previous = recovery.owner, recoveredCore = core) ?: return
        host = replacement
        AppLog.i("DESKTOP recovery bind attempt=${recovery.attempt.number}/2; fresh producer and encoder generation", false)
        replacement.onUsbSessionStarted()
    }

    private fun cancelDesktopRecovery() {
        pendingDesktopRecovery = null
        desktopRecovery.cancel()
    }

    private fun startForegroundTyped(n: Notification) {
        // This fork does not capture phone or car microphone audio.
        startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    }

    /** Start failed: if the AA host is alive (grace running), the service is not stopped, otherwise finish. */
    private fun failStart() {
        Actions.onUsbStartFailed(CarLifeState.status)
        if (linkWaiting) return      // waiting for the car over the air: the service is needed
        val h = host
        if (h != null && !h.isDead) return
        if (h == null) finish()
    }

    /** One session can outlast the time limit of its wake lock: a long drive must not end with a phone that dozes. */
    private val wakeRenew = object : Runnable {
        override fun run() {
            if (session == null || stopRequested) return
            awake.hold(WAKE_LOCK_LIMIT_MS)
            main.postDelayed(this, WAKE_RENEW_MS)
        }
    }

    /** The head unit is still on the cable after a loss. Every gate of a new connection applies again. */
    private val usbAgain = Runnable {
        if (alive && !stopRequested && session == null) Actions.scan(this, "session lost, the cable is still there")
    }

    private fun onSessionClosed(s: HeadUnitSession, reason: String) {
        AppLog.i("service: session ended ($reason)")
        if (session !== s) return
        stopClusterSources()
        if (!stopRequested && overCable(s.transportKind)) {
            observePhysicalUsbDetach("USB session closed and accessory absent")
        }
        powerDiagnostics?.stop()
        powerDiagnostics = null
        phoneIdleTimer?.stop()
        phoneIdleTimer = null
        phoneCurtain?.stop()
        phoneCurtain = null
        phoneSleep?.stop()
        phoneSleep = null
        com.headswap.desk.dex.DelegatedPanelAccess.detachOutput(s)
        desktopAudio.detach()
        com.headswap.desk.dex.DesktopMusicPlayback.linkClosed(s)
        cancelDesktopRecovery()
        session = null
        wifiAwake.release()
        CarLifeState.running = false
        DriveReserve.tripEnded(this)
        com.headswap.desk.diag.ConnectionLog(this).end(s.connectionRecord?.let {
            if (stopRequested) it.copy(lost = false, endReason = null) else it
        })
        Actions.clearManualConnectionRequest()
        val end = (s as? CarLinkSession)?.end?.takeIf { !stopRequested }
        val carLink = carLinkRequest.also { carLinkRequest = null }?.takeIf { s is CarLinkSession }
        main.removeCallbacks(rememberCarBluetooth)
        carLink?.size?.ended(end, s.connectionRecord?.picture == true, s.connectionRecord?.seconds ?: 0)
        if (end?.reason?.let(CarLinkRetry::asksPin) == true) {
            if (overCable(s.transportKind)) CarLinkPairing.rememberUsb(this, false)
            else carLink?.let { request -> KnownHeadUnits(this).change(request.unit) { it.copy(paired = false) } }
        }
        when {
            s.transportKind == CarLinkKind.WIFI -> {
                CarLinkState.note = end?.text
                Actions.onUsbSessionClosed()
                if (usbHandoffFrom !== s) carLink?.let { waitAgainForCarLink(it, end) }
            }
            overCable(s.transportKind) -> {
                // A head unit that stopped reading is still on the cable, and Android announces a cable only once.
                val again = Actions.onUsbSessionClosed(end) || !stopRequested && StreamTransport.STALL_REASON in reason
                if (again) main.postDelayed(usbAgain, USB_AGAIN_MS)
            }
        }
        markCarSeen()
        CarLifeState.wirelessSession = false
        CarLifeState.carLink = false
        // Awake long enough for a car that comes right back, then a service that only waits lets the phone sleep.
        awake.endIn(WIFI_B_WAIT_MS)
        if (wifiBMode && autoStarted && !autoMode && !stopRequested) {
            // the car left over Bluetooth during a wireless session (the HU held Wi-Fi): do not start waiting again
            wifiBMode = false
            autoStarted = false
            CarLifeState.wireless = null
            btProbe.stop("car disconnected")
            stopCarNet(CarNetEvent.AUTO_OFF, "auto-off")
            WLog.ev(WLog.TRIGGER, "auto-off", "after" to "session")
        }
        if (!wifiBMode && !stopRequested && BuildConfig.WIRELESS_BETA && s.transportKind == TransportCaps.USB_AOA.kind &&
            WirelessConnectionPolicy.fallbackAfterUsb(WirelessPrefs(this).mode, WirelessCarLife.hasConfiguredCar(this), autoMode)) {
            // the cable was pulled while the car is nearby over Bluetooth: no new ACL will come, start waiting over the
            // air ourselves (h214)
            usbToAirPending = true
            main.removeCallbacks(usbToAirTick)
            main.postDelayed(usbToAirTick, USB_TO_AIR_MS)
            WLog.ev(WLog.LINK, "usb-to-air-armed", "ms" to USB_TO_AIR_MS)
        }
        com.headswap.desk.link.bt.CarReachState.forget()
        reachCar()
        val h = host
        if (h == null) {
            if (((!wifiBMode && !usbToAirPending) || stopRequested) && usbHandoffFrom !== s) finish()
        } else {
            // The user chose to retain the existing 8-second desktop grace on physical detach.
            // Only explicit Stop tears it down immediately; reconnect can reuse the warm host.
            h.onUsbSessionClosed(immediate = stopRequested)
            if (!stopRequested && overCable(s.transportKind)) {
                // Some firmware updates accessoryList shortly after reporting the read error.
                for (delay in longArrayOf(250, 1000)) main.postDelayed({
                    if (!stopRequested && session == null && host === h) observePhysicalUsbDetach("post-close USB absence check")
                }, delay)
            }
        }
        if (usbHandoffFrom === s) {
            usbHandoffFrom = null
            if (!stopRequested && WirelessPrefs(this).mode == CarLifeConnectionMode.AUTO) {
                if (WirelessCarLife.hasCompatibleUsb(this)) command(Intent(this, BridgeService::class.java))
                else if (WirelessCarLife.unavailableReason(this) == null) command(Intent(this, BridgeService::class.java).setAction(ACTION_WIFI_B))
                else failStart()
            } else failStart()
            return
        }
        if (!DexPrefs(this).autoConnectUsb && wifiBMode && !stopRequested) {
            cancelWirelessWaiting("automatic connection unavailable")
            if (host == null) finish()
        }
        if (wifiBMode && !stopRequested) {
            // wireless: the HU left (Wi-Fi drop, car turned off) - beacon and waiting again, AA still warm (grace)
            CarLifeState.wireless = getString(R.string.wl_state_lost)
            WLog.ev(WLog.LINK, "rearm", "after" to reason)
            main.postDelayed({
                if (wifiBMode && !stopRequested && session == null && !linkWaiting) startWifiB()
            }, WIFI_B_REARM_MS)
        }
    }

    private fun finish() {
        val stopped = serviceStarts.finish(::stopSelfResult) {
            cancelDesktopRecovery()
            stopCarNet(CarNetEvent.STOP, "finish")
            CarLifeState.running = false
            awake.release()
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        if (!stopped) AppLog.i("service: stop postponed, Android accepted a newer start", false)
    }

    override fun onDestroy() {
        autoOffRound++
        unobserveWirelessEnabled?.invoke()
        unobserveWirelessEnabled = null
        try {
            unregisterReceiver(detachReceiver)
        } catch (_: Exception) {
        }
        stopRequested = true
        notificationShade?.close()
        notificationShade = null
        stopClusterSources()
        cancelDesktopRecovery()
        alive = false
        // The car came before NewEra was active, or the access ended on the way. Now there is time for it.
        com.headswap.desk.dex.Reactivation.afterCar(applicationContext)
        Actions.clearManualConnectionRequest()
        autoMode = false
        cancelAutoOff()
        cancelHint()
        stopCarNet(CarNetEvent.DESTROY, "destroy")
        cancelLinkWait()
        btProbe.stop("service destroyed")
        carReach.stop()
        carLinkSearch.stop()
        powerDiagnostics?.stop()
        powerDiagnostics = null
        phoneIdleTimer?.stop()
        phoneIdleTimer = null
        phoneCurtain?.stop()
        phoneCurtain = null
        phoneSleep?.stop()
        phoneSleep = null
        audioDiag.stop()
        com.headswap.desk.dex.DelegatedPanelAccess.restoreAll()
        desktopAudio.close()
        com.headswap.desk.dex.DesktopMusicPlayback.serviceDestroyed(this, physicalUsbDetached)
        session?.close("service destroyed")
        host?.shutdown("service destroyed")
        // Android can destroy the service without finish(): nothing of this instance may outlive it.
        main.removeCallbacks(usbToAirTick)
        main.removeCallbacks(usbAgain)
        main.removeCallbacks(wakeRenew)
        scheduler.shutdown()
        awake.release()
        wifiAwake.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.headswap.desk.STOP"
        const val ACTION_PHONE_SCREEN_OFF = "com.headswap.desk.PHONE_SCREEN_OFF"
        const val ACTION_PHONE_SCREEN_ON = "com.headswap.desk.PHONE_SCREEN_ON"
        const val ACTION_DESKTOP_HOME = "com.headswap.desk.DESKTOP_HOME"
        /** Wireless (beta): wait for the car over Wi-Fi, branch B (phone hotspot + beacon). */
        const val ACTION_WIFI_B = "com.headswap.desk.WIFI_B"
        /** The chosen car connected over Bluetooth (ACL_CONNECTED): wait over Wi-Fi while it is nearby. */
        const val ACTION_WIFI_B_AUTO = "com.headswap.desk.WIFI_B_AUTO"
        /** The car disconnected over Bluetooth (ACL_DISCONNECTED): stop waiting after a debounce. */
        const val ACTION_WIFI_B_AUTO_OFF = "com.headswap.desk.WIFI_B_AUTO_OFF"
        /** The connection waiting in CarLinkLauncher. */
        const val ACTION_CARLINK = "com.headswap.desk.CARLINK"
        private const val CHANNEL = "bridge"
        /** A drive longer than this without a reconnection is unlikely; the limit stops a leaked lock from draining the phone. */
        private const val WAKE_LOCK_LIMIT_MS = 4 * 60 * 60 * 1000L
        private const val WAKE_RENEW_MS = 60 * 60 * 1000L
        private const val NOTIF_ID = 1
        /** Pause after the end of a USB session before waiting over the air: time to see the accessory reconnect. */
        private const val USB_TO_AIR_MS = 3_000L

        /**
         * Service created and not destroyed (single process): the ACL receiver has no reason to wake an empty service
         * for a debounce.
         */
        @Volatile var alive = false
            private set
        /** debug tcp6: how long to wait for all 6 HU sockets. */
        private const val TCP6_WAIT_MS = 60_000L
        /**
         * Branch B: how long to beacon and wait for the HU (the user turns on the hotspot and opens CarLife on the HU).
         */
        private const val WIFI_B_WAIT_MS = 10 * 60_000L
        /** Pause before a new wait after a wireless session drop. */
        private const val WIFI_B_REARM_MS = 1_500L
        private const val USB_AGAIN_MS = 1_500L
        /** NewEra also brings the Bluetooth of the car back during a connection, which takes a moment. */
        private val CAR_BLUETOOTH_MS = longArrayOf(15_000L, 60_000L, 180_000L)
        /** Auto mode: how long to wait for a new ACL_CONNECTED after ACL_DISCONNECTED before stopping the wait. */
        private const val AUTO_OFF_DEBOUNCE_MS = 10_000L
        /** Auto mode: after how much waiting without 6/6 to show the Wi-Fi hint. */
        private const val AUTO_HINT_MS = 30_000L
    }
}
