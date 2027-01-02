package com.headswap.desk.dex

import com.headswap.desk.ui.drawBehindBars
import com.headswap.desk.link.bt.BluetoothSwitch
import com.headswap.desk.link.bt.BtDevices
import com.headswap.desk.link.bt.BtKind
import com.headswap.desk.link.bt.CarCallPolicy
import com.headswap.desk.link.bt.CarCalls
import com.headswap.desk.link.bt.CarReach
import com.headswap.desk.link.bt.CarReachState
import com.headswap.desk.link.ReceiverAudioCalibration
import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.headswap.desk.AppLocale
import com.headswap.desk.AppLog
import com.headswap.desk.BuildConfig
import com.headswap.desk.R
import com.headswap.desk.BridgeService
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.aa.DesktopEncoderSupport
import com.headswap.desk.link.LivePicture
import com.headswap.desk.aa.DesktopGeometryPolicy
import com.headswap.desk.aa.DesktopResolution
import com.headswap.desk.aa.InterfaceSize
import com.headswap.desk.aa.PictureQuality
import com.headswap.desk.CarLifeState
import com.headswap.desk.OldData
import com.headswap.desk.reserve.DriveReserve
import com.headswap.desk.component.DesktopComponentEntry
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.MainActivity
import com.headswap.desk.ui.Actions
import com.headswap.desk.link.car.CarLifeConnectionMode
import com.headswap.desk.link.car.WirelessPrefs
import com.headswap.desk.link.car.WirelessCarLife
import com.headswap.desk.link.car.WirelessConnectionPolicy
import com.headswap.desk.link.car.WirelessSetupActivity
import com.headswap.desk.link.carlink.CarLinkLauncher
import com.headswap.desk.link.carlink.CarLinkPairing
import com.headswap.desk.link.carlink.CarLinkState
import com.headswap.desk.link.carlink.HeadUnitPin
import com.headswap.desk.link.carlink.NearbyHeadUnits
import carlinkpro.wireless.WirelessTarget
import com.headswap.desk.ui.LogShare
import com.headswap.desk.voice.VoiceEar
import com.headswap.desk.voice.VoiceLanguage
import com.headswap.desk.voice.VoiceMicrophone
import com.newera.launcher.ui.Sheet
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import rikka.shizuku.Shizuku

/** USB desktop setup; local ADB activation is a separate, explicit action. */
open class DexSetupActivity : Activity() {
    private lateinit var prefs: DexPrefs
    private val clusterPrefs by lazy { AaPrefs(this) }
    private lateinit var homeStatus: DesktopSetupViews.Status
    /** What the connection or the activation has to say; null while there is nothing but the usual next step. */
    private var stateMessage: PhoneHomeStatusPolicy.Message? = null
    /** Why the last activation did not work. It stays on the home page until the next one. */
    private var activationProblem: PhoneHomeStatusPolicy.Message? = null
    private lateinit var statusLogButton: Button
    private lateinit var notices: DesktopSetupViews.Card
    private lateinit var setupNotice: DesktopSetupViews.Row
    private lateinit var grantsNotice: DesktopSetupViews.Row
    private lateinit var settingsButton: android.widget.ImageButton
    private val settingsTrip by lazy { SettingsTrip(this, ::activationFacts) { renderAccessControls(); beginPhoneActivation() } }
    /** Asked once per visit; after a refusal the code can be typed in the app. */
    private var notificationsAsked = false
    private var notificationsAskedAgain = false
    private val grantSheet by lazy { GrantSheet(this, ui) { refreshGrants(); renderAccessControls() } }
    private lateinit var voiceRow: DesktopSetupViews.Row
    private lateinit var microphoneRow: DesktopSetupViews.Row
    /** On the home page: whether a call is heard in the car. One tap leads to what is missing. */
    private lateinit var carCalls: DesktopSetupViews.Card
    private lateinit var carCallsRow: DesktopSetupViews.Row
    private lateinit var callsStatus: DesktopSetupViews.Status
    private lateinit var callsBluetoothRow: DesktopSetupViews.Row
    private lateinit var callsConnect: android.widget.Button
    private lateinit var callsAnew: android.widget.Button
    private lateinit var myCarRow: DesktopSetupViews.Row
    private lateinit var carBluetoothRow: DesktopSetupViews.Toggle
    private var unwatchCarReach: (() -> Unit)? = null
    /** Asking Android for the paired devices on every drawing of the page would slow it down. */
    private var carsNow = CarsNow()
    private var carsNowAt = 0L
    private lateinit var callsRow: DesktopSetupViews.Row
    private lateinit var callsToCarRow: DesktopSetupViews.Row
    private val calls: CarCalls by lazy { CarCalls(this, paired = ::carPaired) { renderCarCalls() } }
    /** Read when the page is entered and after a change: Android has to be asked for each of them. */
    private var missingGrants: List<PhoneGrantPolicy.Grant> = emptyList()
    private var grantsWerePossible = false
    private lateinit var allowEverything: DesktopSetupViews.Card
    private lateinit var allowEverythingRow: DesktopSetupViews.Row
    private lateinit var activationSteps: ActivationSteps
    private lateinit var activationFailure: LinearLayout
    private lateinit var newCodeButton: Button
    private lateinit var updateNotice: DesktopSetupViews.Row
    private lateinit var connectionCard: DesktopSetupViews.Card
    private lateinit var activationHowTo: DesktopSetupViews.Card
    private var finishShown: Boolean? = null
    private var connectFill = 0
    private lateinit var connectionModeChoice: DesktopSetupViews.Row
    private lateinit var wirelessSetupButton: DesktopSetupViews.Row
    private lateinit var forgetPairingButton: DesktopSetupViews.Row

    /** The PIN question, asked by itself when the head unit needs it. */
    private enum class PinFor { CABLE, WIRELESS }
    private var pinDialog: Sheet? = null
    private var pinFor: PinFor? = null
    /** Answered with Cancel: not asked again until Connect or a new cable. */
    private var pinDeclined = false
    private val nearby by lazy { NearbyHeadUnits(this, ::offerNearby) }
    private var nearbyUnits: List<WirelessTarget> = emptyList()
    private val offerNearbyNow = Runnable { chooseNearby() }
    private var pairingPermissionAction: (() -> Unit)? = null
    private var setupRemaining = false
    private lateinit var activationStatus: DesktopSetupViews.Status
    private var homeAction = PhoneHomeActionPolicy.Action.ACTIVATE
    private lateinit var setupDoneButton: Button
    private var setupRequested = false
    private var phoneReplyAttempt: String? = null
    private lateinit var connectButton: Button
    private lateinit var phoneActivationSection: LinearLayout
    private lateinit var computerActivationSection: LinearLayout
    private lateinit var computerActivationInstructions: TextView
    private lateinit var phoneActivationButton: Button
    private lateinit var offlineRestoration: DesktopSetupViews.Row
    private lateinit var cancelPhoneActivationButton: Button
    private lateinit var phonePairSection: LinearLayout
    private lateinit var phonePairCode: EditText
    private lateinit var phoneActivationHint: TextView
    private lateinit var activationRepairSection: LinearLayout
    private lateinit var activationRepairHint: TextView
    private lateinit var activationRepairButton: Button
    private var phoneLaunchCommitted = false
    private var endingComputerAccess = false
    private var restoringDebugMode = false
    private var phoneStatusSeen = ""
    private var connectionButtonState = DesktopConnectionButtonPolicy.State.IDLE
    private lateinit var phoneScreenButton: Button
    private lateinit var phoneScreenHint: TextView
    private lateinit var phoneCurtainButton: Button
    private lateinit var idleModeChoice: DesktopSetupViews.Row
    private lateinit var idleTimeoutChoice: DesktopSetupViews.Row
    private lateinit var overlayRow: DesktopSetupViews.Row
    private lateinit var clusterPage: ClusterPage
    private lateinit var yourCarPage: YourCarPage
    private lateinit var updatesPage: UpdatesPage
    private lateinit var helpPage: HelpPage
    private val phoneIdle by lazy {
        PhoneScreenIdleController(this,
            isEnabled = { when (prefs.phoneIdleMode) {
                PhoneIdleMode.CURTAIN -> prefs.desktopPanelControl
                PhoneIdleMode.PANEL -> !CarLifePhoneIdleTimer.ownsPhysicalTimer && prefs.desktopPanelControl &&
                    (prefs.useShizuku || prefs.useDelegated && DelegatedPanelAccess.hasPermission(this))
                PhoneIdleMode.DISABLED -> false
            } },
            isConnected = { prefs.useDesktopService && !stopped && desktopIdleSessionReady() },
            prefersPhysicalOff = { prefs.phoneIdleMode == PhoneIdleMode.PANEL },
            requestPhysicalOff = {
                prefs.phoneIdleMode == PhoneIdleMode.PANEL && prefs.desktopPanelControl && desktopIdleSessionReady() &&
                    (prefs.useShizuku || prefs.useDelegated && DelegatedPanelAccess.isAvailable(this)) && runCatching {
                    startService(Intent(this, BridgeService::class.java).setAction(BridgeService.ACTION_PHONE_SCREEN_OFF)) != null
                }.getOrDefault(false)
            },
            panelBusy = { DexState.phoneScreenBusy }, panelOff = { DexState.phoneScreenOff })
    }
    private lateinit var desktopChoice: DesktopSetupViews.ScreenRow
    private lateinit var launcherSettingsButton: DesktopSetupViews.Row
    private lateinit var carScreenCard: DesktopSetupViews.Card
    private lateinit var carScreenNote: TextView
    private var selectedPanel: DesktopComponentEntry? = null
    private val profilePackageChange = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.data?.schemeSpecificPart == selectedPanel?.packageName) {
                selectedPanel = DesktopComponents.selected(this@DexSetupActivity)
                renderAccessControls()
            }
        }
    }
    private val desktopProfileName: String get() = selectedPanel?.takeIf { prefs.desktopMode == DesktopModePolicy.ANDROID_DESKTOP }
        ?.let(DesktopProfilePicker::name) ?: DesktopModePolicy.label(prefs.desktopMode)
    private val desktopName: String get() = if (prefs.useDesktopService) desktopProfileName else "DeX"
    private lateinit var setup: LinearLayout
    private lateinit var shizukuSetup: LinearLayout
    private lateinit var shizukuHelp: TextView
    private lateinit var wizardComputerAction: Button
    private lateinit var shizukuGrantButton: Button
    private lateinit var shizukuManagerButton: Button
    private val ui by lazy { DesktopSetupViews(this) { accessLock().why } }
    private lateinit var autoConnectRow: DesktopSetupViews.Toggle
    private var autoConnectReverting = false

    private fun renderAutoConnect() {
        setAutoConnectSwitch(prefs.autoConnectUsb)
        autoConnectRow.setEnabled(!accessChoiceLocked())
        autoConnectRow.summary(if (prefs.autoConnectUsb) "Starts as soon as the cable is plugged in" else "Starts only when you tap Connect")
    }

    private fun applyAutoConnectSetting(on: Boolean) {
        prefs.autoConnectUsb = on
        setAutoConnectSwitch(on)
        Actions.observeUsbConnection(this)
        renderAccessControls()
    }

    /** Moves the switch without treating it as the user's choice. */
    private fun setAutoConnectSwitch(on: Boolean) {
        if (!::autoConnectRow.isInitialized) return
        val sw = autoConnectRow.control
        if (sw.isChecked == on) return
        autoConnectReverting = true
        sw.isChecked = on
        autoConnectReverting = false
    }
    private var reservePanel: ReservePanel? = null
    private var reservePage: ReservePage? = null
    private lateinit var homePage: ScrollView
    private lateinit var settingsFrame: LinearLayout
    private lateinit var settingsNavigator: DesktopSettingsNavigator
    private lateinit var activationAccessRow: DesktopSetupViews.PermissionRow
    private lateinit var appPermissionList: LinearLayout
    private val wizardStep get() = this is DesktopWizardActivationActivity
    private var wizardProfileAvailable = false
    private lateinit var autoMusicChoice: DesktopSetupViews.Toggle
    private lateinit var movingChoice: DesktopSetupViews.Toggle
    private lateinit var speakChoice: DesktopSetupViews.Toggle
    private lateinit var carCallsChoice: DesktopSetupViews.Toggle
    private lateinit var noticesChoice: DesktopSetupViews.Toggle
    private lateinit var noticeTextChoice: DesktopSetupViews.Toggle
    private lateinit var barChoice: DesktopSetupViews.Row
    private lateinit var accessChoice: DesktopSetupViews.Row
    private lateinit var adbOptions: Button
    private var manualAdbOpen = false
    private lateinit var adbAdvanced: LinearLayout
    private lateinit var finishComputerAccess: DesktopSetupViews.Row
    private lateinit var finishAccessCard: DesktopSetupViews.Card
    private lateinit var methodCard: DesktopSetupViews.Card
    private lateinit var densityChoice: DesktopSetupViews.Row
    private lateinit var resolutionChoice: DesktopSetupViews.Row
    private lateinit var fpsChoice: DesktopSetupViews.Row
    private lateinit var videoCard: DesktopSetupViews.Card
    private lateinit var usbAudioChoice: DesktopSetupViews.Toggle
    private lateinit var audioSyncRow: DesktopSetupViews.Row
    private lateinit var equalizerRow: DesktopSetupViews.Row
    private lateinit var audioCard: DesktopSetupViews.Card
    private lateinit var panelControlChoice: DesktopSetupViews.Toggle
    private lateinit var phoneScreenCard: DesktopSetupViews.Card
    private lateinit var phoneSleep: DesktopSetupViews.Status
    private lateinit var phoneLockCard: DesktopSetupViews.Card
    private lateinit var dpiAppsButton: DesktopSetupViews.Row
    private lateinit var code: EditText
    private lateinit var host: EditText
    private lateinit var pairPort: EditText
    private lateinit var connectPort: EditText
    private lateinit var detail: TextView
    private val inputViews = mutableListOf<View>()
    private val main = Handler(Looper.getMainLooper())
    private val flow = DexSetupFlow()
    private var discovery: DexDiscovery? = null
    private var discoveryToken = -1L
    private var discoveryDeadline: Runnable? = null
    private var permissionAction: (() -> Unit)? = null
    private var visible = false
    private var receiverRegistered = false
    private val stopped: Boolean get() = Actions.isUsbAutoStartStopped()
    private var observedStop = false
    private var armed = false
    private var monitorBridge = false
    private var screenBusy = false
    private var retryUsbPermission = false
    private var deferredConnect = false
    private var restartAt = 0L
    private var bridgeStartedAt = 0L
    private var lastUsbScanAt = 0L
    private var applyingFields = false
    private var hostEdited = false
    private var pairPortEdited = false
    private var connectPortEdited = false
    private var lastDiscovery = ""
    private var lastError = ""
    private var applyingAccessChoice = false
    private var shizukuPermissionToken: Long? = null
    private var shizukuListenersRegistered = false
    private var launchInitialSetup = false
    private var activationStopPending = false
    private var setupResumeScheduled = false

    companion object {
        private const val REQUEST_SETTINGS_NOTIFICATIONS = DesktopPermissionList.REQUEST

        const val EXTRA_SHOW_ACTIVATION = "com.headswap.desk.SHOW_ACTIVATION"
        const val EXTRA_COMPUTER_ACTIVATION = "com.headswap.desk.COMPUTER_ACTIVATION"
        const val EXTRA_SHOW_PERMISSIONS = "com.headswap.desk.SHOW_PERMISSIONS"
        const val EXTRA_RETURN_TO_SETUP = "com.headswap.desk.RETURN_TO_SETUP"
        private const val REQUEST_NETWORK = 2
        private const val REQUEST_PAIRING_NOTIFICATIONS = 21
        private const val ASK_AGAIN_MS = 700L
        private const val REQUEST_PHONE_CALLS = 22
        private const val REQUEST_MICROPHONE = 23
        private const val REQUEST_BLUETOOTH = 24
        private const val REQUEST_SHIZUKU = 1005
        private const val DISCOVERY_TIMEOUT_MS = 12_000L
        // Survives Activity recreation: returning to the app cannot start a second ADB worker.
        private val workerBusy = AtomicBoolean(false)
        private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "dex-setup").apply { isDaemon = true } }
    }

    private val refresh = object : Runnable {
        override fun run() {
            if (!visible) return
            if (endingComputerAccess && !DelegatedDesktopAccess.ownsActivation) {
                endingComputerAccess = false
                showState("Access ended", "Activate NewEra again before the next drive.")
                renderAccessControls()
            }
            reservePanel?.refresh()
            phoneIdle.refresh()

            if (activationStopPending || permissionAction != null) {
                requestRender()
                main.postDelayed(this, nextRefreshDelay())
                return
            }
            if (observePhoneActivation()) {
                main.postDelayed(this, nextRefreshDelay())
                return
            }
            if (intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false)) {
                requestRender()
                main.postDelayed(this, nextRefreshDelay())
                return
            }
            if (pinFor == PinFor.CABLE && Actions.lastUsbResult.state != Actions.UsbScanState.PIN_REQUIRED) {
                closePin() // the head unit is gone, and its question with it
                showIdle()
            }
            if (pinFor == PinFor.WIRELESS && CarLifeState.running) closePin() // CarLife was faster
            if (!usbPreferred()) {
                continuePendingConnection()
                // Nothing tells yet what the car speaks: wait for CarLife and look for CarLink at the same time.
                nearby.run(BridgeService.alive && !CarLifeState.running && !stopped && !pinDeclined &&
                    !WirelessCarLife.hasConfiguredCar(this@DexSetupActivity))
                when {
                    stopped -> {
                        observedStop = true
                        cancelContinuation()
                        showIdle()
                    }
                    desktopConnectionReady() -> showConnected()
                    BridgeService.alive -> showState("Connecting over Wi-Fi…", CarLifeState.status, busy = true)
                    workerBusy.get() || permissionAction != null || shizukuPermissionToken != null ||
                        flow.phase in setOf(DexSetupFlow.Phase.FIND_PAIRING, DexSetupFlow.Phase.PAIRING,
                            DexSetupFlow.Phase.FIND_CONNECT, DexSetupFlow.Phase.PROBING, DexSetupFlow.Phase.ACTIVATING) -> Unit
                    !DesktopAccess.isReadyForProjection(this@DexSetupActivity) -> showAccessSetup()
                    else -> { armed = false; monitorBridge = false; showLastNote() }
                }
                requestRender()
                main.postDelayed(this, nextRefreshDelay())
                return
            }
            nearby.stop()
            Actions.observeUsbConnection(this@DexSetupActivity)
            renderAutoConnect()
            if (stopped) {
                observedStop = true
                cancelContinuation()
                showIdle()
                main.postDelayed(this, nextRefreshDelay())
                return
            }
            if (Actions.isUsbDetachedIdle()) {
                showUsbDetached()
                requestRender()
                main.postDelayed(this, nextRefreshDelay())
                return
            }
            if (observedStop) {
                observedStop = false
                if (prefs.useDesktopService) beginConnect(explicit = false)
            }
            val now = SystemClock.elapsedRealtime()
            continuePendingConnection()
            if (!stopped && restartAt == 0L && (monitorBridge || BridgeService.alive)) {
                monitorBridge = true
                when {
                    DexState.error != null -> {
                        lastError = DexState.error.orEmpty()
                        armed = false
                        showState("Desktop didn't start", lastError)
                    }
                    desktopConnectionReady() -> showConnected()
                    DexState.running && CarLifeState.running -> showState("Waiting for the head unit…",
                        "Open ${if (CarLifeState.carLink) "CarLink" else "CarLife"} on it.", busy = true)
                    // Both answers are final, even while the desktop is kept a few seconds for a quick return.
                    !CarLifeState.running && (Actions.lastUsbResult.state == Actions.UsbScanState.PIN_REQUIRED ||
                        Actions.lastUsbResult.state == Actions.UsbScanState.FAILED &&
                        (!BridgeService.alive || Actions.lastUsbResult.hint != null)) -> showUsbResult(Actions.lastUsbResult)
                    Actions.lastUsbResult.state == Actions.UsbScanState.WAITING_FOR_ACCESSORY -> {
                        showUsbResult(Actions.lastUsbResult)
                    }
                    bridgeStartedAt != 0L && now - bridgeStartedAt > 40_000 -> {
                        armed = false
                        showState("No video yet", "Tap Connect to retry.")
                    }
                    BridgeService.alive -> showState("Starting $desktopName…", "Waiting for the head unit.", busy = true)
                }
                // The service has ended and will not come back by itself. What it said stays, but nothing is connecting any more.
                if (!BridgeService.alive && !CarLifeState.running && now - bridgeStartedAt > 40_000) monitorBridge = false
            }
            // This only checks USB, never ADB. The USB gate deduplicates permission dialogs/starts.
            if (armed && !screenBusy && !CarLifeState.running && !monitorBridge && now - lastUsbScanAt >= 1_500) {
                scanUsb(retryPermission = false)
            }
            detail.updateText(buildString {
                if (lastDiscovery.isNotBlank()) append(lastDiscovery).append('\n')
                if (lastError.isNotBlank()) append(lastError).append('\n')
                append("Desktop: ").append(DexState.status)
                append("\nHead unit: ").append(CarLifeState.status)
            })
            requestRender()
            main.postDelayed(this, nextRefreshDelay())
        }
    }

    private var renderPending = false
    private val renderNow = Runnable {
        renderPending = false
        if (!isDestroyed) renderAccessControls()
    }

    /**
     * Coalesces state-driven renders: a refresh tick and the status updates it triggers
     * produce one layout pass instead of several. User actions still render immediately.
     */
    private fun requestRender() {
        if (renderPending) return
        renderPending = true
        main.post(renderNow)
    }

    /** Settings widgets are only re-read while a settings page (or the activation wizard) is on screen. */
    private val settingsShown: Boolean get() = ::settingsFrame.isInitialized && settingsFrame.visibility == View.VISIBLE

    /**
     * Fast polling only while something is changing (connecting, activating, a dialog pending).
     * A steady connected or stopped screen refreshes at a calmer rate to save battery; user
     * actions still re-render immediately through their own handlers.
     */
    private fun nextRefreshDelay(): Long = DesktopRefreshPolicy.delayMs(
        transitional = screenBusy || armed || deferredConnect || restartAt != 0L || workerBusy.get() ||
            permissionAction != null || shizukuPermissionToken != null || activationStopPending ||
            PhonePairingService.active || phoneLaunchCommitted ||
            connectionButtonState == DesktopConnectionButtonPolicy.State.CONNECTING ||
            com.headswap.desk.update.Updater.step != com.headswap.desk.update.Updater.Step.IDLE,
    )

    private val shizukuReceived = Shizuku.OnBinderReceivedListener {
        main.post {
            if (visible && !stopped && prefs.useShizuku && !screenBusy && !armed && !BridgeService.alive) {
                beginConnect(explicit = false)
            }
        }
    }
    private val shizukuDead = Shizuku.OnBinderDeadListener {
        main.post {
            if (!isDestroyed && prefs.useShizuku) {
                cancelContinuation()
                Actions.stopBridge(this, userInitiated = false)
                if (visible && !stopped) showShizukuSetup(DexPrivilegeAccess.status(this))
            }
        }
    }
    private val shizukuPermissionResult = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        main.post {
            val token = shizukuPermissionToken
            if (requestCode != REQUEST_SHIZUKU || token == null || token != flow.token ||
                !visible || isDestroyed || stopped || !prefs.useShizuku) return@post
            shizukuPermissionToken = null
            if (grantResult == PackageManager.PERMISSION_GRANTED && DexPrivilegeAccess.isReady(this)) {
                readyWithDesktop()
            } else {
                showShizukuSetup(DexPrivilegeAccess.status(this), denied = true)
            }
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                MainActivity.ACTION_PERMISSION -> Actions.handleUsbPermissionResult(context, intent)?.let {
                    if (visible && !stopped) showUsbResult(it)
                }
                UsbManager.ACTION_USB_ACCESSORY_ATTACHED -> if (visible) usbAttached()
            }
        }
    }

    // API 30–32 have no NOT_EXPORTED contract; USB grant callbacks also verify a nonce and UsbManager permission.
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.init(this)
        AppLocale.dropOldChoice(this)
        if (savedInstanceState == null) OldData.remove(this)
        prefs = DexPrefs(this)
        completeInitialSetupIfReady()
        launchInitialSetup = savedInstanceState == null && prefs.initialSetupAutoPending &&
            !prefs.initialSetupCompleted && !intent.getBooleanExtra(EXTRA_SHOW_ACTIVATION, false) &&
            !intent.getBooleanExtra(EXTRA_SHOW_PERMISSIONS, false) &&
            !intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false)
        prefs.enabled = true
        setupRequested = savedInstanceState?.getBoolean("setup_requested") == true || intent.getBooleanExtra(EXTRA_SHOW_ACTIVATION, false)
        manualAdbOpen = savedInstanceState?.getBoolean("manual_adb_open") == true
        buildView()
        openSettings(savedInstanceState?.getBoolean("settings_open") == true)
        settingsNavigator.restore(savedInstanceState)
        if (savedInstanceState == null) {
            if (intent.getBooleanExtra(EXTRA_SHOW_PERMISSIONS, false)) openPermissionSettings()
            else if (setupRequested) openActivationSetup()
        }
        if (savedInstanceState != null && homePage.visibility == View.VISIBLE) {
            val y = savedInstanceState.getInt("page_scroll")
            homePage.post { homePage.scrollTo(0, y) }
        }
        if (intent.getBooleanExtra(EXTRA_COMPUTER_ACTIVATION, false)) homePage.post { showComputerActivationHelp() }
        Shizuku.addBinderReceivedListenerSticky(shizukuReceived)
        Shizuku.addBinderDeadListener(shizukuDead)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionResult)
        shizukuListenersRegistered = true
        val usbFilter = IntentFilter().apply {
            addAction(MainActivity.ACTION_PERMISSION)
            addAction(UsbManager.ACTION_USB_ACCESSORY_ATTACHED)
        }
        registerReceiver(usbReceiver, usbFilter, Context.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true

    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(SettingsTrip.EXTRA_CAME_BACK, false)) return // Nothing new: onResume goes on.
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_SHOW_ACTIVATION, false)) {
            setupRequested = true
            openActivationSetup()
        }
        if (intent.getBooleanExtra(EXTRA_SHOW_PERMISSIONS, false)) openPermissionSettings()
        if (intent.getBooleanExtra(EXTRA_COMPUTER_ACTIVATION, false)) showComputerActivationHelp()
        if (intent.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED && visible) usbAttached()
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(profilePackageChange, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }, Context.RECEIVER_NOT_EXPORTED)
        visible = true
        if (launchInitialSetup) {
            launchInitialSetup = false
            startActivity(Intent(this, DesktopOnboardingActivity::class.java))
            return
        }
        Actions.observeUsbConnection(this)
        main.post(refresh)
        if (intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false) && !setupRequested) return
        if (observePhoneActivation(force = true)) return
        when {
            setupRequested && prefs.useDelegated && !DelegatedDesktopAccess.isReady(this) -> showDelegatedSetup()
            stopped -> showIdle()
            WirelessCarLife.preferUsb(this) && Actions.isUsbDetachedIdle() -> showUsbDetached()
            BridgeService.alive && CarLifeState.running -> { armed = true; monitorBridge = true; bridgeStartedAt = SystemClock.elapsedRealtime() }
            prefs.useDesktopService -> beginConnect(explicit = false)
            workerBusy.get() -> {
                deferredConnect = true
                showState("Finishing previous check…", "", busy = true)
            }
            prefs.hasPaired -> beginConnect(explicit = false)
            else -> showSetup()
        }
    }

    override fun onStop() {
        unregisterReceiver(profilePackageChange)
        visible = false
        activationStopPending = false
        main.removeCallbacks(refresh)
        nearby.stop()
        cancelContinuation()
        code.text.clear()
        phonePairCode.text.clear()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        lookAnew()
        selectedPanel = DesktopComponents.selected(this)
        RestrictedSettings.returned(this)
        refreshGrants()
        settingsTrip.resumed()
        com.headswap.desk.update.Updater.maybeCheck(this)
        main.post { if (!isFinishing) maybeAutoReactivate() }
        if (wizardStep) wizardProfileAvailable = DesktopOnboardingActivity.profileAvailable(this, prefs)
        renderAccessControls()
        clusterPage.refreshChoices()
        phoneIdle.onStart()
        reservePanel?.resume()
        renderAutoConnect()
        carsNowAt = 0L
        unwatchCarReach?.invoke()
        unwatchCarReach = CarReachState.watch { renderCarCalls() }
        calls.start()
        askAboutThePicture()
    }



    override fun onPause() {
        unwatchCarReach?.invoke()
        unwatchCarReach = null
        calls.stop()
        reservePanel?.pause()
        phoneIdle.onStop()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!::prefs.isInitialized) return
        phoneIdle.onFocusChanged(hasFocus)
        if (hasFocus) { if (prefs.offerGrants) offerEverythingOnce() else offerDriveWithoutWifiOnce() }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (::prefs.isInitialized) phoneIdle.onUserInteraction()
        reservePanel?.touched()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("settings_open", settingsShown)
        settingsNavigator.save(outState)
        outState.putInt("page_scroll", homePage.scrollY)
        outState.putBoolean("manual_adb_open", manualAdbOpen)
        outState.putBoolean("setup_requested", setupRequested)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        reservePanel?.close()
        settingsTrip.cancel()
        closeDiscovery()
        closePin()
        if (shizukuListenersRegistered) {
            Shizuku.removeBinderReceivedListener(shizukuReceived)
            Shizuku.removeBinderDeadListener(shizukuDead)
            Shizuku.removeRequestPermissionResultListener(shizukuPermissionResult)
        }
        if (receiverRegistered) unregisterReceiver(usbReceiver)

        super.onDestroy()
    }

    private fun buildView() {
        val frame = FrameLayout(this).apply { background = com.headswap.desk.ui.GlassGround() }
        window.drawBehindBars()
        frame.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        fun page(content: LinearLayout): ScrollView = ScrollView(this).apply {
            isFillViewport = true
            defaultFocusHighlightEnabled = false // Android would shade the whole page after a key press.
            content.isFocusableInTouchMode = true
            addView(ui.readableWidth(content))
        }
        val home = ui.page()
        val settings = ui.page()
        homePage = page(home)
        frame.addView(homePage, FrameLayout.LayoutParams(-1, -1))
        val settingsHeader = ui.column().apply { setPadding(dp(16), dp(8), dp(16), dp(4)) }
        settings.setPadding(settings.paddingLeft, 0, settings.paddingRight, settings.paddingBottom) // The header has the distance.
        val settingsScroll = page(settings)
        settingsFrame = ui.column().apply {
            visibility = View.GONE
            addView(ui.readableWidth(settingsHeader), LinearLayout.LayoutParams(-1, -2))
            addView(settingsScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        frame.addView(settingsFrame, FrameLayout.LayoutParams(-1, -1))
        setContentView(frame)
        buildHome(home)

        settingsNavigator = DesktopSettingsNavigator(ui, settingsHeader, settingsScroll, settings) {
            if (wizardStep) returnToCarScreens() else if (intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false)) finish() else openSettings(false)
        }
        settingsNavigator.section("Setup")
        val activation = settingsNavigator.subpage("activation", "Activation", "", R.drawable.ic_power, "pairing code wifi wireless debugging developer options shizuku computer adb setup restart automatic stay", "Method")
        buildPermissionSettings()
        settingsNavigator.section("In the car")
        yourCarPage = YourCarPage(this, ui, settingsNavigator.subpage("your-car", "Your car", "", R.drawable.ic_car, "vehicle model steering wheel buttons head unit"),
            clusterPrefs) { renderAccessControls() }
        buildConnectionSettings()
        buildCarScreenSettings()
        buildDisplaySettings()
        buildOutputSettings()
        buildCallSettings()
        settingsNavigator.section("App")
        buildAppSettings()

        if (wizardStep) ui.stepper(activation, DesktopOnboardingActivity.STEPS, DesktopOnboardingActivity.ACTIVATION)
        val state = ui.section(activation)
        activationStatus = ui.status(state)
        phoneActivationSection = ui.group(activation)
        activationHowTo = ui.card(phoneActivationSection)
        activationSteps = ActivationSteps(ui, activationHowTo.rows)
        phoneActivationHint = ui.text(phoneActivationSection, "", 14f).apply { setPadding(dp(4), dp(12), dp(4), 0) }
        phonePairSection = ui.section(phoneActivationSection, null).apply { visibility = View.GONE }
        ui.text(phonePairSection, "Type the code into the NewEra notification, or here in split screen.", 14f)
        phonePairCode = field(phonePairSection, "6-digit code", "", 1005, secret = true, legacyBusyControl = false)
        ui.button(phonePairSection, "Open Wireless debugging", DesktopSetupViews.Emphasis.SECONDARY) { openDebugSettings() }
        phoneActivationButton = ui.button(phoneActivationSection, "Activate", DesktopSetupViews.Emphasis.PRIMARY) {
            if (PhonePairingService.replyAttempt() != null) beginPhonePair() else beginPhoneActivation()
        }
        activationFailure = ui.buttonRow(phoneActivationSection)
        newCodeButton = ui.button(activationFailure, "Use a new code", DesktopSetupViews.Emphasis.SECONDARY) { getNewCode() }
        ui.inRow(newCodeButton, first = true)
        ui.inRow(ui.button(activationFailure, "Send log", DesktopSetupViews.Emphasis.SECONDARY) { LogShare.shareLog(this) }, first = false)
        offlineRestoration = ui.action(phoneActivationSection, DriveWithoutWifi.TITLE,
            DriveWithoutWifi.row(prefs.withoutWifiRefused)) { allowRestoration() }
        cancelPhoneActivationButton = ui.button(phoneActivationSection, "Cancel activation", DesktopSetupViews.Emphasis.QUIET) {
            cancelPhoneActivation()
        }
        computerActivationSection = ui.group(activation)
        computerActivationInstructions = ui.text(ui.section(computerActivationSection, "How it works"), "", 14f).apply { setTextIsSelectable(true) }
        if (wizardStep) {
            wizardComputerAction = ui.button(computerActivationSection, "Copy the commands", DesktopSetupViews.Emphasis.PRIMARY) {
                val guide = DesktopActivationGuide.instructions(prefs.usbPlaybackAudio, prefs.desktopPanelControl)
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("NewEra activation", guide))
                android.widget.Toast.makeText(this, "Copied", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        ui.button(computerActivationSection, "Get Android Platform Tools", DesktopSetupViews.Emphasis.QUIET) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DesktopActivationGuide.PLATFORM_TOOLS_URL))) }
                .onFailure { android.widget.Toast.makeText(this, "Open developer.android.com/tools/releases/platform-tools", android.widget.Toast.LENGTH_LONG).show() }
        }
        shizukuSetup = ui.group(activation).apply { visibility = View.GONE }

        val shizukuSteps = ui.section(shizukuSetup, "How it works")
        ui.steps(shizukuSteps, "Start Shizuku.", "Come back and tap Allow.")
        shizukuHelp = ui.text(shizukuSteps, "", 14f)
        shizukuGrantButton = ui.button(shizukuSetup, "Allow", DesktopSetupViews.Emphasis.PRIMARY) { beginShizuku(explicit = true) }
        shizukuManagerButton = ui.button(shizukuSetup, "Open Shizuku") { openShizuku() }

        setup = ui.group(activation)
        val pairing = ui.section(setup, "Pair for Samsung DeX")
        ui.steps(pairing, "Turn on Wi-Fi and Wireless debugging.", "Open Android's settings and NewEra in split screen.",
            "Tap “Pair device with pairing code”, keep that dialog open and enter the code here.")
        code = field(pairing, "6-digit code", "", 1003, secret = true)
        ui.button(pairing, "Open debugging settings") { withNetworkPermission { openDebugSettings() } }
        ui.button(setup, "Pair and connect", DesktopSetupViews.Emphasis.PRIMARY) { beginPair(manual = false) }.also(inputViews::add)

        // Under the steps and the one button: most people never need another way.
        methodCard = ui.card(activation)
        accessChoice = ui.choice(methodCard.rows, "Method") { chooseAccessMode() }
        adbOptions = ui.button(activation, "Enter address and ports", DesktopSetupViews.Emphasis.QUIET) {
            manualAdbOpen = !manualAdbOpen
            renderAccessControls()
        }
        adbAdvanced = ui.section(activation)
        host = field(adbAdvanced, "This phone's IP", prefs.host, 1004, address = true)
        pairPort = field(adbAdvanced, "Port from the code dialog", "", 1002).apply { isSaveEnabled = false }
        connectPort = field(adbAdvanced, "Port from the main debugging screen", prefs.connectPort.takeIf { it > 0 }?.toString().orEmpty(), 1001)
        ui.button(adbAdvanced, "Check manually") {
            val endpoint = manualEndpoint(connectPort) ?: return@button
            withNetworkPermission(endpoint.host) {
                if (!canBeginWork()) return@withNetworkPermission
                prepareAttempt(explicit = true)
                execute(flow.beginConnect(manual = endpoint))
            }
        }.also(inputViews::add)
        ui.button(adbAdvanced, "Pair using the specified port") {
            setup.visibility = View.VISIBLE
            beginPair(manual = true)
        }.also(inputViews::add)
        ui.button(adbAdvanced, "Set up pairing again") {
            cancelContinuation()
            showSetup()
        }.also(inputViews::add)
        ui.button(adbAdvanced, "Open debugging settings") { withNetworkPermission { openDebugSettings() } }

        setupDoneButton = ui.button(activation, "Finish setup", DesktopSetupViews.Emphasis.SECONDARY) {
            wizardProfileAvailable = DesktopOnboardingActivity.profileAvailable(this, prefs)
            if (wizardCanFinish()) {
                prefs.initialSetupCompleted = true
                prefs.initialSetupAutoPending = false
                prefs.initialSetupInProgress = false
                finish()
            } else renderAccessControls()
        }.apply { visibility = if (wizardStep) View.VISIBLE else View.GONE }
        if (wizardStep) ui.button(activation, "Later", DesktopSetupViews.Emphasis.QUIET) {
            prefs.initialSetupInProgress = false
            finish()
        }
        finishAccessCard = ui.card(activation)
        finishComputerAccess = ui.action(finishAccessCard.rows, "End access", "Takes back what the activation gave NewEra") {
            finishActivationForBackendChange()
        }
        activationRepairSection = ui.section(activation).apply { visibility = View.GONE }
        ui.text(activationRepairSection, "Debugging was not closed properly", 16f, true)
        activationRepairHint = ui.text(activationRepairSection, "")
        activationRepairButton = ui.button(activationRepairSection, "Fix it") { confirmRestoreDebugMode() }
        detail = ui.text(adbAdvanced, "", 12f).apply { setTextIsSelectable(true) }
        watch(host) { hostEdited = true }
        watch(pairPort) { pairPortEdited = true }
        watch(connectPort) { connectPortEdited = true }
        setup.visibility = if (prefs.useDesktopService || prefs.hasPaired) View.GONE else View.VISIBLE

        renderAccessControls()
    }

    private fun buildHome(home: LinearLayout) {
        // The Drive Reserve carries the name of NewEra, so the page needs no title of its own.
        if (!wizardStep && DriveReserve.counted) reservePanel = ReservePanel(this, ui, home,
            parked = {
                homePage.visibility == View.VISIBLE && !setupRemaining && !CarLifeState.running && !DexState.running && !BridgeService.alive &&
                    !PhonePairingService.active && !phoneLaunchCommitted && !monitorBridge
            },
            connected = { CarLifeState.running || DexState.running || BridgeService.alive },
            timeAdded = { if (visible && !stopped && prefs.autoConnectUsb && homeAction == PhoneHomeActionPolicy.Action.ADD_TIME) beginConnect(explicit = false) else requestRender() },
            explain = { openPage("reserve") })
        val head = reservePanel?.head ?: ui.brandHeader(home, "NewEra")
        if (!wizardStep) ui.iconButton(head, R.drawable.ic_help, "Help") {
            openSettings(true)
            settingsNavigator.openEntry("maintenance")
        }
        settingsButton = ui.iconButton(head, R.drawable.ic_settings, "Settings") {
            RestrictedSettings.hideNotice(this) // Its list says what is missing, so the dot has done its work.
            openSettings(true)
        }

        // How to connect is chosen once, so it is in Settings.
        val connection = ui.section(home)
        homeStatus = ui.status(connection)
        connectButton = ui.button(connection, "Connect", DesktopSetupViews.Emphasis.PRIMARY) {
            // Honor the action the user saw, even if USB disconnected since the last refresh.
            when (homeAction) {
                PhoneHomeActionPolicy.Action.DISCONNECT, PhoneHomeActionPolicy.Action.CANCEL -> stop()
                PhoneHomeActionPolicy.Action.CONNECT -> beginConnect(explicit = true)
                PhoneHomeActionPolicy.Action.ADD_TIME -> Unit // The Drive Reserve has the button.
                PhoneHomeActionPolicy.Action.FINISH_SETUP -> openRequiredSetup()
                // With nothing left to do by hand, one tap is enough.
                PhoneHomeActionPolicy.Action.ACTIVATE -> if (prefs.useDelegated && prefs.activationMethod == ActivationMethod.WIFI &&
                    ActivationStepsPolicy.oneTap(activationFacts())) beginPhoneActivation() else {
                    openActivationSetup()
                    // The page shows how far it is, and the activation begins with the same tap.
                    if (prefs.useDelegated && prefs.activationMethod == ActivationMethod.WIFI) main.post { if (visible) beginPhoneActivation() }
                }
                PhoneHomeActionPolicy.Action.CONNECT_WIFI -> beginPhoneActivation()
                PhoneHomeActionPolicy.Action.CANCEL_ACTIVATION -> cancelPhoneActivation()
                PhoneHomeActionPolicy.Action.ACTIVATING -> Unit
            }
        }
        statusLogButton = ui.button(connection, "Send log", DesktopSetupViews.Emphasis.QUIET) { LogShare.shareLog(this) }.apply { visibility = View.GONE }
        phoneScreenButton = ui.button(connection, "Turn off phone screen") { togglePhoneScreen() }
        phoneCurtainButton = ui.button(connection, "Dim phone screen") {
            if (PhoneCurtain.current?.show(true) != true) phoneIdle.showNow(manualCurtain = true)
        }
        phoneScreenHint = ui.text(connection, "", 13f)

        // One line, and only while there is something to do that no button above does.
        notices = ui.card(home)
        setupNotice = ui.notice(notices.rows, R.drawable.ic_alert, DesktopSetupViews.Tone.WARNING, null) { openRequiredSetup() }
        grantsNotice = ui.notice(notices.rows, R.drawable.ic_shield, DesktopSetupViews.Tone.PROGRESS,
            { prefs.grantsNoticeHidden = true; renderSetupStatus() }) { grantSheet.ask(missingGrants) }
        updateNotice = ui.notice(notices.rows, R.drawable.ic_download, DesktopSetupViews.Tone.PROGRESS,
            { com.headswap.desk.update.Updater.banner(this)?.let { com.headswap.desk.update.Updater.dismiss(this, it.version) }; renderSetupStatus() }) {
            openPage("updates")
        }
        updateNotice.summary("See what's new and install it")

        // Calls reach the car over Bluetooth only, whatever carries the picture. So its switch stands here, in sight.
        carCalls = ui.card(home)
        carCallsRow = ui.navigation(carCalls.rows, "Calls in the car", icon = R.drawable.ic_bluetooth) { connectCalls(explain = true) }
        renderCarCalls()

        reservePanel?.attachBanner(homePage)
    }

    /** How the phone and the car find each other. */
    private fun buildConnectionSettings() {
        val page = settingsNavigator.subpage("connection", "Connection", "", R.drawable.ic_plug, "usb cable wifi bluetooth pairing pin start carlife carlink",
            "Connect with", "Wireless head unit", "Connect automatically", "Forget paired head units")
        connectionCard = ui.card(page)
        val options = connectionCard.rows
        connectionModeChoice = ui.choice(options, "Connect with", R.drawable.ic_car) {
            if (!accessChoiceLocked()) {
                val wireless = WirelessPrefs(this)
                val choices = listOf(CarLifeConnectionMode.AUTO, CarLifeConnectionMode.USB, CarLifeConnectionMode.WIFI)
                ui.choose("Connect with", choices.map { DesktopSetupViews.Option(connectionLabel(it), when (it) {
                    CarLifeConnectionMode.USB -> "The cable only"
                    CarLifeConnectionMode.WIFI -> "A head unit with a wireless connection"
                    CarLifeConnectionMode.AUTO -> "The cable when it is plugged in, otherwise Wi-Fi"
                }) }, choices.indexOf(wireless.mode)) { index ->
                    if (!accessChoiceLocked()) wireless.mode = choices[index]
                    renderAccessControls()
                }
            }
        }
        wirelessSetupButton = ui.navigation(options, "Wireless head unit", icon = R.drawable.ic_wifi) {
            startActivity(Intent(this, WirelessSetupActivity::class.java))
        }
        autoConnectRow = ui.toggle(options, "Connect automatically", prefs.autoConnectUsb, icon = R.drawable.ic_plug) { checked ->
            if (!autoConnectReverting) applyAutoConnectSetting(checked)
        }
        // Only a head unit that asked for a PIN has something to forget.
        forgetPairingButton = ui.action(options, "Forget paired head units", "For CarLink, with and without a cable. The PIN is asked for again next time", R.drawable.ic_close) { confirmForgetPairing() }
    }

    /** Chosen once and then rarely again, so it has a page of its own and no place on the home page. */
    private fun buildCarScreenSettings() {
        val page = settingsNavigator.subpage("car-screen", "Car screen", "", R.drawable.ic_screen, "desktop launcher samsung dex layout apps cards night dark colors animation",
            "Theme", "24-hour clock", "Less motion")
        desktopChoice = ui.carScreen(ui.section(page)) {
            if (!accessChoiceLocked()) DesktopProfilePicker.show(this, ui, prefs.desktopMode, { !accessChoiceLocked() }, ::selectDesktopProfile)
        }
        carScreenNote = ui.text(page, "", 13f).apply { setPadding(ui.dp(16), ui.dp(8), ui.dp(16), 0) }
        carScreenCard = ui.card(page)
        // The car screen follows these settings at once, so they stay available during a connection.
        launcherSettingsButton = ui.navigation(carScreenCard.rows, "Arrange this screen", "The nine cards and the colors", R.drawable.ic_palette) {
            startActivity(Intent(this, LauncherSettingsActivity::class.java))
        }
    }

    private fun confirmForgetPairing() {
        Sheet.Builder(this).setTitle("Forget paired head units?")
            .setMessage("NewEra asks for the PIN on the car screen the next time.")
            .setNegativeButton("Cancel", null)
            .setDestructive().setPositiveButton("Forget") { _, _ ->
                val app = applicationContext
                Thread({ CarLinkPairing.forgetAll(app) }, "carlink-forget").start()
                forgetPairingButton.visible(false)
            }.show()
    }

    private fun connectionLabel(mode: CarLifeConnectionMode) = when (mode) {
        CarLifeConnectionMode.USB -> "USB"
        CarLifeConnectionMode.WIFI -> "Wi-Fi"
        CarLifeConnectionMode.AUTO -> "Automatic"
    }

    private fun buildAppSettings() {
        if (DriveReserve.counted) reservePage = ReservePage(this, ui, settingsNavigator.subpage("reserve", "Drive Reserve", "", R.drawable.ic_clock, "drive time hours recharge video banner", "Ads on this phone", "Banner from Adsterra", "Ad after a drive", "Privacy")) { renderAccessControls() }
        updatesPage = UpdatesPage(this, ui, settingsNavigator.subpage("updates", "Updates", "", R.drawable.ic_refresh, "version apk install download release", "Check automatically")) { renderAccessControls() }
        helpPage = HelpPage(this, ui, settingsNavigator.subpage("maintenance", "Help", "Quick check, answers and the log", R.drawable.ic_help, "diagnostics check problem logs questions troubleshooting answers setup again", "Send log", "Run setup again"),
            fix = ::fix, open = ::openPage, setup = {
                prefs.initialSetupInProgress = false
                setupResumeScheduled = false
                startActivity(Intent(this, DesktopOnboardingActivity::class.java))
            }, sendLog = { LogShare.shareLog(this) })
        settingsNavigator.action("defaults", "Restore default settings", "The settings that NewEra recommends", R.drawable.ic_restore,
            "reset default original factory best recommended undo") { restoreDefaults() }
    }

    private fun restoreDefaults() {
        if (accessChoiceLocked()) {
            Sheet.Builder(this).setTitle("Restore default settings")
                .setMessage(lockedNote(false).ifEmpty { "Disconnect the car first." }).setPositiveButton("OK", null).show()
            return
        }
        Sheet.Builder(this).setTitle("Restore default settings?")
            .setMessage(DefaultSettings.CHANGES + "\n\n" + DefaultSettings.STAYS)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Restore") { _, _ ->
                if (!accessChoiceLocked()) {
                    DefaultSettings.restore(this)
                    AppLog.i("SETTINGS restored to the defaults", false)
                    phoneIdle.refresh()
                    recreate() // Every switch of the page shows its new state.
                    android.widget.Toast.makeText(this, "Default settings restored", android.widget.Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    private fun openPage(id: String) {
        openSettings(true)
        settingsNavigator.open(id)
        renderAccessControls()
    }

    private fun healthFacts() = HealthCheckPolicy.Facts(
        activated = DesktopAccess.activationSetupComplete(this), screenLost = VdmHostRecovery.needsRecovery(this), withoutWifiRefused = prefs.withoutWifiRefused,
        noDriveTime = !DriveReserve.allowed(this),
        notifications = PhonePairingService.notificationBlock(this, needsCode = true) == null,
        usbDebuggingMissing = DesktopUsbDebugging.required(this) && DesktopUsbDebugging.state(this) == DesktopUsbDebuggingPolicy.State.DISABLED,
        wirelessNotSetUp = WirelessPrefs(this).mode == CarLifeConnectionMode.WIFI && !WirelessCarLife.hasConfiguredCar(this),
        wirelessPermissionMissing = WirelessPrefs(this).enabled && WirelessCarLife.hasConfiguredCar(this) && WirelessCarLife.missingPermissions(this).isNotEmpty(),
        soundError = DesktopAudioState.error?.takeIf { prefs.useDelegated && prefs.usbPlaybackAudio },
        lastDrive = com.headswap.desk.diag.ConnectionLog(this).diagnose(),
        soundNextTime = prefs.useDelegated && prefs.usbPlaybackAudio && !DesktopAudioAccess.hasPermission(this),
        mayStayActivated = PhoneGrantPolicy.Grant.STAY_ACTIVATED in missingGrants,
        directionsWithoutAccess = clusterPrefs.metaNavi && !hasNotificationAccess(),
        darkWithoutOverlay = prefs.useDesktopService && prefs.desktopPanelControl && prefs.phoneScreenMode == PhoneIdleMode.CURTAIN && !Settings.canDrawOverlays(this),
        unrestrictedBattery = DesktopOnboardingActivity.batteryExempt(this),
        batterySaver = getSystemService(android.os.PowerManager::class.java).isPowerSaveMode,
        update = com.headswap.desk.update.Updater.available(this)?.version)

    private fun showLastDrive() {
        val log = com.headswap.desk.diag.ConnectionLog(this)
        val found = log.diagnose() ?: return
        val battery = found.cause == com.headswap.desk.diag.ConnectionDiagnosis.Cause.ENDED_BY_ANDROID && !DesktopOnboardingActivity.batteryExempt(this)
        Sheet.Builder(this).setTitle(found.title)
            .setMessage(found.evidence + "\n\n" + found.steps.withIndex().joinToString("\n") { (index, step) -> if (found.steps.size == 1) step else "${index + 1}. $step" })
            .setPositiveButton(if (battery) "Open battery settings" else "Send log") { _, _ ->
                if (battery) DesktopOnboardingActivity.requestBatteryExemption(this) else LogShare.shareLog(this)
            }
            .setNeutralButton("Solved") { _, _ -> log.clear(); renderAccessControls() }
            .setNegativeButton("Close", null).show()
    }

    private fun fix(item: HealthCheckPolicy.Item) {
        when (item) {
            HealthCheckPolicy.Item.ACTIVATION -> openPage("activation")
            HealthCheckPolicy.Item.DRIVE_TIME -> openSettings(false)
            HealthCheckPolicy.Item.NOTIFICATIONS -> openPage("permissions")
            HealthCheckPolicy.Item.USB_DEBUGGING ->
                if (grantsPossible()) grantSheet.ask(listOf(PhoneGrantPolicy.Grant.USB_DEBUGGING)) else openPage("permissions")
            HealthCheckPolicy.Item.WIRELESS_SETUP, HealthCheckPolicy.Item.WIRELESS_PERMISSION -> startActivity(Intent(this, WirelessSetupActivity::class.java))
            HealthCheckPolicy.Item.SOUND, HealthCheckPolicy.Item.SOUND_NEXT_TIME -> openPage("audio")
            HealthCheckPolicy.Item.LAST_DRIVE -> showLastDrive()
            HealthCheckPolicy.Item.STAY_ACTIVATED -> grantSheet.ask(listOf(PhoneGrantPolicy.Grant.STAY_ACTIVATED))
            HealthCheckPolicy.Item.DIRECTIONS -> openPage("cluster")
            HealthCheckPolicy.Item.DARK_PHONE -> RestrictedSettings.request(this, RestrictedSettings.Access.OVERLAY)
            HealthCheckPolicy.Item.BATTERY -> DesktopOnboardingActivity.requestBatteryExemption(this)
            HealthCheckPolicy.Item.BATTERY_SAVER -> openNotificationSettings(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS), Settings.ACTION_SETTINGS,
                "Turn off the battery saver in the settings of the phone.")
            HealthCheckPolicy.Item.UPDATE -> openPage("updates")
        }
    }

    private fun buildDisplaySettings() {
        val page = settingsNavigator.subpage("video", "Picture", "", R.drawable.ic_video, "display bitrate density dpi text frames larger smaller zoom",
            "Resolution", "Interface size (DPI)", "Bar size", "App scaling", "Moving background", "Video quality")
        videoCard = ui.card(page)
        val rows = videoCard.rows
        resolutionChoice = ui.choice(rows, "Resolution") {
            if (pictureChangeable()) {
                val values = DesktopResolution.offered(prefs.desktopResolution, DesktopEncoderSupport::encodes)
                ui.choose("Resolution", values.map {
                    DesktopSetupViews.Option(it.title, if (it == DesktopResolution.CUSTOM && prefs.desktopResolution == it)
                        prefs.desktopResolutionLabel else it.detail)
                }, values.indexOf(prefs.desktopResolution),
                    "A size that matches the car screen looks sharpest. The car stretches any other size.") { index ->
                    if (pictureChangeable()) {
                        if (values[index] == DesktopResolution.CUSTOM) showCustomResolution()
                        else changeResolution { it.desktopResolution = values[index] }
                    }
                    renderAccessControls()
                }
            }
        }
        densityChoice = ui.choice(rows, "Interface size (DPI)") {
            if (sizeChangeable()) {
                val values = InterfaceSize.entries
                val own = prefs.desktopDensity.takeIf { it > 0 }
                val screen = CarScreen.of(prefs, clusterPrefs)
                ui.choose("Interface size (DPI)", values.map {
                    DesktopSetupViews.Option(it.title, listOf("${screen.dpi(it)} DPI", it.detail).filter(String::isNotEmpty).joinToString(" · ")) } +
                    DesktopSetupViews.Option("Other size…", own?.let { "$it DPI" }.orEmpty()),
                    if (own != null) values.size else values.indexOf(prefs.interfaceSize),
                    "The size of text and buttons on the car screen. The phone keeps its own size. While the car is connected it changes at once.") { index ->
                    if (sizeChangeable()) {
                        if (index == values.size) showCustomDensity() else { prefs.interfaceSize = values[index]; sizeChanged() }
                    }
                    renderAccessControls()
                }
            }
        }
        barChoice = ui.choice(rows, "Bar size") {
            val values = com.headswap.desk.desktop.BarSize.entries
            ui.choose("Bar size", values.map { DesktopSetupViews.Option(it.title, "${it.percent} %") }, values.indexOf(prefs.barSize),
                "The bar with Home, Back and Close on the car screen. While the car is connected it changes at once.") { index ->
                prefs.barSize = values[index]
                com.headswap.desk.embed.EmbeddedSessionRegistry.barChanged()
                renderAccessControls()
            }
        }
        dpiAppsButton = ui.navigation(rows, "App scaling") {
            startActivity(Intent(this, DpiCorrectionActivity::class.java))
        }
        movingChoice = ui.toggle(rows, "Moving background", prefs.movingDesktop,
            "On Android Desktop. White dots drift slowly and are reflected in the glass of the dock and the apps") { prefs.movingDesktop = it }
        fpsChoice = ui.choice(rows, "Video quality") {
            if (qualityChangeable()) {
                val values = PictureQuality.entries
                val chosen = PictureQuality.of(prefs.desktopBitrateMbps)
                ui.choose("Video quality", values.map { DesktopSetupViews.Option(it.title, it.detail) } +
                    DesktopSetupViews.Option("Other value…", if (chosen == null) "${prefs.desktopBitrateMbps} Mbps" else ""),
                    if (chosen == null) values.size else values.indexOf(chosen),
                    "NewEra lowers it by itself while the connection is weak.") { index ->
                    if (qualityChangeable()) { if (index == values.size) showCustomBitrate() else changeQuality(values[index].mbps) }
                    renderAccessControls()
                }
            }
        }
    }

    private fun buildOutputSettings() {
        val audio = settingsNavigator.subpage("audio", "Sound", "", R.drawable.ic_equalizer, "audio volume speaker delay media microphone language bass keyboard type field dictate",
            "Play in the car", "Resume music", "Equalizer", "Sound and picture in sync", "Voice search", "Microphone", "Speak instead of typing")
        audioCard = ui.card(audio)
        usbAudioChoice = ui.toggle(audioCard.rows, "Play in the car", prefs.usbPlaybackAudio) { checked ->
            if (!applyingAccessChoice && !accessChoiceLocked() && prefs.useDelegated) {
                prefs.usbPlaybackAudio = checked
                renderAccessControls()
            }
        }
        autoMusicChoice = ui.toggle(audioCard.rows, "Resume music", prefs.autoMusicPlayback,
            "Continues what was playing once the car is connected") { prefs.autoMusicPlayback = it }
        equalizerRow = ui.navigation(audioCard.rows, "Equalizer") { startActivity(Intent(this, EqualizerActivity::class.java)) }
        audioSyncRow = ui.choice(audioCard.rows, "Sound and picture in sync") { showReceiverAudioTiming() }
        voiceRow = ui.choice(audioCard.rows, "Voice search") { chooseVoiceLanguage() }
        microphoneRow = ui.choice(audioCard.rows, "Microphone") { chooseMicrophone() }
        speakChoice = ui.toggle(audioCard.rows, "Speak instead of typing", prefs.voiceOnTap,
            "Tap a text field in the car and speak. The keyboard is one tap away. Never for passwords") {
            if (!applyingAccessChoice) { prefs.voiceOnTap = it; com.headswap.desk.embed.EmbeddedSessionRegistry.barChanged() }
        }
        renderVoiceSearch()

        val messages = settingsNavigator.subpage("messages", "Calls and notifications", "", R.drawable.ic_bell,
            "call answer decline hang up messenger whatsapp notification message reply privacy text", "Calls on the car screen", "Notifications on the car screen", "Show who writes and what")
        val messageRows = ui.card(messages).rows
        carCallsChoice = ui.toggle(messageRows, "Calls on the car screen", prefs.carCalls) { if (!applyingAccessChoice) { prefs.carCalls = it; messagesChanged() } }
        noticesChoice = ui.toggle(messageRows, "Notifications on the car screen", prefs.huNotificationsEnabled) {
            if (!applyingAccessChoice) { prefs.huNotificationsEnabled = it; messagesChanged() } }
        noticeTextChoice = ui.toggle(messageRows, "Show who writes and what", prefs.noticeText,
            "Off: the car shows only which app has something new") { if (!applyingAccessChoice) { prefs.noticeText = it; messagesChanged() } }
        renderMessages()

        val phone = settingsNavigator.subpage("phone-display", "Phone screen", "", R.drawable.ic_phone_device, "brightness idle timeout sleep dim curtain lock locked dark black battery pin power button", "Turn off while connected")
        phoneSleep = ui.status(ui.section(phone))
        phoneLockCard = ui.card(phone)
        ui.navigation(phoneLockCard.rows, "Apps go on when locked", "One switch in Android's lock settings") { explainLaterLock() }
        phoneScreenCard = ui.card(phone)
        panelControlChoice = ui.toggle(phoneScreenCard.rows, "Turn off while connected", prefs.desktopPanelControl,
            "Saves the battery. Double-tap the phone to wake it") { checked ->
            if (!applyingAccessChoice && !accessChoiceLocked()) {
                prefs.desktopPanelControl = checked
                phoneIdle.refresh()
                renderAccessControls()
            }
        }
        idleModeChoice = ui.choice(phoneScreenCard.rows, "How") {
            val modes = listOf(PhoneIdleMode.PANEL, PhoneIdleMode.CURTAIN)
            ui.choose("How to turn it off", listOf(
                DesktopSetupViews.Option(PhoneIdleMode.PANEL.label, "The screen is really off"),
                DesktopSetupViews.Option(PhoneIdleMode.CURTAIN.label, if (Settings.canDrawOverlays(this)) "A black page over every app. Works on every phone"
                    else "A black page while NewEra is open. Works on every phone")),
                modes.indexOf(prefs.phoneScreenMode)) { index ->
                prefs.phoneScreenMode = modes[index]
                phoneIdle.refresh()
                renderAccessControls()
            }
        }
        idleTimeoutChoice = ui.choice(phoneScreenCard.rows, "When") {
            val choices = PhoneIdleTimeout.entries
            ui.choose("When to turn it off", choices.map { DesktopSetupViews.Option(idleLabel(it), if (it == PhoneIdleTimeout.SYSTEM) "As set in Android" else "") } +
                DesktopSetupViews.Option("Only by hand", "With the button on the home screen"),
                if (prefs.phoneTimerEnabled) prefs.phoneIdleTimeout.ordinal else choices.size) { index ->
                prefs.phoneTimerEnabled = index < choices.size
                if (index < choices.size) prefs.phoneIdleTimeout = choices[index]
                phoneIdle.refresh()
                renderPhoneScreenControl()
            }
        }
        overlayRow = ui.navigation(phoneScreenCard.rows, "Allow over other apps", "Now it goes dark only while NewEra is open") {
            RestrictedSettings.request(this, RestrictedSettings.Access.OVERLAY)
        }

        val hud = settingsNavigator.subpage("cluster", "Instrument cluster", "", R.drawable.ic_gauge, "hud maps directions speedometer",
            "Navigation prompts", "Street names", "Notifications of your apps")
        clusterPage = ClusterPage(this, ui, hud, clusterPrefs, ::hasNotificationAccess, notificationSettings = {
            openNotificationSettings(Intent(Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS), Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS,
                "Open app notification settings on the phone and allow notifications for your navigation app.")
        }) { renderAccessControls() }
    }

    private fun buildCallSettings() {
        val page = settingsNavigator.subpage("calls", "Calls and Bluetooth", "", R.drawable.ic_bluetooth,
            "phone calls bluetooth hands-free handsfree speaker microphone dialer dial answer end phone app headphones car pair connect choose",
            "Car for calls", "Bluetooth", "Phone call permission", "Tell the head unit about calls")
        val top = ui.section(page)
        callsStatus = ui.status(top)
        callsConnect = ui.button(top, "Connect my car", DesktopSetupViews.Emphasis.PRIMARY) { callsAction() }
        callsAnew = ui.button(top, "Pair it anew", DesktopSetupViews.Emphasis.QUIET) { pairAnew() }
        val bluetooth = ui.card(page)
        myCarRow = ui.navigation(bluetooth.rows, "Car for calls", icon = R.drawable.ic_car) { chooseMyCar() }
        callsBluetoothRow = ui.navigation(bluetooth.rows, "Bluetooth", icon = R.drawable.ic_bluetooth) { connectCalls(explain = false) }
        carBluetoothRow = ui.toggle(bluetooth.rows, "Connect my car by itself", prefs.carBluetooth,
            "Also turns Bluetooth on when the car screen starts") { on -> prefs.carBluetooth = on }
        bluetooth.footer("While the car screen is used, NewEra connects the Bluetooth of your car and brings it back when it is lost. If the head unit says over the cable who it is, NewEra tells it that the phone is ready and begins to pair. You confirm it once.")
        val access = ui.card(page)
        callsRow = ui.navigation(access.rows, "Phone call permission") { requestCallPermission() }
        callsToCarRow = ui.navigation(access.rows, "Tell the head unit about calls") { chooseCallsToCar() }
        access.footer("To call from the car, open the phone app of your phone there, like every other app. NewEra reads no contacts and no list of calls.")
    }

    /** Counts from the next ring on, and for a call that goes on. */
    private fun chooseCallsToCar() {
        val all = com.headswap.desk.aa.CallsToCar.entries
        val stored = AaPrefs(this)
        ui.choose("Tell the head unit about calls", all.map {
            DesktopSetupViews.Option(it.label, when (it) {
                com.headswap.desk.aa.CallsToCar.AUTOMATIC -> "Only head units that are known to need it. The others know it from their Bluetooth"
                com.headswap.desk.aa.CallsToCar.ALWAYS -> "Try it if the other side does not hear you during a call. Works with CarLife"
                com.headswap.desk.aa.CallsToCar.NEVER -> "If the head unit mutes or hides something during a call that it should not"
            })
        }, all.indexOf(stored.callsToCar)) { index ->
            stored.callsToCar = all[index]
            renderCarCalls()
        }
    }

    /** [known]: paired and can be the car. [stranger]: the head unit has said who it is, and this phone is not paired with it. */
    private class CarsNow(val known: List<com.headswap.desk.link.bt.BtDevice> = emptyList(), val stranger: String? = null, val mine: String? = null)

    private fun carsNow(): CarsNow {
        val now = android.os.SystemClock.elapsedRealtime()
        if (carsNowAt == 0L || now - carsNowAt > 5_000) {
            carsNowAt = now
            val mine = CarReach.mine(this)
            val known = CarReach.known(this)
            carsNow = CarsNow(known, if (known.isEmpty()) CarReach.toPair(this) else null,
                known.firstOrNull { com.headswap.desk.link.car.CarMac.same(it.address, mine) }?.name)
        }
        return carsNow
    }

    /** The car that NewEra could call now. Empty without the activation: only Android's own settings can do it then. */
    private fun carToCall(): List<com.headswap.desk.link.bt.BtDevice> =
        if (calls.status.state != CarCallPolicy.State.ALONE || !CarReach.ready(this)) emptyList() else carsNow().known

    private fun callsAction() {
        val now = calls.status
        val cars = carsNow()
        when {
            now.state == CarCallPolicy.State.OFF -> connectCalls(explain = false)
            now.state == CarCallPolicy.State.OTHER && now.address.isNotEmpty() -> takeAsMyCar(now.address)
            CarReachState.now == CarReachState.Now.CALLS_OFF && carToCall().isNotEmpty() -> turnCallsOn(carToCall().first())
            now.state != CarCallPolicy.State.ALONE || carToCall().isNotEmpty() -> connectCar()
            cars.known.isNotEmpty() -> openBluetoothSettings()
            cars.stranger != null -> pairCar(cars.stranger)
            else -> chooseMyCar()
        }
    }

    private fun takeAsMyCar(address: String?) {
        CarReach.choose(this, address)
        carsNowAt = 0L
        calls.again()
        if (address != null && calls.status.state == CarCallPolicy.State.ALONE && carToCall().isNotEmpty()) connectCar()
        renderCarCalls()
    }

    /** Many head units do not say that they are a car, so nobody but the person can know it. */
    private fun chooseMyCar() {
        if (!BluetoothSwitch.mayAsk(this)) { requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQUEST_BLUETOOTH); return }
        if (!BluetoothSwitch.isOn(this)) return connectCalls(explain = false)
        val paired = BtDevices.paired(this)
        if (paired.isEmpty()) return openBluetoothSettings()
        val mine = CarReach.mine(this)
        Sheet.Builder(this).setTitle("Which one is your car?")
            .setMessage("If your car is not in the list, pair it with this phone first.")
            .setChoices(listOf(Sheet.Item("Find it by itself", "Takes what calls itself a car")) + paired.map { Sheet.Item(it.name, BtKind.title(it.deviceClass)) },
                paired.indexOfFirst { com.headswap.desk.link.car.CarMac.same(it.address, mine) } + 1) { _, index ->
                takeAsMyCar(if (index == 0) null else paired[index - 1].address)
            }
            .setNegativeButton("Cancel", null).setPositiveButton("Pair a car") { _, _ -> openBluetoothSettings() }.show()
    }

    private fun carPaired() {
        carsNowAt = 0L
        if (calls.status.state == CarCallPolicy.State.ALONE && carToCall().isNotEmpty()) connectCar()
    }

    private fun pairCar(address: String) {
        CarReachState.tell(CarReachState.Now.PAIRING)
        CarReach.pair(applicationContext, address, ::pairingBegun)
    }

    private fun pairingBegun(begun: Boolean) {
        carsNowAt = 0L
        if (!begun) { CarReachState.tell(CarReachState.Now.IDLE); openBluetoothSettings(); return }
        callsStatus.view.postDelayed({ if (CarReachState.now == CarReachState.Now.PAIRING) CarReachState.tell(CarReachState.Now.IDLE) }, 90_000)
    }

    private fun connectCar() {
        val cars = carToCall()
        if (cars.isEmpty()) return connectCalls(explain = false)
        if (CarReachState.now == CarReachState.Now.CONNECTING) return
        CarReachState.tell(CarReachState.Now.CONNECTING)
        CarReach.call(applicationContext, cars, forCalls = true) { there ->
            if (there) CarReachState.tell(CarReachState.Now.CONNECTED) else CarReach.why(applicationContext, cars.first()) { CarReachState.tell(it) }
        }
    }

    /** The switch "Phone calls" of this car in Android's own settings. */
    private fun turnCallsOn(car: com.headswap.desk.link.bt.BtDevice) {
        CarReachState.tell(CarReachState.Now.CONNECTING)
        CarReach.calls(applicationContext, car.address, turnOn = true) { allowed ->
            CarReachState.tell(CarReachState.Now.IDLE)
            if (allowed == true) connectCar() else openBluetoothSettings()
        }
    }

    /** The phone and the car have to forget each other, and the half in the car only the person can do. */
    private fun pairAnew() {
        val car = carToCall().firstOrNull() ?: return openBluetoothSettings()
        Sheet.Builder(this).setTitle("Pair ${car.name} anew?")
            .setMessage("1. Open the Bluetooth menu of the car and delete this phone there.\n\n2. Let the car look for a new phone.\n\n3. Tap “Pair anew” here, and confirm the number on the phone and in the car.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Pair anew") { _, _ ->
                CarReachState.tell(CarReachState.Now.PAIRING)
                CarReach.pairAnew(applicationContext, car.address, ::pairingBegun)
            }.show()
    }

    private fun renderCarCalls() {
        if (!::carCallsRow.isInitialized) return
        val now = calls.status
        val alone = now.state == CarCallPolicy.State.ALONE
        val calling = alone && CarReachState.now == CarReachState.Now.CONNECTING
        val silent = alone && CarReachState.now == CarReachState.Now.NO_ANSWER
        val callsOff = alone && CarReachState.now == CarReachState.Now.CALLS_OFF
        val musicOnly = alone && CarReachState.now == CarReachState.Now.MUSIC_ONLY
        val reachable = carToCall().isNotEmpty()
        val pairing = alone && CarReachState.now == CarReachState.Now.PAIRING
        val stranger = alone && carsNow().stranger != null
        // Without the activation only Android itself can connect it.
        val byHand = alone && !reachable && carsNow().known.isNotEmpty()
        carCalls.visible(!wizardStep && !setupRemaining && now.state != CarCallPolicy.State.NONE)
        carCallsRow.summary(when (now.state) {
            CarCallPolicy.State.OFF -> "Bluetooth is off. Tap to turn it on"
            CarCallPolicy.State.ALONE -> if (pairing) "Confirm the pairing on your phone and in the car" else if (calling) "Connecting your car…"
                else if (silent) "Your car does not answer. Tap to see what helps" else if (callsOff) "“Phone calls” is off for your car. Tap to turn it on"
                else if (musicOnly) "Your car plays music, but takes no calls. Tap to see why" else if (stranger) "Your car is not paired yet. Tap to pair it"
                else if (reachable) "Your car is not connected. Tap to connect it" else if (byHand) "Your car is not connected. Tap to open Bluetooth"
                else "Your car is not connected. Tap to choose it"
            CarCallPolicy.State.OTHER -> "Calls use ${now.name}. Is that your car?"
            else -> if (now.name.isEmpty()) "Connected over Bluetooth" else "Connected to ${now.name}"
        })
        // The pages of the settings are built after the home page.
        if (!settingsShown || !::callsRow.isInitialized) return
        when (now.state) {
            CarCallPolicy.State.NONE -> callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.WARNING, "No Bluetooth", "This phone cannot bring calls to the car.")
            CarCallPolicy.State.OFF -> callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.WARNING, "Bluetooth is off",
                "The voice of a call reaches the car over Bluetooth only, also while NewEra is connected with the cable.")
            CarCallPolicy.State.ALONE -> if (pairing) callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.PROGRESS, "Pairing your car",
                "Confirm it on your phone, and on the car screen if it asks.")
            else if (calling) callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.PROGRESS, "Connecting your car", "This takes up to half a minute.")
            else if (silent) callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.WARNING, "Your car does not answer",
                "Check that Bluetooth is on in the car and that no other phone is connected to it, and try again. If that does not help, the car has probably forgotten this phone: pair it anew.")
            else if (callsOff) callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.WARNING, "“Phone calls” is off for your car",
                "Android has this switch for each Bluetooth device. NewEra can turn it on, and then connects your car.")
            else if (musicOnly) callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.WARNING, "Your car takes no calls",
                "It plays the music of this phone. Choose this phone for calls in the Bluetooth menu of the car. If another phone is connected there, disconnect it.")
            else if (reachable) callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.WARNING, "Your car is not connected for calls",
                "It is paired with this phone. NewEra can connect it now.")
            else if (byHand) callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.WARNING, "Your car is not connected for calls",
                "It is paired with this phone. Connect it under Bluetooth. After the activation NewEra does it by itself.")
            else if (stranger) callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.WARNING, "Your car is not paired yet",
                "NewEra knows where to find it. Let the car look for a phone and pair it once. From then on it connects by itself.")
            else callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.WARNING, "Your car is not connected for calls",
                "None of the paired devices says that it is a car. If yours is among them, choose it. If not, pair it first.")
            CarCallPolicy.State.OTHER -> callsStatus.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.WARNING, "Calls use ${now.name}",
                "It does not say that it is a car. If it is yours, tell NewEra, and it is connected by itself from then on.")
            CarCallPolicy.State.CAR -> callsStatus.show(R.drawable.ic_check, DesktopSetupViews.Tone.SUCCESS, "Calls use the car",
                "You hear and speak through ${now.name.ifEmpty { "the car" }}.")
        }
        callsConnect.visibility = if (now.state == CarCallPolicy.State.NONE || now.state == CarCallPolicy.State.CAR ||
            now.state == CarCallPolicy.State.OTHER && now.address.isEmpty()) View.GONE else View.VISIBLE
        callsConnect.text = if (now.state == CarCallPolicy.State.OFF) "Turn on Bluetooth" else if (now.state == CarCallPolicy.State.OTHER) "This is my car" else if (callsOff && reachable) "Turn on calls" else if (silent && reachable) "Try again" else if (reachable) "Connect my car" else if (byHand) "Open Bluetooth" else if (stranger) "Pair my car" else "Choose my car"
        callsConnect.isEnabled = !calling && !pairing
        callsAnew.visibility = if (silent && reachable) View.VISIBLE else View.GONE
        // While Bluetooth is off, the button above is the next step, and these rows have nothing to choose from.
        val on = now.state != CarCallPolicy.State.NONE && now.state != CarCallPolicy.State.OFF
        myCarRow.visible(on)
        myCarRow.summary(carsNow().mine ?: "Found by itself")
        callsBluetoothRow.visible(on)
        carBluetoothRow.visible(now.state != CarCallPolicy.State.NONE)
        callsBluetoothRow.summary("Pair, and see what is connected")
        callsRow.summary(if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED)
            "Allowed. The sound of your apps pauses during a call" else "Not allowed yet. The sound of your apps goes on during a call")
        callsToCarRow.summary(AaPrefs(this).callsToCar.label)
        settingsNavigator.summary("calls", when (now.state) {
            CarCallPolicy.State.OFF -> "Bluetooth is off"
            CarCallPolicy.State.CAR, CarCallPolicy.State.OTHER -> if (now.name.isEmpty()) "Through the car" else "Through ${now.name}"
            CarCallPolicy.State.ALONE -> "Car not connected over Bluetooth"
            CarCallPolicy.State.NONE -> "On the phone"
        })
    }

    /** What is missing for calls in the car, in one tap. Android itself asks before it turns Bluetooth on. */
    private fun connectCalls(explain: Boolean) {
        when (calls.status.state) {
            CarCallPolicy.State.OFF -> if (!BluetoothSwitch.mayAsk(this)) requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQUEST_BLUETOOTH)
                else if (!BluetoothSwitch.ask(this, REQUEST_BLUETOOTH)) openBluetoothSettings()
            CarCallPolicy.State.ALONE -> if (!explain) openBluetoothSettings()
                else if (CarReachState.now == CarReachState.Now.NO_ANSWER || CarReachState.now == CarReachState.Now.MUSIC_ONLY) openPage("calls") else callsAction()
            else -> if (explain) openPage("calls") else openBluetoothSettings()
        }
    }

    private fun openBluetoothSettings() {
        if (runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }.isFailure) runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun explainLaterLock() {
        Sheet.Builder(this).setTitle("Apps go on when you lock the phone").setMessage(PhoneSleepText.LATER)
            .setNegativeButton("Not now", null)
            .setPositiveButton("Open settings") { _, _ ->
                if (runCatching { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }.isFailure) runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            }.show()
    }

    private fun idleLabel(timeout: PhoneIdleTimeout) = if (timeout == PhoneIdleTimeout.SYSTEM) timeout.label else "After ${timeout.label}"

    private fun showReceiverAudioTiming() {
        val selected = ReceiverAudioCalibration.selected(this)
        if (selected == null) {
            Sheet.Builder(this).setTitle("Sound and picture in sync")
                .setMessage("This works automatically. After the first connection you can correct it here for your head unit.")
                .setPositiveButton("OK", null).show()
            return
        }
        val current = when { selected.ms == null -> 0; selected.ms > 0 -> 1; else -> 2 }
        ui.choose("Sound and picture in sync", listOf(
            DesktopSetupViews.Option("Automatic"),
            DesktopSetupViews.Option("The sound comes too early", "The sound waits for the picture"),
            DesktopSetupViews.Option("The sound comes too late", "While a video plays, the picture waits for the sound. A touch ends the wait at once."),
        ), current, "${if (selected.route.isEmpty()) "For your last connection." else "For your last connection, over ${selected.route}."} It doesn't apply to Bluetooth.") { index ->
            if (index == 0) {
                ReceiverAudioCalibration.set(this, selected, null)
                renderAccessControls()
            } else enterReceiverAudioTiming(selected, soundLate = index == 2)
        }
    }

    private fun enterReceiverAudioTiming(selected: ReceiverAudioCalibration.Selection, soundLate: Boolean) {
        val before = selected.ms?.let { if (soundLate) -it else it }?.takeIf { it >= 0 }
        val input = ui.field("").apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(4))
            setText((before ?: if (soundLate) 500 else 100).toString()); selectAll()
            contentDescription = if (soundLate) "Picture later, milliseconds" else "Sound later, milliseconds"
        }
        val alert = Sheet.Builder(this).setTitle(if (soundLate) "The sound comes too late" else "The sound comes too early")
            .setMessage("By how much? 0 to ${ReceiverAudioCalibration.MAX_MS} ms. Half a second is 500 ms.")
            .setView(ui.dialogColumn().apply { addView(input) }).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        alert.setOnShowListener {
            alert.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                val ms = input.text.toString().toIntOrNull()
                if (ms == null || ms !in 0..ReceiverAudioCalibration.MAX_MS) input.error = "Enter 0 to 2000 ms"
                else { ReceiverAudioCalibration.set(this, selected, if (soundLate) -ms else ms); alert.dismiss(); renderAccessControls() }
            }
        }
        alert.show()
    }

    private fun buildPermissionSettings() {
        val page = settingsNavigator.subpage("permissions", "Permissions", "", R.drawable.ic_shield, "notifications battery overlay display over other apps microphone calls bluetooth nearby access allow")
        allowEverything = ui.card(page)
        allowEverythingRow = ui.action(allowEverything.rows, "Allow everything", icon = R.drawable.ic_shield) { grantSheet.ask(missingGrants) }
        appPermissionList = ui.group(page)
        refreshPermissionList()
    }

    private fun refreshPermissionList() {
        if (!::appPermissionList.isInitialized) return
        appPermissionList.removeAllViews()
        DesktopPermissionList(this, ui).headswap(appPermissionList) { parent ->
            activationAccessRow = ui.permission(parent, "Desktop access") { openActivationSetup() }
            val access = DesktopAccess.isReady(this)
            activationAccessRow.update(access, "Opens apps on the car screen")
        }
    }

    private val notificationAccess = Glance(3_000) {
        runCatching {
            getSystemService(android.app.NotificationManager::class.java).isNotificationListenerAccessGranted(
                android.content.ComponentName(this, com.headswap.desk.cluster.ClusterNavigationListener::class.java))
        }.getOrDefault(false)
    }
    private fun hasNotificationAccess(): Boolean = notificationAccess()
    private val onWifi = Glance(1_000) { WirelessDebugging.onWifi(this) }
    private val usbPreferred = Glance(300) { WirelessCarLife.preferUsb(this) }
    /** The person was elsewhere, or has just tapped: what counts now is how it is, not how it was. */
    private fun lookAnew() { notificationAccess.forget(); onWifi.forget(); usbPreferred.forget() }

    private fun renderSettingsOverview() {
        if (!::settingsNavigator.isInitialized || !settingsShown) return
        settingsNavigator.summary("cluster", clusterPage.render())
        val listener = hasNotificationAccess()
        val battery = DesktopOnboardingActivity.batteryExempt(this)
        val notificationBlock = PhonePairingService.notificationBlock(this, needsCode = true)
        val missing = mutableListOf<String>()
        val usbRequired = DesktopUsbDebugging.required(this)
        val usbState = DesktopUsbDebugging.state(this)
        if (usbRequired && usbState == DesktopUsbDebuggingPolicy.State.DISABLED) missing += "USB debugging"
        if (notificationBlock != null) missing += "NewEra notifications"
        settingsNavigator.summary("permissions", when {
            missing.isNotEmpty() -> "Still needed: ${missing.joinToString(", ")}"
            !listener && (prefs.carCalls || prefs.huNotificationsEnabled) -> "Calls and messages need notification access"
            clusterPrefs.metaNavi && !listener -> "Navigation prompts need notification access"
            !battery -> "Unrestricted battery is recommended"
            else -> "All set"
        })
        val access = DesktopAccess.isReady(this)
        if (::activationAccessRow.isInitialized)
            activationAccessRow.update(access, "Opens apps on the car screen")
    }

    private fun openNotificationSettings(primary: Intent, fallback: String, instructions: String) {
        for (intent in listOf(primary, Intent(fallback))) {
            try {
                startActivity(intent)
                return
            } catch (_: android.content.ActivityNotFoundException) {
                // Some vendor Settings packages omit the more specific screen.
            } catch (_: SecurityException) {
                // The OEM may also expose a screen that only system apps can start.
            }
        }
        Sheet.Builder(this).setTitle("Notification settings").setMessage(instructions)
            .setPositiveButton("Close", null).show()
    }

    private fun openSettings(open: Boolean) {
        if (open && !settingsShown) settingsNavigator.reset()
        homePage.visibility = if (open) View.GONE else View.VISIBLE
        settingsFrame.visibility = if (open) View.VISIBLE else View.GONE
        reservePanel?.refresh()
        setTitle(if (open) "Settings" else "NewEra")
        // Settings widgets are skipped while hidden; bring them up to date before they are seen.
        if (open && ::connectButton.isInitialized) renderAccessControls()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (settingsShown) settingsNavigator.back() else super.onBackPressed()
    }

    private fun field(parent: LinearLayout, label: String, initial: String, id: Int, secret: Boolean = false,
        address: Boolean = false, legacyBusyControl: Boolean = true) = ui.field(label).apply {
        this.id = id
        contentDescription = label
        inputType = when {
            address -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            secret -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> InputType.TYPE_CLASS_NUMBER
        }
        filters = arrayOf(InputFilter.LengthFilter(if (address) 80 else if (secret) 6 else 5))
        setText(initial)
        isSaveEnabled = !secret
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
        // The phone activation prompt stays editable while its foreground worker is waiting.
        // Toggling enabled off/on during a status refresh dismisses Android's input connection.
        if (legacyBusyControl) inputViews.add(this)
    }


    private fun accessLabel(mode: DesktopAccessMode): String = when (mode) {
        DesktopAccessMode.COMPUTER -> "NewEra access"
        DesktopAccessMode.SHIZUKU -> "Shizuku"
        DesktopAccessMode.LEGACY_ADB -> "Built-in ADB (fallback)"
    }

    private fun chooseAccessMode() {
        if (accessChoiceLocked()) return
        val methods = ActivationMethod.entries
        ui.choose("Activation method", methods.map { DesktopSetupViews.Option(it.label, when (it) {
            ActivationMethod.WIFI -> "On this phone, with a code from Android"
            ActivationMethod.SHIZUKU -> "With the Shizuku app"
            ActivationMethod.COMPUTER -> "With a cable and one command"
        }) }, methods.indexOf(prefs.activationMethod)) { index ->
                val method = methods[index]
                if (accessChoiceLocked() || method == prefs.activationMethod) return@choose
                val backend = method.backend(prefs.desktopMode)
                if (backend == null) {
                    Sheet.Builder(this).setTitle("Samsung DeX")
                        .setMessage("For this profile, use Shizuku or Wi-Fi pairing. Activation from a computer is available for Android Desktop and components.")
                        .setPositiveButton("Got it", null).show()
                    return@choose
                }
                if (requireBackendHandoff(backend)) return@choose
                cancelContinuation()
                prefs.activationMethod = method
                manualAdbOpen = false
                renderAccessControls()
                showAccessSetup()
            }
    }

    private fun selectDesktopProfile(mode: Int, entry: DesktopComponentEntry?, mediaAllowed: Boolean) {
        if (accessChoiceLocked()) return
        if (requireBackendHandoff(prefs.accessModeFor(mode))) return
        if (entry == null) DesktopComponents.clear(this)
        else if (!DesktopComponents.select(this, entry, mediaAllowed)) {
            Sheet.Builder(this).setTitle("Component changed")
                .setMessage("Reopen the profile list and check the installed app's package and signature.")
                .setPositiveButton("Got it", null).show()
            return
        }
        selectedPanel = entry
        cancelContinuation()
        prefs.desktopMode = mode
        manualAdbOpen = false
        renderAccessControls()
        showAccessSetup()
    }

    private fun requireBackendHandoff(next: DesktopAccessMode): Boolean {
        if (!DesktopBackendTransitionPolicy.requiresActivationEnd(DelegatedDesktopAccess.ownsActivation,
                prefs.accessMode, next)) return false
        showBackendHandoff(next)
        return true
    }

    private fun showBackendHandoff(next: DesktopAccessMode) {
        Sheet.Builder(this).setTitle("Switching to ${accessLabel(next)}")
            .setMessage("First end the current activation. NewEra releases the desktop service. Then choose again.")
            .setPositiveButton("End access") { _, _ -> finishActivationForBackendChange() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun finishActivationForBackendChange() {
        if (accessChoiceLocked() || !DelegatedDesktopAccess.ownsActivation) return
        if (DelegatedDesktopAccess.requestStop()) {
            Reactivation.endedOnPurpose(applicationContext)
            endingComputerAccess = true
            cancelContinuation()
            val recovery = if (IndependentRecoveryAccess.hasManagedState(this))
                " NewEra's own additional debugging will be closed if its owner is verified. If the restore isn't confirmed, a message about unfinished setup will remain on the next launch." else ""
            showState("Ending NewEra access…", "The desktop is being released.$recovery", busy = true)
            renderAccessControls()
        }
    }

    private fun numberField(label: String, value: Int, maxDigits: Int) = ui.field(label).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(InputFilter.LengthFilter(maxDigits))
        setText(value.toString())
        selectAll()
    }

    /** While the car shows the picture, another size of it is taken at once. In CarLink it counts from the next connection. */
    private fun pictureChangeable() = !accessChoiceLocked() || CarLifeState.running && LivePicture.takesSize
    private fun qualityChangeable() = !accessChoiceLocked() || CarLifeState.running && LivePicture.takesQuality

    private fun changeQuality(mbps: Int) {
        prefs.desktopBitrateMbps = mbps
        LivePicture.quality(mbps)
    }

    private fun changeResolution(change: (DexPrefs) -> Unit) {
        val own = DexPrefs(applicationContext) // The way back must work after this page is gone.
        val (resolution, width, height) = Triple(own.desktopResolution, own.customDesktopWidth, own.customDesktopHeight)
        change(own)
        if (!CarLifeState.running || !LivePicture.takesSize) return
        val shown = CarLifeState.videoMode ?: return
        val next = CarScreen.chosen(own, clusterPrefs)
        LivePicture.size(own.desktopVideoSelection())
        if (next.width == shown.outW && next.height == shown.outH) return
        LivePicture.tryOut {
            own.restoreResolution(resolution, width, height)
            LivePicture.size(own.desktopVideoSelection())
        }
        askAboutThePicture()
    }

    private var pictureQuestion: Sheet? = null
    private val pictureCountdown = object : Runnable {
        override fun run() {
            val sheet = pictureQuestion ?: return
            if (!LivePicture.onTrial) { sheet.dismiss(); renderAccessControls(); return }
            sheet.setMessage("It changes now. If the car shows nothing, do nothing: the last size comes back in ${LivePicture.secondsLeft} s.")
            main.postDelayed(this, 250)
        }
    }

    /** See [LivePicture]. Comes again when this page does. */
    private fun askAboutThePicture() {
        if (!LivePicture.onTrial || pictureQuestion?.isShowing == true) return
        pictureQuestion = Sheet.Builder(this).setTitle("Does the car show the new picture?").setMessage("It changes now.")
            .setPositiveButton("Yes, keep it") { _, _ -> LivePicture.keep() }
            .setNegativeButton("Change back") { _, _ -> LivePicture.revert() }
            .setCancelable(false)
            .setOnDismissListener { pictureQuestion = null; main.removeCallbacks(pictureCountdown); if (!isDestroyed) renderAccessControls() }
            .show()
        main.post(pictureCountdown)
    }

    private fun showCustomResolution() {
        val width = numberField("Width, pixels", prefs.customDesktopWidth, 5)
        val height = numberField("Height, pixels", prefs.customDesktopHeight, 5)
        val fields = ui.dialogColumn().apply {
            ui.text(this, "Wide or upright: the longer side ${DesktopGeometryPolicy.MIN_LONG}–${DesktopGeometryPolicy.MAX_LONG}, the shorter one " +
                "${DesktopGeometryPolicy.MIN_SHORT}–${DesktopGeometryPolicy.MAX_SHORT}, both even. With the numbers of your car's screen, the picture fills it.")
            addView(width)
            addView(height)
        }
        val dialog = Sheet.Builder(this).setTitle("Custom resolution")
            .setView(fields).setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                if (!pictureChangeable()) { dialog.dismiss(); renderAccessControls(); return@setOnClickListener }
                val w = width.text.toString().toIntOrNull()
                val h = height.text.toString().toIntOrNull()
                val sides = DesktopGeometryPolicy.MIN_SHORT..DesktopGeometryPolicy.MAX_LONG
                for ((field, side) in listOf(width to w, height to h)) if (side == null || side !in sides || side % 2 != 0) {
                    field.error = "Enter an even number from ${sides.first} to ${sides.last}"; return@setOnClickListener
                }
                if (w == null || h == null) return@setOnClickListener
                if (!DesktopGeometryPolicy.accepts(w, h)) {
                    height.error = "The longer side ${DesktopGeometryPolicy.MIN_LONG}–${DesktopGeometryPolicy.MAX_LONG}, the shorter one " +
                        "${DesktopGeometryPolicy.MIN_SHORT}–${DesktopGeometryPolicy.MAX_SHORT}"; return@setOnClickListener
                }
                if (!DesktopEncoderSupport.encodes(w, h)) { height.error = "This phone cannot send a picture of this size"; return@setOnClickListener }
                dialog.dismiss()
                changeResolution { it.setCustomDesktopSize(w, h) }
                renderAccessControls()
            }
        }
        dialog.show()
    }

    private fun showCustomBitrate() {
        val value = numberField("Mbps", prefs.desktopBitrateMbps, 2)
        val fields = ui.dialogColumn().apply {
            ui.text(this, "A whole number from 1 to 20 Mbps. The frame rate adjusts automatically. The actual bitrate may be lower depending on the head unit and connection.")
            addView(value)
        }
        val dialog = Sheet.Builder(this).setTitle("Custom video bitrate")
            .setView(fields).setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                if (!qualityChangeable()) { dialog.dismiss(); renderAccessControls(); return@setOnClickListener }
                val mbps = value.text.toString().trim().toIntOrNull()
                if (mbps == null || mbps !in 1..20) {
                    value.error = "Enter a whole number from 1 to 20"; return@setOnClickListener
                }
                changeQuality(mbps)
                dialog.dismiss()
                renderAccessControls()
            }
        }
        dialog.show()
    }

    private fun showCustomDensity() {
        val now = CarScreen.of(prefs, clusterPrefs).dpi
        val before = prefs.desktopDensity to prefs.interfaceSize
        val value = numberField("DPI", prefs.desktopDensity.takeIf { it > 0 } ?: now, 4)
        fun entered() = value.text.toString().toIntOrNull()?.takeIf { it in DesktopGeometryPolicy.MIN_DENSITY..DesktopGeometryPolicy.MAX_DENSITY }
        val apply = Runnable { entered()?.let { if (sizeChangeable() && it != prefs.desktopDensity) { prefs.desktopDensity = it; sizeChanged(); renderAccessControls() } } }
        fun step(larger: Boolean) {
            value.error = null
            value.setText(com.headswap.desk.desktop.SizeSteps.dpi(value.text.toString().toIntOrNull() ?: now, larger).toString())
            value.setSelection(value.text.length)
            // Several quick taps are one change on the car screen.
            main.removeCallbacks(apply)
            main.postDelayed(apply, 350)
        }
        val fields = ui.dialogColumn().apply {
            ui.text(this, "From 96 to 640 DPI. A higher number means larger text and buttons. Now it is $now. The phone keeps its own size. " +
                "While the car is connected, each tap shows there at once.")
            addView(LinearLayout(context).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                ui.iconButton(this, R.drawable.desktop_minus, "Smaller") { step(false) }
                addView(value, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = ui.dp(8); marginEnd = ui.dp(8) })
                ui.iconButton(this, com.newera.launcher.R.drawable.nl_plus, "Larger") { step(true) }
            })
        }
        var kept = false
        val dialog = Sheet.Builder(this).setTitle("Custom interface size")
            .setView(fields).setPositiveButton("Save", null).setNegativeButton("Cancel", null)
            .setOnDismissListener {
                main.removeCallbacks(apply)
                if (!kept && (prefs.desktopDensity to prefs.interfaceSize) != before) {
                    if (before.first > 0) prefs.desktopDensity = before.first else prefs.interfaceSize = before.second
                    sizeChanged()
                }
                if (!isDestroyed) renderAccessControls()
            }.create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
                if (entered() == null) { value.error = "Enter a number from 96 to 640"; return@setOnClickListener }
                main.removeCallbacks(apply)
                apply.run()
                kept = true
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    /** Text and buttons can take another size on a running car screen. Everything else about the picture belongs to one connection. */
    private fun sizeChangeable() = !accessChoiceLocked() || CarLifeState.running && com.headswap.desk.embed.EmbeddedSessionRegistry.takesDensity

    private fun sizeChanged() {
        if (!CarLifeState.running || !com.headswap.desk.embed.EmbeddedSessionRegistry.takesDensity) return
        LivePicture.size(prefs.desktopVideoSelection()) // Another shape of the picture later keeps this size of text.
        com.headswap.desk.embed.EmbeddedSessionRegistry.changeDensity(CarScreen.of(prefs, clusterPrefs).dpi) { changed ->
            if (!changed) runOnUiThread {
                if (!isDestroyed) android.widget.Toast.makeText(this, "The new size applies from the next connection", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun beginShizuku(explicit: Boolean) {
        if (!canBeginWork()) return
        prepareAttempt(explicit)
        when (val status = DexPrivilegeAccess.status(this)) {
            DexPrivilegeAccess.Status.READY -> readyWithDesktop()
            DexPrivilegeAccess.Status.PERMISSION_REQUIRED -> {
                showShizukuSetup(status)
                if (!explicit) return
                shizukuPermissionToken = flow.token
                showState("Allow NewEra in Shizuku", "Answer the request. The connection then continues by itself.", busy = true)
                try { DexPrivilegeAccess.requestPermission(REQUEST_SHIZUKU) }
                catch (_: Exception) {
                    shizukuPermissionToken = null
                    showShizukuSetup(DexPrivilegeAccess.status(this))
                }
            }
            else -> showShizukuSetup(status)
        }
    }

    /** Every backend prepares its access first; only this continuation chooses a transport. */
    private fun readyWithDesktop() {
        if (!visible || stopped) return
        if (!DesktopAccess.isReadyForProjection(this)) { showAccessSetup(); return }
        if (wizardStep) {
            showState("NewEra is active", "Finish setup, then connect the car.")
            return
        }
        if (!Actions.mayStart(this)) { showIdle(); return }
        setup.visibility = View.GONE
        shizukuSetup.visibility = View.GONE
        armed = true
        // No local ADB work is needed after activation, irrespective of the CarLife transport.
        if (!WirelessCarLife.preferUsb(this)) {
            if (retryUsbPermission && WirelessCarLife.missingPermissions(this).isNotEmpty()) {
                armed = false
                WirelessCarLife.start(this)
                return
            }
            if (WirelessCarLife.startReady(this, explicit = Actions.hasManualConnectionRequest())) {
                monitorBridge = true
                bridgeStartedAt = SystemClock.elapsedRealtime()
                showState("Connecting over Wi-Fi…", "Open CarLife or CarLink on the head unit.", busy = true)
            } else {
                armed = false
                showState("Set up the wireless head unit", WirelessCarLife.unavailableReason(this) ?: CarLifeState.status)
            }
        } else scanUsb(retryUsbPermission)
    }

    private fun beginDelegated(explicit: Boolean) {
        if (!canBeginWork()) return
        prepareAttempt(explicit)
        if (prefs.desktopMode == DesktopModePolicy.SAMSUNG_DEX) {
            showState("Choose Android Desktop", "NewEra access without Shizuku doesn't support Samsung DeX yet. Change the desktop profile.")
            return
        }
        if (DelegatedDesktopAccess.isReady(this)) readyWithDesktop() else {
            showDelegatedSetup()
            if (explicit) openActivationSetup()
        }
    }

    private fun showAccessSetup() {
        when {
            prefs.useDelegated -> showDelegatedSetup()
            prefs.useShizuku -> showShizukuSetup(DexPrivilegeAccess.status(this))
            else -> showSetup()
        }
    }

    private fun showDelegatedSetup() {
        setup.visibility = View.GONE
        shizukuSetup.visibility = View.GONE
        showIdle()
    }

    private fun openActivationSetup() {
        setupRequested = true
        openSettings(true)
        if (intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false)) settingsNavigator.openEntry("activation")
        else settingsNavigator.open("activation")
        renderAccessControls()
    }

    private fun wizardCanFinish(): Boolean = DesktopOnboardingPolicy.canComplete(prefs.initialSetupReviewed,
        wizardProfileAvailable, if (prefs.useDelegated) DesktopAccess.activationSetupComplete(this) else DesktopAccess.isReadyForProjection(this))

    private fun returnToCarScreens() {
        prefs.initialSetupStep = 0
        startActivity(Intent(this, DesktopOnboardingActivity::class.java))
        finish()
    }

    private fun settingsNavigatorOpenPermissions() = openPermissionSettings()

    private fun openPermissionSettings() {
        openSettings(true)
        if (intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false)) settingsNavigator.openEntry("permissions")
        else settingsNavigator.open("permissions")
        renderSettingsOverview()
    }

    private fun showComputerActivationHelp() {
        if (accessChoiceLocked() || requireBackendHandoff(DesktopAccessMode.COMPUTER)) return
        if (ActivationMethod.COMPUTER.backend(prefs.desktopMode) == null) return
        prefs.activationMethod = ActivationMethod.COMPUTER
        openActivationSetup()
    }

    private fun cancelPhoneActivation() {
        PhonePairingService.snapshot.attempt?.let { PhonePairingService.cancel(this, it) }
        if (PhonePairingService.active) showState("Activation on the phone", PhonePairingService.snapshot.message, busy = true)
        renderAccessControls()
    }

    private fun beginPhoneActivation() {
        lookAnew()
        if (canRetryFailedProjection()) {
            stopProjectionForActivation()
            return
        }
        if (!canStartPhoneActivation()) return
        // First of all: the notifications of NewEra lead through Android's pages.
        if (!prefs.hasPaired && !notificationsAsked && !mayNotify()) {
            askForNotifications { beginPhoneActivation() }
            return
        }
        val needsCode = !prefs.hasPaired && !DelegatedDesktopAccess.isReady(this)
        if (needsCode && asksToReadCode()) { askToReadCode { it.beginPhoneActivation() }; return }
        val step = activationBlocker()
        when (step) {
            ActivationStepsPolicy.Step.DEVELOPER_OPTIONS -> {
                if (AutomaticPairing.ready(this)) settingsTrip.start(step, *ActivationHelp.aboutPhone)
                else ActivationHelp.developerOptions(this, { settingsTrip.start(step, *ActivationHelp.aboutPhone) }) { renderAccessControls(); beginPhoneActivation() }
                return
            }
            ActivationStepsPolicy.Step.WIFI -> { settingsTrip.start(step, *ActivationHelp.wifi); return }
            else -> Unit
        }
        if (DesktopUsbDebugging.confirmedMissing(this)) {
            Sheet.Builder(this).setTitle("Turn on USB debugging")
                .setMessage(DesktopUsbDebugging.MISSING)
                .setNegativeButton("Later", null)
                .setPositiveButton("Open settings") { _, _ -> openDebugSettings() }.show()
            return
        }
        if (DesktopActivationCoordinator.currentStep(this) == DesktopReadinessPolicy.Step.RECONFIGURATION_REQUIRED) {
            showState("Access needs updating", "New features need extra permissions. End the current access below, then activate again.")
            return
        }
        startNotificationActivation(openSettings = activationNeedsDebugSettings())
    }

    /** Not once more after "Enter the code by hand", and not where Android lets NewEra switch its reader on. */
    private fun asksToReadCode(): Boolean = !AutomaticPairing.byHand && !AutomaticPairing.ready(this)

    /** One question before Android's pages. [then] gets the page that is there after them: this one may be gone by then. */
    private fun askToReadCode(then: (DexSetupActivity) -> Unit) {
        val missing = PhoneGrants.missing(this)
        grantSheet.askForAutomatic(missing) {
            prefs.readerAgreed = true
            prefs.agreedGrants = missing.map { it.name }.toSet()
            renderAccessControls()
            if (AutomaticPairing.ready(this)) main.post { if (visible) then(this) }
            else RestrictedSettings.request(this, RestrictedSettings.Access.PAIRING) { activity, on ->
                val page = activity as? DexSetupActivity ?: return@request
                AutomaticPairing.byHand = !on
                // Called from onResume. The page has to be in front before it may open another one.
                page.main.post { if (page.visible) then(page) }
            }
        }
    }

    private fun getNewCode() {
        if (!canStartPhoneActivation()) return
        if (asksToReadCode()) askToReadCode { it.getNewCode() }
        else startNotificationActivation(openSettings = true, forcePair = true)
    }

    private fun restorationToAllow() = independentRecoveryApplicable() && prefs.activationMethod == ActivationMethod.WIFI &&
        !prefs.independentRecoveryWithoutWifi

    private fun allowRestoration() {
        if (!DesktopAccess.activationSetupComplete(this) || !canStartPhoneActivation()) return
        if (!restorationToAllow()) {
            if (IndependentRecoveryAccess.requested(this)) beginPhoneActivation()
            return
        }
        Sheet.Builder(this).setTitle(DriveWithoutWifi.TITLE)
            .setMessage(DriveWithoutWifi.QUESTION)
            .setNegativeButton("Not now", null)
            .setPositiveButton("Allow") { _, _ ->
                if (canStartPhoneActivation()) {
                    prefs.independentRecoveryWithoutWifi = true
                    beginPhoneActivation()
                }
            }.show()
    }

    /** Before the first drive, not after it: then there is Wi-Fi, and the car is not waiting. */
    private fun offerDriveWithoutWifiOnce() {
        if (prefs.withoutWifiAsked && !prefs.withoutWifiRefusalUntold || !restorationToAllow()) return
        val busy = !visible || !hasWindowFocus() || wizardStep || prefs.initialSetupInProgress || accessChoiceLocked() ||
            activationStopPending || PhonePairingService.active || phoneLaunchCommitted || workerBusy.get()
        if (prefs.withoutWifiRefusalUntold) {
            if (busy) return
            prefs.withoutWifiRefusalUntold = false
            Sheet.Builder(this).setTitle(DriveWithoutWifi.REFUSED_TITLE).setMessage(DriveWithoutWifi.REFUSED).setPositiveButton("OK", null).show()
            return
        }
        if (!DriveWithoutWifi.asks(paired = prefs.hasPaired, active = DesktopAccess.activationSetupComplete(this), reachable = onWifi(), busy = busy)) return
        prefs.withoutWifiAsked = true
        allowRestoration()
    }

    private fun mayNotify() = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun askForNotifications(then: () -> Unit) {
        notificationsAsked = true
        pairingPermissionAction = then
        // Android 17 asks about the local network as well. Together, neither of them interrupts the way later.
        requestPermissions(if (hasNetworkPermission()) arrayOf(Manifest.permission.POST_NOTIFICATIONS)
            else arrayOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_LOCAL_NETWORK), REQUEST_PAIRING_NOTIFICATIONS)
    }

    /** Activation opens Wireless debugging when a code is needed or nobody but the user can turn it on; otherwise it runs silently. */
    private fun activationNeedsDebugSettings(): Boolean = !DesktopActivationCoordinator.isReady(this) &&
        (!prefs.hasPaired || !PhonePairingService.wirelessDebuggingOn(this) && !WirelessDebugging.mayTurnOn(this))

    private fun activationFacts() = ActivationStepsPolicy.Facts(WirelessDebugging.developerOptions(this), onWifi(),
        WirelessDebugging.isOn(this), prefs.hasPaired, switchesItself = WirelessDebugging.mayTurnOn(this), readsCode = !AutomaticPairing.byHand)

    /** What has to be done in Android before an activation can begin; null while the present one still works. */
    private fun activationBlocker(): ActivationStepsPolicy.Step? =
        if (DelegatedDesktopAccess.isReady(this) || IndependentRecoveryAccess.recoveryEndpoint(this) != null) null
        else ActivationStepsPolicy.blocker(activationFacts())

    private fun grantsPossible(): Boolean = prefs.useDelegated && prefs.activationMethod == ActivationMethod.WIFI && prefs.hasPaired &&
        DelegatedDesktopAccess.isReady(this)

    private fun refreshGrants() {
        renderVoiceSearch()
        missingGrants = if (grantsPossible()) PhoneGrants.missing(this) else emptyList()
        if (::allowEverything.isInitialized) {
            allowEverything.visible(missingGrants.size > 1)
            allowEverythingRow.summary("One tap for the ${missingGrants.size} that are missing")
        }
        refreshPermissionList()
        renderSettingsOverview()
    }

    private fun startNotificationActivation(openSettings: Boolean, allowWithoutNotification: Boolean = false,
        forcePair: Boolean = false) {
        if (!canStartPhoneActivation()) return
        if (!forcePair && DesktopActivationCoordinator.isReady(this)) {
            prepareAttempt(explicit = false)
            PhonePairingService.start(this, allowWithoutNotification = allowWithoutNotification)
            observePhoneActivation(force = true)
            return
        }
        val needsCode = forcePair || !prefs.hasPaired
        val block = PhonePairingService.notificationBlock(this, needsCode)
        // Nothing has to be typed into a notification that NewEra answers itself.
        val inAppOnly = allowWithoutNotification || block != null && (!needsCode || AutomaticPairing.ready(this))
        if (!inAppOnly && !notificationsAsked && !mayNotify()) {
            askForNotifications { startNotificationActivation(openSettings, forcePair = forcePair) }
            return
        }
        if (!inAppOnly && block != null) {
            showPairingNotificationBlocked(block, openSettings, forcePair)
            return
        }
        withNetworkPermission {
            if (!visible || !canStartPhoneActivation()) return@withNetworkPermission
            prepareAttempt(explicit = false)
            prefs.newCodeNeeded = false
            if (PhonePairingService.start(this, forcePair, inAppOnly) == null) {
                PhonePairingService.notificationBlock(this, needsCode)?.let { showPairingNotificationBlocked(it, openSettings, forcePair) }
                return@withNetworkPermission
            }
            showState("Activation on the phone", if (openSettings) "NewEra leads through Android's pages." else "Checking saved access…", busy = true)
            if (openSettings) openDebugSettings()
        }
    }

    private fun showPairingNotificationBlocked(block: PairingNotificationBlock, openSettings: Boolean, forcePair: Boolean) {
        val reason = when (block) {
            PairingNotificationBlock.APP -> "NewEra notifications are turned off."
            PairingNotificationBlock.CODE_CHANNEL -> "The “Pairing code entry” channel is turned off."
            PairingNotificationBlock.PROGRESS_CHANNEL -> "The “NewEra activation” channel is turned off."
        }
        Sheet.Builder(this).setTitle("Pairing code entry")
            .setMessage("$reason Turn on notifications or continue by entering the code in the app. It's the same activation.")
            .setPositiveButton("Notification settings") { _, _ ->
                runCatching { startActivity(PhonePairingService.notificationSettings(this, block)) }
                    .onFailure { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
            }
            .setNegativeButton("Enter in app") { _, _ ->
                startNotificationActivation(openSettings, allowWithoutNotification = true, forcePair = forcePair)
            }.show()
    }

    private fun beginPhonePair() {
        val value = PairingReplyPolicy.code(phonePairCode.text)
        if (value == null) {
            phonePairCode.error = "Enter the 6-digit code"
            phonePairCode.requestFocus()
            return
        }
        val attempt = phoneReplyAttempt
        if (attempt != null && PhonePairingService.submitCode(this, attempt, value)) phonePairCode.text.clear()
        else phonePairCode.error = "This entry is already complete. Wait for the activation result."
    }

    private fun canStartPhoneActivation(): Boolean {
        if (!visible || activationStopPending || !prefs.useDelegated || prefs.activationMethod != ActivationMethod.WIFI || phoneLaunchCommitted || PhonePairingService.active) return false
        if (BridgeService.alive || DexState.running) {
            showState("Stop the connection first", "Stop the session with the button on the home screen, then repeat activation.")
            return false
        }
        if (workerBusy.get()) {
            showState("The previous operation is still finishing", "Wait for it to finish and tap “Activate” again.")
            return false
        }
        return true
    }

    /** A failed projection must not trap the user behind a disabled reactivation button. */
    private fun canRetryFailedProjection(): Boolean = visible && !endingComputerAccess && permissionAction == null && prefs.useDelegated &&
        prefs.activationMethod == ActivationMethod.WIFI && !activationStopPending &&
        !phoneLaunchCommitted && !PhonePairingService.active && !workerBusy.get() &&
        DexState.error != null && !desktopConnectionReady() && (BridgeService.alive || DexState.running)

    private fun stopProjectionForActivation() {
        cancelContinuation()
        activationStopPending = true
        Actions.stopBridge(this)
        val deadline = SystemClock.elapsedRealtime() + 5_000
        showState("Preparing reactivation…", "Ending the failed connection. Granted permissions are kept.", busy = true)
        main.post(object : Runnable {
            override fun run() {
                if (!activationStopPending || !visible || isDestroyed) return
                if (!BridgeService.alive && !DexState.running) {
                    activationStopPending = false
                    screenBusy = false
                    beginPhoneActivation()
                } else if (SystemClock.elapsedRealtime() >= deadline) {
                    activationStopPending = false
                    showState("The connection is still ending", "Wait for it to stop, then check the desktop again.")
                } else main.postDelayed(this, 100)
            }
        })
    }

    private fun confirmRestoreDebugMode() {
        if (accessChoiceLocked() || !DesktopActivationUiPolicy.showRepair(IndependentRecoveryAccess.snapshot(this).kind)) return
        Sheet.Builder(this).setTitle("Restore normal ADB mode?")
            .setMessage("The additional network ADB mode used by NewEra will be turned off. Debugging connections, including those from a computer and other apps, may be interrupted. Android's “Wireless debugging” setting will be kept. The desktop may require reactivation over Wi-Fi.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Restore normal mode") { _, _ -> restoreDebugMode() }.show()
    }

    private fun restoreDebugMode() {
        if (accessChoiceLocked() || !workerBusy.compareAndSet(false, true)) return
        val app = applicationContext
        restoringDebugMode = true
        showState("Restoring normal ADB mode…", "Wait for the additional port closure to be verified.", busy = true)
        worker.execute {
            val result = runCatching { IndependentRecoveryAccess.restoreExplicitly(app) }
            workerBusy.set(false)
            main.post {
                if (isFinishing || isDestroyed) return@post
                restoringDebugMode = false
                screenBusy = false
                result.fold(
                    onSuccess = { showState("Normal ADB mode restored", "The additional port is closed and driving without Wi-Fi is off. Android's “Wireless debugging” setting is kept. If needed, activate the desktop over Wi-Fi again.") },
                    onFailure = { showState("Mode restore not confirmed", it.message ?: "Couldn't confirm that normal mode was restored. Try again or restart the phone.") }
                )
                renderAccessControls()
            }
        }
    }

    private fun observePhoneActivation(force: Boolean = false): Boolean {
        if (!prefs.useDelegated) return false
        if (!PhonePairingService.active && PhonePairingService.resumeCommittedActivation(this, foreground = true)) {
            phoneLaunchCommitted = false
            showState("Checking desktop…", "Permissions granted. Checking the independent display and automatic restoration.", busy = true)
            return true
        }
        val attempt = PhonePairingService.snapshot
        activationProblem = null
        if (PhonePairingService.active) {
            phoneStatusSeen = ""
            phoneLaunchCommitted = attempt.phase == PhonePairingService.Phase.DISPATCHED
            showState("Activation on the phone", attempt.message, busy = true)
            return true
        }
        val status = PhoneActivationStatus.read(this)
        // The new process may already hold grants while its original launcher is still checking them.
        // Keep that exact transaction busy; do not offer a second activation in this interval.
        if (status.phase == PhoneActivationStatus.Phase.PENDING &&
            status.activationBinding != PhoneCommittedActivationPolicy.Binding.OTHER) {
            phoneLaunchCommitted = true
            showState("Enabling NewEra access…", "Checking the independent display launch. Activation will continue automatically.", busy = true)
            return true
        }
        val ready = DesktopAccess.activationSetupComplete(this)
        val baseReady = DelegatedDesktopAccess.isReady(this)
        // A receipt describes one earlier attempt. Live capabilities take precedence after restart.
        if (ready) {
            phoneLaunchCommitted = false
            if (!setupResumeScheduled && prefs.initialSetupInProgress && prefs.initialSetupStep == DesktopOnboardingActivity.ACTIVATION &&
                !intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false)) {
                setupResumeScheduled = true
                // Activation finished while the wizard was interrupted: finish setup here instead of
                // reopening the activation page on every launch.
                if (!wizardStep && completeInitialSetupIfReady()) return false
                startActivity(Intent(this, DesktopOnboardingActivity::class.java))
                return true
            }
            if (force || phoneStatusSeen != "live-ready") {
                phoneStatusSeen = "live-ready"
                cancelContinuation()
                showState("Ready to connect", "Connect the car using the selected method.")
                if (!setupRequested && !stopped && visible && !intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false)) readyWithDesktop()
                return true
            }
            return false
        }
        val liveStatus = activationUiStatus(ready)
        if (liveStatus.state == DesktopActivationUiPolicy.State.CONNECTED ||
            liveStatus.state == DesktopActivationUiPolicy.State.ACCESS_ACTIVE) {
            phoneLaunchCommitted = false
            val key = "live:${liveStatus.state}:${liveStatus.recovery}"
            if (force || phoneStatusSeen != key) {
                phoneStatusSeen = key
                showState(activationSummary(liveStatus), activationExplanation(liveStatus))
                return true
            }
            return false
        }
        if (attempt.phase == PhonePairingService.Phase.FAILED || attempt.phase == PhonePairingService.Phase.CANCELLED) {
            if (attempt.phase == PhonePairingService.Phase.FAILED) activationProblem = notCompleted(attempt.message)
            val key = "service:${attempt.attempt}:${attempt.phase}:${attempt.message}"
            if (force || phoneStatusSeen != key) {
                phoneStatusSeen = key
                phoneLaunchCommitted = false
                cancelContinuation()
                showState(if (attempt.phase == PhonePairingService.Phase.FAILED) "Activation not completed" else "Activation cancelled", attempt.message)
                return true
            }
            return false
        }
        if (baseReady) {
            phoneLaunchCommitted = false
            if (force || phoneStatusSeen != "live-access") {
                phoneStatusSeen = "live-access"
                showState("Desktop preparation not finished", "Permissions are saved. Open Activation and tap “Check desktop”.")
                return true
            }
            return false
        }
        if (status.phase == PhoneActivationStatus.Phase.FAILED &&
            PhoneHomeStatusPolicy.recent(status.startedElapsedMs, SystemClock.elapsedRealtime())) activationProblem = notCompleted(status.message)
        val key = "${status.phase}:${status.startedElapsedMs}:${status.message}"
        when (status.phase) {
            PhoneActivationStatus.Phase.PENDING -> {
                phoneLaunchCommitted = true
                showState("Enabling NewEra access…", "Android is giving NewEra its access. This takes a few seconds.", busy = true)
                return true
            }
            PhoneActivationStatus.Phase.FAILED -> if (force || phoneStatusSeen != key || phoneLaunchCommitted) {
                phoneStatusSeen = key
                phoneLaunchCommitted = false
                cancelContinuation()
                show(notCompleted(status.message), busy = false)
                return true
            }
            PhoneActivationStatus.Phase.READY, PhoneActivationStatus.Phase.IDLE -> {
                phoneLaunchCommitted = false
            }
        }
        return false
    }

    private fun notCompleted(reason: String) = PhoneHomeStatusPolicy.Message("Activation not completed", reason)

    private fun showShizukuSetup(status: DexPrivilegeAccess.Status, denied: Boolean = false) {
        setup.visibility = View.GONE
        shizukuSetup.visibility = if (status == DexPrivilegeAccess.Status.READY) View.GONE else View.VISIBLE
        shizukuManagerButton.updateText(if (status == DexPrivilegeAccess.Status.NOT_INSTALLED) "Install Shizuku" else "Open Shizuku")
        val instruction = when (status) {
            DexPrivilegeAccess.Status.NOT_INSTALLED -> "Install Shizuku from its official page, start it and return here."
            DexPrivilegeAccess.Status.NOT_RUNNING -> "Open Shizuku and start it. NewEra continues when you come back."
            DexPrivilegeAccess.Status.PERMISSION_REQUIRED -> if (denied) "Shizuku refused. Ask again under Settings → Activation." else "Shizuku asks whether NewEra may use it."
            DexPrivilegeAccess.Status.DENIED_PERMANENTLY -> "Open Shizuku → “Authorized apps” and allow NewEra. Then return here."
            DexPrivilegeAccess.Status.READY -> "The car screen starts by itself once the car is connected."
        }
        shizukuHelp.updateText(if (status == DexPrivilegeAccess.Status.NOT_INSTALLED)
            "Shizuku is a separate app and explains its own setup."
        else "Start Shizuku again after each phone restart.")
        val heading = when (status) {
            DexPrivilegeAccess.Status.NOT_INSTALLED -> "Shizuku required"
            DexPrivilegeAccess.Status.NOT_RUNNING -> "Start Shizuku"
            DexPrivilegeAccess.Status.PERMISSION_REQUIRED, DexPrivilegeAccess.Status.DENIED_PERMANENTLY -> "Allow NewEra in Shizuku"
            DexPrivilegeAccess.Status.READY -> "Shizuku ready"
        }
        showState(heading, instruction)
    }

    private fun openShizuku() {
        val intent = packageManager.getLaunchIntentForPackage(DexPrivilegeAccess.MANAGER_PACKAGE)
            ?: Intent(Intent.ACTION_VIEW, Uri.parse(DexPrivilegeAccess.DOWNLOAD_URL))
        try { startActivity(intent) }
        catch (_: Exception) { showState("Couldn't open Shizuku", "Open the Shizuku app on the phone and start the service.") }
    }

    private fun accessChoiceLocked(): Boolean = accessLock() != AccessLockPolicy.Lock.NONE

    /** Waiting for a cable ([armed] alone) holds nothing: what is chosen meanwhile counts for the connection that comes. */
    private fun accessLock(): AccessLockPolicy.Lock = AccessLockPolicy.lock(
        activating = activationStopPending || PhonePairingService.active || phoneLaunchCommitted || restoringDebugMode,
        connected = BridgeService.alive || DexState.running,
        busy = endingComputerAccess || screenBusy || monitorBridge || workerBusy.get() || restartAt != 0L,
        asking = permissionAction != null || shizukuPermissionToken != null)

    private fun independentRecoveryApplicable(): Boolean = Build.VERSION.SDK_INT >= 37 && prefs.useDelegated &&
        prefs.desktopMode != DesktopModePolicy.SAMSUNG_DEX

    private fun activationUiStatus(setupReady: Boolean = DesktopAccess.activationSetupComplete(this)): DesktopActivationUiPolicy.Status {
        val facts = if (prefs.useDelegated) DesktopActivationCoordinator.facts(this) else null
        val needsNewGrants = facts != null && facts.grants &&
            (prefs.usbPlaybackAudio && !facts.audio || prefs.desktopPanelControl && !facts.panel && !facts.panelUnsupported)
        return DesktopActivationUiPolicy.status(
            inProgress = restoringDebugMode || activationStopPending || PhonePairingService.active || phoneLaunchCommitted,
            committedBlocked = PhonePairingService.blocksProjectionForCommittedActivation(this),
            accessReady = DesktopAccess.isReady(this), needsNewGrants = needsNewGrants,
            hostMissing = facts != null && facts.hostRequired && !facts.host && !facts.hostReturns,
            projectionReady = desktopConnectionReady(), setupReady = setupReady,
            attemptFailed = !setupReady && PhonePairingService.snapshot.phase == PhonePairingService.Phase.FAILED,
            recoveryRequested = IndependentRecoveryAccess.requested(this),
            recoveryNeedsApply = facts?.modePending == true,
            recoveryNeedsVerification = facts?.recoveryNeedsVerification == true,
            usbDebuggingMissing = facts?.usbDebuggingMissing == true)
    }

    private fun activationSummary(status: DesktopActivationUiPolicy.Status): String = when (status.state) {
        DesktopActivationUiPolicy.State.ACTIVATING -> "Activating…"
        DesktopActivationUiPolicy.State.INCOMPLETE -> "Not finished"
        DesktopActivationUiPolicy.State.NEEDS_ACCESS -> "Not active"
        DesktopActivationUiPolicy.State.NEEDS_UPDATED_ACCESS -> "Needs to be renewed"
        DesktopActivationUiPolicy.State.DESKTOP_UNAVAILABLE -> "Car screen unavailable"
        DesktopActivationUiPolicy.State.CONNECTED -> "Connected to the car"
        DesktopActivationUiPolicy.State.READY -> "Ready to connect"
        DesktopActivationUiPolicy.State.ACCESS_ACTIVE -> "Desktop permissions granted"
        DesktopActivationUiPolicy.State.FAILED -> "Activation not completed"
        DesktopActivationUiPolicy.State.USB_DEBUGGING_REQUIRED -> "Turn on USB debugging"
    }

    private fun activationTone(status: DesktopActivationUiPolicy.Status) = when (status.state) {
        DesktopActivationUiPolicy.State.ACTIVATING -> DesktopSetupViews.Tone.PROGRESS
        DesktopActivationUiPolicy.State.CONNECTED, DesktopActivationUiPolicy.State.READY,
        DesktopActivationUiPolicy.State.ACCESS_ACTIVE -> DesktopSetupViews.Tone.SUCCESS
        DesktopActivationUiPolicy.State.FAILED -> DesktopSetupViews.Tone.ATTENTION
        else -> DesktopSetupViews.Tone.WARNING
    }

    private fun recoveryExplanation(status: DesktopActivationUiPolicy.Status): String = if (restorationToAllow())
        if (prefs.withoutWifiRefused) "Each drive needs Wi-Fi for a moment." else "Each drive needs Wi-Fi until you allow “${DriveWithoutWifi.TITLE}” below." else when (status.recovery) {
        DesktopActivationUiPolicy.Recovery.NEEDS_SETUP -> "Driving without Wi-Fi is not set up yet."
        DesktopActivationUiPolicy.Recovery.UNVERIFIED -> "The next connection will show whether the car screen comes back by itself."
        DesktopActivationUiPolicy.Recovery.NOT_REQUIRED, DesktopActivationUiPolicy.Recovery.READY -> ""
    }

    private fun activationExplanation(status: DesktopActivationUiPolicy.Status): String = when (status.state) {
        DesktopActivationUiPolicy.State.ACTIVATING -> stateMessage?.detail.orEmpty()
        DesktopActivationUiPolicy.State.INCOMPLETE -> "Permissions are saved. Tap “Check desktop” to finish preparing the screen."
        DesktopActivationUiPolicy.State.NEEDS_ACCESS -> "NewEra needs access to draw on the car screen and to open apps there."
        DesktopActivationUiPolicy.State.NEEDS_UPDATED_ACCESS -> "A new feature needs more access. End the present access below, then activate again."
        DesktopActivationUiPolicy.State.DESKTOP_UNAVAILABLE -> if (restorationToAllow()) DriveWithoutWifi.screenLost(prefs.withoutWifiRefused)
            else "The access is there, but the car screen is not. Connect again, and activate again if that doesn't help."
        DesktopActivationUiPolicy.State.CONNECTED, DesktopActivationUiPolicy.State.READY, DesktopActivationUiPolicy.State.ACCESS_ACTIVE ->
            listOf(if (WirelessDebugging.mayTurnOn(this)) "" else "Lasts until the phone restarts or NewEra is updated.", recoveryExplanation(status)).filter(String::isNotBlank).joinToString(" ")
        DesktopActivationUiPolicy.State.FAILED -> PhonePairingService.snapshot.message
        DesktopActivationUiPolicy.State.USB_DEBUGGING_REQUIRED -> DesktopUsbDebugging.MISSING
    }

    private fun renderAccessControls() {
        val possible = grantsPossible()
        if (possible != grantsWerePossible) { grantsWerePossible = possible; refreshGrants() }
        val desktop = prefs.useDesktopService
        val enabled = !accessChoiceLocked()
        renderSetupStatus()
        renderUpdates()
        if (wizardStep) setupDoneButton.isEnabled = !PhonePairingService.active && !phoneLaunchCommitted && wizardCanFinish()
        val activationReady = DesktopAccess.activationSetupComplete(this)
        val activationUi = activationUiStatus(activationReady)
        val activationInProgress = restoringDebugMode || activationStopPending || PhonePairingService.active || phoneLaunchCommitted
        allowEverythingRow.enabled = enabled
        if (settingsShown) renderActivationPage(activationUi, activationInProgress)
        val wirelessPrefs = WirelessPrefs(this)
        val wirelessSelected = wirelessPrefs.enabled
        connectionModeChoice.summary(connectionLabel(wirelessPrefs.mode))
        connectionModeChoice.enabled = enabled
        settingsNavigator.summary("connection", "${connectionLabel(wirelessPrefs.mode)}, ${if (prefs.autoConnectUsb) "starts by itself" else "starts when you tap Connect"}")
        wirelessSetupButton.visible(wirelessSelected)
        wirelessSetupButton.enabled = enabled
        if (wirelessSelected) wirelessSetupButton.summary(when {
            wirelessPrefs.mode == CarLifeConnectionMode.AUTO && !WirelessCarLife.hasConfiguredCar(this) -> "Not set up. The cable is used"
            WirelessCarLife.missingPermissions(this).isNotEmpty() -> "Needs a permission"
            WirelessCarLife.hasConfiguredCar(this) -> "Set up"
            else -> "Not set up yet"
        })
        forgetPairingButton.visible(CarLinkPairing.anyPaired(this))
        forgetPairingButton.enabled = enabled
        connectionCard.footer(lockedNote(enabled))
        val panel = selectedPanel?.takeIf { prefs.desktopMode == DesktopModePolicy.ANDROID_DESKTOP }
        desktopChoice.show(desktopProfileName, DesktopProfilePicker.detail(prefs.desktopMode, panel), DesktopProfilePicker.art(prefs.desktopMode, panel))
        desktopChoice.row.enabled = enabled
        carScreenCard.visible(panel?.builtIn == true)
        carScreenNote.updateText(lockedNote(enabled))
        carScreenNote.visibility = if (carScreenNote.text.isEmpty()) View.GONE else View.VISIBLE
        settingsNavigator.summary("car-screen", desktopProfileName)
        if (settingsShown) renderSettingsControls(desktop, enabled, activationInProgress)
        renderAutoConnect()
        renderConnectionControl()
        if (settingsShown) renderPhoneActivationControls(activationReady, activationUi.recovery)
        renderPhoneScreenControl()
        renderSettingsOverview()
        if (prefs.offerGrants) offerEverythingOnce() else offerDriveWithoutWifiOnce()
    }

    /** The last step of a first activation: everything else with one tap. "Not now" leaves the note on the home page. */
    private fun offerEverythingOnce() {
        if (!visible || !hasWindowFocus() || !grantsPossible() || accessChoiceLocked() || PhonePairingService.active || phoneLaunchCommitted) return
        prefs.offerGrants = false
        refreshGrants()
        val agreed = PhoneGrantPolicy.agreed(missingGrants, prefs.agreedGrants)
        prefs.agreedGrants = emptySet()
        if (agreed.isNotEmpty()) grantSheet.allow(agreed)
        else if (PhoneGrantPolicy.worthAsking(missingGrants, DesktopUsbDebugging.required(this))) grantSheet.ask(missingGrants)
    }

    /** Said once per page, where a choice waits for the connection to end. */
    private fun lockedNote(enabled: Boolean): String =
        if (enabled) "" else accessLock().why

    private fun openRequiredSetup() {
        if (InitialSetupStatusPolicy.Item.DESKTOP in setupMissing())
            startActivity(Intent(this, DesktopOnboardingActivity::class.java))
        else openActivationSetup()
    }

    private fun setupMissing(): List<InitialSetupStatusPolicy.Item> = InitialSetupStatusPolicy.missing(
        desktopAvailable = DesktopOnboardingActivity.profileAvailable(this, prefs),
        activationReady = DesktopAccess.activationSetupComplete(this))

    /** Marks first-run setup done once nothing is missing; returns true if it is (now) complete. */
    private fun completeInitialSetupIfReady(): Boolean {
        if (prefs.initialSetupCompleted) return true
        if (!InitialSetupStatusPolicy.complete(setupMissing())) return false
        prefs.initialSetupReviewed = true
        prefs.initialSetupCompleted = true
        prefs.initialSetupAutoPending = false
        prefs.initialSetupInProgress = false
        return true
    }

    /** The setup steps that are left, and what Android still blocks. Nothing is shown when nothing is left. */
    private fun renderSetupStatus() {
        val quiet = !wizardStep && !accessChoiceLocked()
        val offerAll = quiet && !prefs.grantsNoticeHidden && PhoneGrantPolicy.worthAsking(missingGrants, DesktopUsbDebugging.required(this))
        if (offerAll) {
            val stay = PhoneGrantPolicy.Grant.STAY_ACTIVATED in missingGrants
            grantsNotice.title(if (stay) "Let NewEra activate itself" else "Allow the rest")
            grantsNotice.summary(if (missingGrants.size == 1) missingGrants.single().title else "One tap for all ${missingGrants.size} permissions")
        }
        ui.attention(settingsButton, quiet && prefs.initialSetupCompleted &&
            RestrictedSettingsPolicy.notice(clusterPrefs.metaNavi, hasNotificationAccess(), RestrictedSettings.noticeHidden(this)))
        setupRemaining = !wizardStep && !completeInitialSetupIfReady()
        // While activation is missing, the button above leads through setup and this line would repeat it.
        val beside = setupRemaining && !accessChoiceLocked() && DesktopAccess.activationSetupComplete(this)
        val notice = PhoneHomeNoticePolicy.shown(beside, updateOffered() != null, offerAll)
        setupNotice.visible(notice == PhoneHomeNoticePolicy.Notice.SETUP)
        updateNotice.visible(notice == PhoneHomeNoticePolicy.Notice.UPDATE)
        grantsNotice.visible(notice == PhoneHomeNoticePolicy.Notice.GRANTS)
        notices.visible(notice != null)
        if (beside) {
            val missing = setupMissing()
            setupNotice.title(missing.firstOrNull()?.label.orEmpty())
            setupNotice.summary(if (missing.size > 1) "${missing.size} setup steps left" else "The last setup step")
        }
    }

    /** A restart, an update or a loss ends the activation. Opening NewEra brings it back if nothing has to be turned on by hand. */
    private fun maybeAutoReactivate(car: Boolean = false) {
        if (wizardStep || !visible) return
        if (phoneLaunchCommitted || endingComputerAccess || activationStopPending || workerBusy.get() || permissionAction != null) return
        if (!hasNetworkPermission()) return
        // Android dropped the saved pairing. NewEra gets the next code as it got the first one.
        if (AutoReactivationPolicy.getsNewCode(prefs.newCodeNeeded, prefs.hasPaired, AutomaticPairing.reads(this), WirelessDebugging.permitted(this),
                onWifi(), DelegatedDesktopAccess.isReady(this)) && canStartPhoneActivation()) beginPhoneActivation()
        else if (VdmHostRecovery.needsRecovery(this)) VdmHostKeeper.lost(this)
        else Reactivation.begin(applicationContext, foreground = true, car = car)
    }

    /** An update never competes with a car session, so it is offered only while nothing runs. */
    private fun updateOffered() = if (accessChoiceLocked() || wizardStep) null else com.headswap.desk.update.Updater.banner(this)

    private fun renderUpdates() {
        updateOffered()?.let { updateNotice.title("Version ${it.version} is ready") }
        if (!settingsShown) return
        val available = com.headswap.desk.update.Updater.available(this)
        settingsNavigator.summary("updates", if (available != null) "Version ${available.version} is available" else "Version ${BuildConfig.VERSION_NAME}")
        updatesPage.render(accessLock())
        reservePage?.let { settingsNavigator.summary("reserve", it.render()) }
        helpPage.render { HealthCheckPolicy.check(healthFacts()) }
    }

    private fun renderActivationPage(activationUi: DesktopActivationUiPolicy.Status, activationInProgress: Boolean) {
        val summary = activationSummary(activationUi)
        val tone = activationTone(activationUi)
        settingsNavigator.summary("activation", summary)
        activationStatus.show(if (tone == DesktopSetupViews.Tone.SUCCESS) R.drawable.ic_check else R.drawable.ic_power, tone,
            if (activationInProgress) stateMessage?.heading ?: summary else summary, activationExplanation(activationUi), activationInProgress)
    }

    /** The size that the car really gets, while it gets one. */
    private fun inUse(): String = CarLifeState.videoMode?.takeIf { CarLifeState.running }?.let { ", now ${it.outW} × ${it.outH}" }.orEmpty()

    private fun renderSettingsControls(desktop: Boolean, enabled: Boolean, activationInProgress: Boolean) {
        val note = lockedNote(enabled)
        val carScreen = CarScreen.of(prefs, clusterPrefs)
        if (desktop) setup.visibility = View.GONE
        adbOptions.visibility = if (desktop) View.GONE else View.VISIBLE
        adbAdvanced.visibility = if (!desktop && manualAdbOpen) View.VISIBLE else View.GONE
        adbOptions.updateText(if (manualAdbOpen) "Hide address and ports" else "Enter address and ports")
        accessChoice.summary(prefs.activationMethod.label)
        accessChoice.enabled = enabled
        methodCard.footer(note)
        activationRepairSection.visibility = if (!activationInProgress &&
            DesktopActivationUiPolicy.showRepair(IndependentRecoveryAccess.snapshot(this).kind)) View.VISIBLE else View.GONE
        activationRepairButton.isEnabled = enabled
        activationRepairHint.updateText("NewEra could not confirm that the extra debugging port is closed. " +
            if (enabled) "The repair asks first: it can interrupt debugging from a computer and from other apps." else "Disconnect first, then repair it here.")
        finishAccessCard.visible(!wizardStep && DelegatedDesktopAccess.ownsActivation)
        finishComputerAccess.enabled = enabled && DelegatedDesktopAccess.ownsActivation

        resolutionChoice.enabled = desktop && pictureChangeable()
        val resizable = desktop && sizeChangeable()
        densityChoice.enabled = enabled || resizable
        fpsChoice.enabled = desktop && qualityChangeable()
        barChoice.enabled = desktop
        barChoice.summary(prefs.barSize.title)
        dpiAppsButton.enabled = desktop
        resolutionChoice.summary(when {
            !desktop -> "1280 × 720"
            else -> prefs.desktopResolutionLabel + inUse().ifEmpty {
                if (prefs.desktopResolution == DesktopResolution.AUTO) carScreen.let { " · ${it.width} × ${it.height}" } else "" }
        })
        densityChoice.summary(if (prefs.desktopDensity > 0) prefs.interfaceSizeLabel else "${prefs.interfaceSizeLabel} · ${carScreen.dpi} DPI")
        fpsChoice.summary(if (desktop) PictureQuality.label(prefs.desktopBitrateMbps) else "Set by Samsung DeX")
        dpiAppsButton.summary(prefs.appScales.size.let { if (it == 0) "A size of its own for single apps" else if (it == 1) "1 app" else "$it apps" })
        videoCard.footer(if (!enabled && desktop && pictureChangeable()) "The car is connected: each change shows there at once."
            else if (!enabled && resizable) "These change in the car at once. This head unit chooses the resolution itself."
            else note.ifEmpty { if (desktop) "While the car is connected, each change shows there at once."
            else "Samsung DeX over Wi-Fi debugging has a fixed size. With Shizuku you can choose it." })

        applyingAccessChoice = true
        try {
            usbAudioChoice.control.isChecked = prefs.usbPlaybackAudio
            panelControlChoice.control.isChecked = prefs.desktopPanelControl
            movingChoice.control.isChecked = prefs.movingDesktop
            speakChoice.control.isChecked = prefs.voiceOnTap
            carCallsChoice.control.isChecked = prefs.carCalls
            noticesChoice.control.isChecked = prefs.huNotificationsEnabled
            noticeTextChoice.control.isChecked = prefs.noticeText
        } finally { applyingAccessChoice = false }
        usbAudioChoice.setEnabled(enabled && prefs.useDelegated)
        usbAudioChoice.summary(when {
            !prefs.useDelegated -> "Not available with this activation method"
            !prefs.usbPlaybackAudio -> "Off: sound stays on the phone, for example on the car's Bluetooth"
            DesktopAudioState.error != null -> DesktopAudioState.error.orEmpty()
            !DesktopAudioAccess.hasPermission(this) -> "Starts after the next activation"
            else -> "The sound of all apps goes to the car together with the picture. Calls stay on the phone"
        })
        autoMusicChoice.setEnabled(prefs.useDelegated)
        equalizerRow.enabled = prefs.useDelegated && prefs.usbPlaybackAudio
        equalizerRow.summary(EqualizerActivity.title(clusterPrefs.eqPreset))
        audioSyncRow.summary(ReceiverAudioCalibration.selected(this)?.ms.let {
            when { it == null -> "Automatic"; it > 0 -> "Sound $it ms later"; it < 0 -> "Picture ${-it} ms later"; else -> "Not corrected" }
        })
        renderCarCalls()
        audioCard.footer(note.ifEmpty { if (prefs.useDelegated && DesktopAudioAccess.hasPermission(this)) "Playing in the car changes with the next activation." else "" })

        PhoneSleepText.of(prefs.carLock).let { phoneSleep.show(R.drawable.ic_screen, DesktopSetupViews.Tone.PROGRESS, it.title, it.detail) }
        phoneLockCard.visible(PhoneSleepText.appsWait(prefs.carLock, getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure))
        panelControlChoice.setEnabled(enabled && desktop)
        val controlled = desktop && prefs.desktopPanelControl
        idleModeChoice.visible(controlled)
        idleTimeoutChoice.visible(controlled)
        overlayRow.visible(controlled && prefs.phoneScreenMode == PhoneIdleMode.CURTAIN && !Settings.canDrawOverlays(this))
        phoneScreenCard.footer(when {
            DexState.phoneScreenError != null -> DexState.phoneScreenError.orEmpty()
            !desktop -> "Not available with Samsung DeX over Wi-Fi debugging. Use Shizuku or another car screen."
            controlled && prefs.panelDarkensCar -> if (prefs.phoneScreenMode == PhoneIdleMode.CURTAIN) "Switching the screen off took the picture away from the car, so NewEra dims it instead."
                else "Switching the screen off took the picture away from the car at the last connection. Choose “${PhoneIdleMode.CURTAIN.label}”."
            !prefs.desktopPanelControl || prefs.phoneScreenMode == PhoneIdleMode.CURTAIN -> note
            prefs.useDelegated && DelegatedPanelAccess.unsupportedThisActivation -> PhoneActivationPolicy.PANEL_MESSAGE
            PhonePanelPolicy.prefersCurtain -> "On this phone the car picture may go dark together with the screen. If it does, choose “${PhoneIdleMode.CURTAIN.label}”."
            prefs.useDelegated && !DelegatedPanelAccess.isAvailable(this) -> "Works after the next activation."
            else -> note
        })
        settingsNavigator.summary("your-car", yourCarPage.render(prefs))
        settingsNavigator.summary("video", if (!desktop) "Set by Samsung DeX" else
            (if (prefs.desktopResolution == DesktopResolution.AUTO) "Automatic size" else prefs.desktopResolutionLabel) + " · " +
                PictureQuality.of(prefs.desktopBitrateMbps).let { it?.title?.lowercase()?.plus(" quality") ?: "up to ${prefs.desktopBitrateMbps} Mbps" })
        renderMessages()
        settingsNavigator.summary("audio", if (prefs.useDelegated && prefs.usbPlaybackAudio) "In the car" else "On the phone")
        settingsNavigator.summary("phone-display", if (!controlled) "Stays on while connected"
            else if (prefs.phoneTimerEnabled) "Turns off while connected" else "Turned off by hand")
    }

    private fun renderPhoneActivationControls(activationReady: Boolean, recovery: DesktopActivationUiPolicy.Recovery) {
        val method = prefs.activationMethod
        val desktopWifi = prefs.useDelegated && method == ActivationMethod.WIFI
        phoneActivationSection.visibility = if (desktopWifi) View.VISIBLE else View.GONE
        phoneActivationSection.keepScreenOn = desktopWifi && (PhonePairingService.active || phoneLaunchCommitted)
        if (wizardStep) {
            // Once access is there, finishing setup is the next step and takes the filled button.
            val done = setupDoneButton.isEnabled
            if (finishShown != done) {
                finishShown = done
                val filled = if (done) DesktopSetupViews.Emphasis.SECONDARY else DesktopSetupViews.Emphasis.PRIMARY
                with(ui) {
                    setupDoneButton.setEmphasis(if (done) DesktopSetupViews.Emphasis.PRIMARY else DesktopSetupViews.Emphasis.SECONDARY)
                    phoneActivationButton.setEmphasis(filled); wizardComputerAction.setEmphasis(filled); shizukuGrantButton.setEmphasis(filled)
                }
            }
        }
        shizukuGrantButton.updateText(if (method == ActivationMethod.SHIZUKU && DesktopAccess.isReady(this)) "Check again" else "Allow")
        computerActivationSection.visibility = if (method == ActivationMethod.COMPUTER) View.VISIBLE else View.GONE
        if (method == ActivationMethod.COMPUTER) {
            computerActivationInstructions.updateText(DesktopActivationGuide.instructions(prefs.usbPlaybackAudio, prefs.desktopPanelControl))
        }
        shizukuSetup.visibility = if (method == ActivationMethod.SHIZUKU) View.VISIBLE else View.GONE
        val nextReplyAttempt = PhonePairingService.replyAttempt()
        if (phoneReplyAttempt != nextReplyAttempt) { phonePairCode.text.clear(); phonePairCode.error = null }
        phoneReplyAttempt = nextReplyAttempt
        phonePairSection.visibility = if (phoneReplyAttempt != null) View.VISIBLE else View.GONE
        phonePairCode.isEnabled = phoneReplyAttempt != null
        val baseReady = DelegatedDesktopAccess.isReady(this)
        val attempt = PhonePairingService.snapshot
        val idle = !activationStopPending && !PhonePairingService.active && !phoneLaunchCommitted
        val facts = activationFacts()
        val blocker = if (idle) activationBlocker() else null
        val retryProjection = canRetryFailedProjection()
        activationSteps.show(facts)
        phoneActivationButton.visibility = if (idle && activationReady && !retryProjection) View.GONE else View.VISIBLE
        phoneActivationButton.updateText(when {
            blocker == ActivationStepsPolicy.Step.DEVELOPER_OPTIONS -> "Turn on Developer options"
            blocker == ActivationStepsPolicy.Step.WIFI -> "Connect to Wi-Fi"
            phoneReplyAttempt != null -> "Confirm code"
            activationStopPending || PhonePairingService.active || phoneLaunchCommitted -> "Activating…"
            DesktopUsbDebugging.confirmedMissing(this) -> "Open debugging settings"
            retryProjection -> "Retry desktop"
            baseReady -> "Check desktop"
            else -> "Activate"
        })
        phoneActivationButton.isEnabled = phoneReplyAttempt != null || retryProjection ||
            (!activationStopPending && !PhonePairingService.active && !phoneLaunchCommitted &&
            !screenBusy && !workerBusy.get() && permissionAction == null && !BridgeService.alive && !DexState.running)
        activationHowTo.visible(desktopWifi && !baseReady)
        val failed = idle && !baseReady && attempt.phase == PhonePairingService.Phase.FAILED
        activationFailure.visibility = if (failed) View.VISIBLE else View.GONE
        newCodeButton.visibility = if (prefs.hasPaired && blocker == null) View.VISIBLE else View.GONE
        val offerRestoration = restorationToAllow()
        val checkRestoration = recovery in setOf(DesktopActivationUiPolicy.Recovery.NEEDS_SETUP,
            DesktopActivationUiPolicy.Recovery.UNVERIFIED) && activationRepairSection.visibility != View.VISIBLE
        offlineRestoration.title(if (offerRestoration) DriveWithoutWifi.TITLE else "Check “${DriveWithoutWifi.TITLE}”")
        offlineRestoration.summary(DriveWithoutWifi.row(offerRestoration && prefs.withoutWifiRefused))
        offlineRestoration.visible(!wizardStep && activationReady && (offerRestoration || checkRestoration))
        offlineRestoration.enabled = idle && !accessChoiceLocked()
        cancelPhoneActivationButton.visibility = if (PhonePairingService.cancellable) View.VISIBLE else View.GONE
        phoneActivationHint.updateText(when {
            // The page heading already shows the live activation message; never repeat it here.
            PhonePairingService.active -> ""
            DesktopUsbDebugging.required(this) && DesktopUsbDebugging.state(this) != DesktopUsbDebuggingPolicy.State.ENABLED ->
                if (DesktopUsbDebugging.confirmedMissing(this)) DesktopUsbDebugging.INSTRUCTION else DesktopUsbDebugging.ANNOUNCEMENT
            retryProjection -> "Ends the failed connection and checks the car screen."
            BridgeService.alive || DexState.running -> "Disconnect before you activate again."
            else -> ""
        })
        val hintVisibility = if (phoneActivationHint.text.isEmpty()) View.GONE else View.VISIBLE
        if (phoneActivationHint.visibility != hintVisibility) phoneActivationHint.visibility = hintVisibility
    }


    private fun renderConnectionControl() {
        val wireless = !usbPreferred()
        val state = DesktopConnectionButtonPolicy.state(
            stopped = stopped, detached = !wireless && Actions.isUsbDetachedIdle(),
            serviceAlive = BridgeService.alive, desktopRunning = DexState.running,
            carLifeRunning = CarLifeState.running,
            videoFlowing = DesktopConnectionState.videoIsFlowing(SystemClock.elapsedRealtime()),
            failed = DexState.error != null || !wireless && Actions.lastUsbResult.state == Actions.UsbScanState.FAILED,
            working = screenBusy || deferredConnect || restartAt != 0L ||
                permissionAction != null || shizukuPermissionToken != null,
            connectionPending = armed || monitorBridge && BridgeService.alive,
        )
        connectionButtonState = state
        val activationBusy = restoringDebugMode || activationStopPending || PhonePairingService.active || phoneLaunchCommitted
        val activationReady = DesktopAccess.activationSetupComplete(this)
        homeAction = PhoneHomeActionPolicy.action(state, activationBusy, activationReady, setupRemaining,
            DriveReserve.allowed(this) || reservePanel == null, cancellable = PhonePairingService.cancellable,
            wifiMissing = !activationReady && !activationBusy && prefs.useDelegated && prefs.activationMethod == ActivationMethod.WIFI &&
                activationBlocker() == ActivationStepsPolicy.Step.WIFI)
        connectButton.updateText(homeAction.label)
        val buttonVisibility = if (homeAction == PhoneHomeActionPolicy.Action.ADD_TIME) View.GONE else View.VISIBLE
        if (connectButton.visibility != buttonVisibility) connectButton.visibility = buttonVisibility
        val fill = when (homeAction) {
            PhoneHomeActionPolicy.Action.DISCONNECT -> NewEraPalette.dangerFill
            PhoneHomeActionPolicy.Action.CANCEL, PhoneHomeActionPolicy.Action.CANCEL_ACTIVATION -> NewEraPalette.surfaceRaised
            else -> NewEraPalette.accent
        }
        if (connectFill != fill) {
            connectFill = fill
            val quiet = fill == NewEraPalette.surfaceRaised
            with(ui) { connectButton.setEmphasis(if (quiet) DesktopSetupViews.Emphasis.SECONDARY else DesktopSetupViews.Emphasis.PRIMARY, fill) }
        }
        val failed = DexState.error != null || !wireless && Actions.lastUsbResult.state == Actions.UsbScanState.FAILED
        val shown = PhoneHomeStatusPolicy.view(homeAction, failed, stopped, stateMessage ?: activationProblem.takeIf {
                homeAction == PhoneHomeActionPolicy.Action.FINISH_SETUP || homeAction == PhoneHomeActionPolicy.Action.ACTIVATE },
            if (homeAction == PhoneHomeActionPolicy.Action.FINISH_SETUP) setupMissing() else emptyList(),
            WirelessConnectionPolicy.offered(WirelessPrefs(this).mode, WirelessCarLife.hasConfiguredCar(this)), prefs.autoConnectUsb,
            screenLost = homeAction == PhoneHomeActionPolicy.Action.ACTIVATE && VdmHostRecovery.needsRecovery(this),
            withoutWifiRefused = prefs.withoutWifiRefused)
        when (shown.kind) {
            PhoneHomeStatusPolicy.Kind.CONNECTED -> R.drawable.ic_check to DesktopSetupViews.Tone.SUCCESS
            PhoneHomeStatusPolicy.Kind.WORKING -> R.drawable.ic_car to DesktopSetupViews.Tone.PROGRESS
            PhoneHomeStatusPolicy.Kind.PROBLEM -> R.drawable.ic_alert to DesktopSetupViews.Tone.ATTENTION
            PhoneHomeStatusPolicy.Kind.SETUP -> R.drawable.ic_power to DesktopSetupViews.Tone.WARNING
            PhoneHomeStatusPolicy.Kind.TIME -> R.drawable.ic_clock to DesktopSetupViews.Tone.WARNING
            PhoneHomeStatusPolicy.Kind.NOTE, PhoneHomeStatusPolicy.Kind.READY -> R.drawable.ic_car to DesktopSetupViews.Tone.PROGRESS
        }.let { (icon, tone) -> homeStatus.show(icon, tone, shown.heading, shown.detail, shown.kind == PhoneHomeStatusPolicy.Kind.WORKING) }
        when (shown.kind) {
            PhoneHomeStatusPolicy.Kind.SETUP -> homeStatus.leadsTo("Activation") { openPage("activation") }
            PhoneHomeStatusPolicy.Kind.PROBLEM, PhoneHomeStatusPolicy.Kind.NOTE, PhoneHomeStatusPolicy.Kind.READY ->
                homeStatus.leadsTo("Connection") { openPage("connection") }
            // While it waits for the person, the page with the steps and the place for the code is one tap away.
            PhoneHomeStatusPolicy.Kind.WORKING -> if (activationBusy) homeStatus.leadsTo("Activation") { openPage("activation") } else homeStatus.leadsTo("", null)
            PhoneHomeStatusPolicy.Kind.TIME, PhoneHomeStatusPolicy.Kind.CONNECTED -> homeStatus.leadsTo("", null)
        }
        val logVisibility = if (shown.offersLog) View.VISIBLE else View.GONE
        if (statusLogButton.visibility != logVisibility) statusLogButton.visibility = logVisibility
        connectButton.isEnabled = homeAction == PhoneHomeActionPolicy.Action.CANCEL_ACTIVATION ||
            homeAction.enabled && !phoneLaunchCommitted && !PhonePairingService.active && (homeAction.stopsSession || !accessChoiceLocked())
        connectButton.contentDescription = connectButton.text
        connectButton.tooltipText = null
    }

    private fun desktopIdleSessionReady(): Boolean = BridgeService.alive && DexState.running &&
        CarLifeState.running && DexState.error == null && DesktopConnectionState.aliveForIdleTimer(SystemClock.elapsedRealtime())

    private fun desktopConnectionReady(): Boolean = BridgeService.alive && DexState.running &&
        CarLifeState.running && DexState.error == null && DesktopConnectionState.videoIsFlowing(SystemClock.elapsedRealtime())

    private fun renderPhoneScreenControl() {
        val available = prefs.useDesktopService && BridgeService.alive && DexState.running && !stopped &&
            (prefs.desktopPanelControl || DexState.phoneScreenOff)
        val visibility = if (available) View.VISIBLE else View.GONE
        val mode = prefs.phoneScreenMode
        val canBlankPanel = available && prefs.desktopPanelControl && (prefs.useShizuku || prefs.useDelegated && DelegatedPanelAccess.isAvailable(this))
        idleModeChoice.summary(mode.label)
        idleTimeoutChoice.summary(if (prefs.phoneTimerEnabled) idleLabel(prefs.phoneIdleTimeout) else "Only by hand")
        phoneCurtainButton.visibility = if (available && prefs.desktopPanelControl && mode == PhoneIdleMode.CURTAIN && !DexState.phoneScreenOff) View.VISIBLE else View.GONE
        phoneCurtainButton.isEnabled = desktopConnectionReady() && !DexState.phoneScreenBusy
        phoneScreenButton.visibility = if (DexState.phoneScreenOff || canBlankPanel && mode == PhoneIdleMode.PANEL) View.VISIBLE else View.GONE
        phoneScreenHint.visibility = visibility
        phoneScreenButton.updateText(when {
            DexState.phoneScreenBusy -> "Changing screen state…"
            DexState.phoneScreenOff -> "Turn on phone screen"
            else -> "Turn off phone screen"
        })
        val enabled = (canBlankPanel || DexState.phoneScreenOff) && !DexState.phoneScreenBusy
        if (phoneScreenButton.isEnabled != enabled) phoneScreenButton.isEnabled = enabled
        phoneScreenHint.updateText(DexState.phoneScreenError.orEmpty())
        if (phoneScreenHint.text.isEmpty()) phoneScreenHint.visibility = View.GONE
    }

    private fun togglePhoneScreen() {
        if (!(prefs.useShizuku || prefs.useDelegated && DelegatedPanelAccess.isAvailable(this)) || !BridgeService.alive || !DexState.running || stopped || DexState.phoneScreenBusy) return
        val action = if (DexState.phoneScreenOff) BridgeService.ACTION_PHONE_SCREEN_ON else BridgeService.ACTION_PHONE_SCREEN_OFF
        try { startService(Intent(this, BridgeService::class.java).setAction(action)) }
        catch (_: Exception) {
            Sheet.Builder(this)
                .setMessage("Couldn't change the phone screen state. Try again after the desktop connects.")
                .setPositiveButton("Got it", null).show()
        }
    }

    private fun beginConnect(explicit: Boolean) {
        if (!visible || endingComputerAccess || phoneLaunchCommitted || PhonePairingService.active) return
        // The last minute may have run out since the button was drawn; the page then offers more.
        if (!BridgeService.alive && !wizardStep && !DriveReserve.allowed(this)) { showIdle(); return }
        if (DesktopBackendTransitionPolicy.blocksProjection(DelegatedDesktopAccess.ownsActivation, prefs.accessMode)) {
            if (explicit) showBackendHandoff(prefs.accessMode)
            else showState("End the previous activation", "Tap “End access” under Settings → Activation. Then connect with ${accessLabel(prefs.accessMode)}.")
            return
        }
        Actions.observeUsbConnection(this)
        if (!CarLifeState.running && !explicit && !Actions.mayStart(this)) {
            showIdle()
            return
        }
        // A deliberate retry must not be superseded by the next refresh noticing
        // the previous Stop (especially while a permission dialog is open).
        if (explicit || !stopped) observedStop = false
        when (Actions.connectDecision(explicit, BridgeService.alive, desktopConnectionReady())) {
            DexAutoConnectPolicy.Decision.STOPPED -> return
            DexAutoConnectPolicy.Decision.MONITOR -> {
                armed = true
                monitorBridge = true
                if (bridgeStartedAt == 0L) bridgeStartedAt = SystemClock.elapsedRealtime()
                if (desktopConnectionReady()) {
                    showConnected()
                } else {
                    showState("Starting $desktopName…", "", busy = true)
                }
                return
            }
            DexAutoConnectPolicy.Decision.RESTART -> {
                Actions.stopBridge(this, userInitiated = false)
                cancelContinuation()
                restartAt = SystemClock.elapsedRealtime()
                showState("Restarting…", "", busy = true)
                return
            }
            DexAutoConnectPolicy.Decision.CONNECT -> Unit
        }
        if (prefs.useDelegated) { beginDelegated(explicit); return }
        if (prefs.useShizuku) { beginShizuku(explicit); return }
        if (!prefs.hasPaired) { showSetup(); return }
        if (!canBeginWork()) {
            deferredConnect = true
            return
        }
        withNetworkPermission {
            prepareAttempt(explicit)
            execute(flow.beginConnect(saved = savedEndpoint()))
        }
    }

    private fun continuePendingConnection() {
        if (stopped) return
        if (restartAt != 0L) {
            if (!BridgeService.alive) {
                restartAt = 0
                beginConnect(explicit = true)
            } else if (SystemClock.elapsedRealtime() - restartAt > 5_000) {
                restartAt = 0
                showState("Couldn't stop", "Tap Disconnect and try again.")
            }
        } else if (deferredConnect && !workerBusy.get()) {
            deferredConnect = false
            if (prefs.useDesktopService || prefs.hasPaired) beginConnect(explicit = false) else showSetup()
        }
    }

    private fun beginPair(manual: Boolean) {
        if (prefs.useDesktopService) return
        val value = code.text.toString()
        if (!value.matches(Regex("[0-9]{6}"))) {
            code.error = "Enter the 6-digit code"
            code.requestFocus()
            showState("Enter the pairing code", "The code is shown in the open wireless debugging dialog.")
            return
        }
        val endpoint = if (manual) manualEndpoint(pairPort) ?: return else null
        if (!canBeginWork()) return
        withNetworkPermission(endpoint?.host) {
            prepareAttempt(explicit = true)
            execute(flow.beginPair(value, manual = endpoint))
        }
    }

    private fun prepareAttempt(explicit: Boolean) {
        cancelContinuation()
        if (explicit) {
            pinDeclined = false
            observedStop = false
            Actions.resumeUsbAutoStart()
        }
        retryUsbPermission = explicit
        lastError = ""
        monitorBridge = false
        bridgeStartedAt = 0
    }

    private fun canBeginWork(): Boolean {
        if (!workerBusy.get()) return true
        deferredConnect = true // Only a connection may resume; never repeat pairing automatically.
        showState("Finishing the previous check…", "Wait for it to finish. Re-pairing doesn't start on its own.", busy = true)
        return false
    }

    private fun execute(command: DexSetupFlow.Command) {
        when (command) {
            DexSetupFlow.Command.None -> Unit
            is DexSetupFlow.Command.Discover -> {
                if (command.token != flow.token) return
                if (!hasNetworkPermission()) {
                    withNetworkPermission { execute(command) }
                    return
                }
                val pairing = command.kind == DexService.PAIRING
                showState(if (pairing) "Looking for the pairing dialog…" else "Looking for the phone…",
                    if (pairing) "Keep the code dialog open in split screen." else "Checking the saved connection. Turn on Wi-Fi and wireless debugging.", busy = true)
                startDiscovery(command.token)
                cancelDeadline()
                discoveryDeadline = Runnable { execute(flow.expired(command.token, command.kind)) }.also { main.postDelayed(it, DISCOVERY_TIMEOUT_MS) }
            }
            is DexSetupFlow.Command.Pair -> {
                cancelDeadline()
                showState("Pairing the phone…", "Don't close the code dialog in Settings.", busy = true)
                launch(command.token, DexSetupFlow.Phase.PAIRING, {
                    runBlocking { DexAccess.pair(applicationContext, command.endpoint.port, command.code, command.endpoint.host) }
                }) {
                    code.text.clear()
                    phonePairCode.text.clear()
                    setup.visibility = View.GONE
                    execute(flow.paired(command.token))
                }
            }
            is DexSetupFlow.Command.Probe -> {
                cancelDeadline()
                showState("Checking the phone…", "After the check, the connection to the car continues automatically.", busy = true)
                launch(command.token, DexSetupFlow.Phase.PROBING, {
                    DexAccess.probe(applicationContext, command.endpoint.port, command.endpoint.host)
                    prefs.host = command.endpoint.host
                    prefs.connectPort = command.endpoint.port
                }) { execute(flow.verified(command.token)) }
            }
            is DexSetupFlow.Command.Ready -> {
                closeDiscovery()
                readyWithDesktop()
            }
            is DexSetupFlow.Command.ProbeFailed -> showSetupFailure(command.error, DexSetupFlow.Phase.PROBING)
            is DexSetupFlow.Command.NotFound -> {
                closeDiscovery()
                if (command.kind == DexService.PAIRING) {
                    setup.visibility = View.VISIBLE
                    showState("Pairing dialog not found", "Open the code dialog in split screen, enter the new code and tap “Pair and connect”.")
                } else {
                    showState("Phone not found yet", "Turn on Wi-Fi and wireless debugging, then tap “Connect”. Re-pairing is usually not needed.")
                }
            }
        }
    }

    private fun launch(token: Long, phase: DexSetupFlow.Phase, work: () -> Unit, success: () -> Unit) {
        if (!workerBusy.compareAndSet(false, true)) {
            flow.cancel()
            closeDiscovery()
            showState("The previous check is still finishing", "Tap the button again in a few seconds.")
            return
        }
        worker.execute {
            val result = runCatching(work)
            workerBusy.set(false)
            main.post {
                if (!visible || isDestroyed || stopped || !flow.isCurrent(token, phase)) return@post
                result.fold(onSuccess = { success() }, onFailure = { failure ->
                    if (phase == DexSetupFlow.Phase.PROBING && failure is DexAccessException) {
                        execute(flow.probeFailed(token, failure))
                        return@fold
                    }
                    flow.failed(token)
                    showSetupFailure(failure, phase)
                })
            }
        }
    }

    private fun showSetupFailure(failure: Throwable, phase: DexSetupFlow.Phase) {
        closeDiscovery()
        armed = false
        lastError = failure.message ?: failure.javaClass.simpleName
        if (phase == DexSetupFlow.Phase.PAIRING) {
            code.text.clear()
            setup.visibility = View.VISIBLE
        }
        showState(if (phase == DexSetupFlow.Phase.PAIRING) "Pairing not completed" else "Phone not ready yet", friendlyFailure(failure, phase))
        AppLog.i("DEX setup failed: ${failure.javaClass.simpleName}")
    }

    private fun startDiscovery(token: Long) {
        if (discovery != null && discoveryToken == token) return
        closeDiscovery()
        discoveryToken = token
        discovery = DexDiscovery(this) { pairing, connection, error ->
            if (!visible || token != flow.token) return@DexDiscovery
            applyingFields = true
            try {
                (pairing ?: connection)?.let { if (!hostEdited) host.setText(it.host) }
                if (!pairPortEdited) pairPort.setText(pairing?.port?.toString().orEmpty())
                if (!connectPortEdited && connection != null) connectPort.setText(connection.port.toString())
            } finally { applyingFields = false }
            lastDiscovery = "Pairing: ${pairing?.let { "${it.host}:${it.port}" } ?: "not found"}\nConnection: ${connection?.let { "${it.host}:${it.port}" } ?: "not found"}"
            if (error != null) lastError = error
            execute(flow.discovered(token, pairing, connection))
        }.also { it.start() }
    }

    private fun closeDiscovery() {
        cancelDeadline()
        discovery?.close()
        discovery = null
        discoveryToken = -1
    }
    private fun cancelDeadline() {
        discoveryDeadline?.let(main::removeCallbacks)
        discoveryDeadline = null
    }

    private fun cancelContinuation() {
        flow.cancel()
        closeDiscovery()
        armed = false
        monitorBridge = false
        deferredConnect = false
        screenBusy = false
        restartAt = 0
        permissionAction = null
        shizukuPermissionToken = null
    }

    private fun stop() {
        if (phoneLaunchCommitted) return
        cancelContinuation()
        code.text.clear()
        phonePairCode.text.clear()
        Actions.stopBridge(this)
        showIdle()
    }

    private fun usbAttached() {
        if (phoneLaunchCommitted || PhonePairingService.active || WirelessPrefs(this).mode == CarLifeConnectionMode.WIFI) return
        if (prefs.useDelegated && !DelegatedDesktopAccess.isReady(this)) main.post { if (!isFinishing) maybeAutoReactivate(car = true) }
        Actions.observeUsbConnection(this)
        if (stopped) return
        pinDeclined = false
        when {
            !CarLifeState.running && BridgeService.alive && prefs.useDesktopService && DesktopAccess.isReady(this) -> {
                armed = true
                scanUsb(retryPermission = false)
            }
            armed -> scanUsb(retryPermission = false)
            screenBusy -> Unit // The active flow will scan USB after its single probe completes.
            prefs.useDesktopService || prefs.hasPaired -> beginConnect(explicit = false)
            else -> showSetup()
        }
    }

    private fun scanUsb(retryPermission: Boolean) {
        if (!visible || stopped || !armed || WirelessPrefs(this).mode == CarLifeConnectionMode.WIFI) return
        if (!DriveReserve.allowed(this)) {
            cancelContinuation()
            showIdle()
            return
        }
        if (prefs.useDesktopService && !DesktopAccess.isReady(this)) {
            cancelContinuation()
            showAccessSetup()
            return
        }
        lastUsbScanAt = SystemClock.elapsedRealtime()
        showUsbResult(Actions.scan(this, "DeX: phone ready", retryPermission))
    }

    private fun showUsbResult(result: Actions.UsbScanResult) {
        when (result.state) {
            Actions.UsbScanState.DETACHED -> showUsbDetached()
            Actions.UsbScanState.WAITING_FOR_ACCESSORY -> {
                monitorBridge = false
                bridgeStartedAt = 0
                showState("Ready", result.hint ?: "Plug in the cable and open CarLife or CarLink on the head unit.")
            }
            Actions.UsbScanState.PERMISSION_REQUESTED -> showState("Allow USB access", "Confirm the prompt on the phone.")
            Actions.UsbScanState.PIN_REQUIRED -> {
                armed = false
                monitorBridge = false
                bridgeStartedAt = 0
                showState("PIN needed", if (pinDeclined) "Tap Connect to enter the PIN shown on the car screen." else result.hint.orEmpty())
                askPin(PinFor.CABLE, "Head unit PIN", result.hint.orEmpty()) { pin ->
                    armed = true
                    showUsbResult(Actions.connectWithPin(this, pin))
                }
            }
            Actions.UsbScanState.STARTING, Actions.UsbScanState.ALREADY_RUNNING -> {
                monitorBridge = true
                if (bridgeStartedAt == 0L) bridgeStartedAt = SystemClock.elapsedRealtime()
                showState("Starting $desktopName…", "Waiting for the head unit.", busy = true)
            }
            Actions.UsbScanState.FAILED -> {
                armed = false
                lastError = result.detail.orEmpty()
                showState("Couldn't connect", result.hint ?: "Allow USB access or replug the cable, then tap Connect.")
            }
        }
    }

    // ---------------- the PIN of a CarLink head unit ----------------

    private fun askPin(source: PinFor, title: String, message: String, use: (String) -> Unit) {
        if (!visible || isFinishing || pinFor != null || pinDeclined) return
        pinFor = source
        pinDialog = HeadUnitPin.ask(this, ui, title, message, wireless = source == PinFor.WIRELESS, cancelled = {
            pinFor = null
            pinDeclined = true
            if (source == PinFor.CABLE) showUsbResult(Actions.lastUsbResult) // says how to come back to it
        }) { pin ->
            pinFor = null
            use(pin)
        }
    }

    private fun closePin() {
        main.removeCallbacks(offerNearbyNow)
        pinDialog?.dismiss()
        pinDialog = null
        pinFor = null
    }

    /** Other units may answer a moment later: wait for them before asking which one it is. */
    private fun offerNearby(units: List<WirelessTarget>) {
        val first = nearbyUnits.isEmpty() && units.isNotEmpty()
        nearbyUnits = units
        if (first) { main.removeCallbacks(offerNearbyNow); main.postDelayed(offerNearbyNow, 1_500) }
    }

    private fun chooseNearby() {
        val units = nearbyUnits
        nearbyUnits = emptyList()
        if (!visible || CarLifeState.running || pinFor != null || pinDeclined) return
        when (units.size) {
            0 -> Unit
            1 -> askWirelessPin(units.single())
            else -> {
                pinDeclined = true // asked once; closing the list is an answer too
                ui.choose("Which one is your car?", units.map { DesktopSetupViews.Option(NearbyHeadUnits.name(it)) }, -1) {
                    pinDeclined = false
                    askWirelessPin(units[it])
                }
            }
        }
    }

    private fun askWirelessPin(unit: WirelessTarget) = askPin(PinFor.WIRELESS, NearbyHeadUnits.name(unit),
        "This head unit is nearby. Enter the PIN shown on the car screen. It is needed only once.") { pin ->
        if (!CarLinkLauncher.wifi(this, unit, pin)) showLastNote()
    }

    /** Why the last wireless connection ended, or the usual next step. */
    private fun showLastNote() = CarLinkState.note?.let { showState("Couldn't connect", it) } ?: showIdle()

    private fun showUsbDetached() {
        cancelContinuation()
        bridgeStartedAt = 0
        lastError = ""
        if (BridgeService.alive) {
            showState("USB disconnected", "Waiting briefly for the cable.")
        } else {
            showIdle()
        }
    }

    private fun showSetup() {
        if (prefs.useDelegated) { showDelegatedSetup(); return }
        if (prefs.useShizuku) { showShizukuSetup(DexPrivilegeAccess.status(this)); return }
        setup.visibility = View.VISIBLE
        showState("First connection required", "Enter the code from the debugging settings once. After that the app will connect automatically.")
    }

    /** Nothing to report: the home screen words the next step itself. */
    private fun showIdle() = show(null, busy = false)

    private fun showConnected() {
        val sound = when {
            DesktopAudioState.error != null -> DesktopAudioState.error.orEmpty()
            prefs.useDelegated && prefs.usbPlaybackAudio && DesktopAudioAccess.hasPermission(this) -> "Sound in the car"
            else -> "Sound on the phone"
        }
        show(PhoneHomeStatusPolicy.Message("Connected",
            "$desktopName over ${if (CarLifeState.wirelessSession) "Wi-Fi" else "USB"}\n$sound"), busy = false)
    }

    private fun showState(value: String, explanation: String, busy: Boolean = false) =
        show(PhoneHomeStatusPolicy.Message(value, explanation), busy)

    private fun show(message: PhoneHomeStatusPolicy.Message?, busy: Boolean) {
        stateMessage = message
        screenBusy = busy
        inputViews.forEach { if (it.isEnabled == busy) it.isEnabled = !busy }
        requestRender()
    }

    private fun friendlyFailure(error: Throwable, phase: DexSetupFlow.Phase): String {
        val pairing = phase == DexSetupFlow.Phase.PAIRING
        val problem = error as? DexAccessException
        return when (problem?.reason) {
            DexAccessReason.PERMISSION_DENIED -> "Allow the app to access the local network, then reconnect."
            DexAccessReason.INVALID_HOST, DexAccessReason.NETWORK_UNREACHABLE -> "Connect to Wi-Fi and turn on wireless debugging, then try again."
            DexAccessReason.IDENTITY_FAILURE -> "Couldn't open the saved key. Send the log from Settings → Help."
            DexAccessReason.AUTHORIZATION_REJECTED, DexAccessReason.TLS_VERSION_UNSUPPORTED, DexAccessReason.TLS_PROTOCOL,
            DexAccessReason.LOCAL_ADB_CONFIGURATION, DexAccessReason.LOCAL_ADB_RESTORE_REQUIRED,
            DexAccessReason.USB_DEBUGGING_DISABLED -> problem.message.orEmpty()
            DexAccessReason.PAIR_REJECTED -> "Open a new pairing dialog and enter the new code. Keep that dialog open until finished."
            else -> if (pairing) "Open a new code dialog in split screen and try again. If it keeps failing, send the log from Settings → Help." else "Check that Wireless debugging is on, then tap “Connect”. If the phone forgot the pairing, set it up again under Settings → Activation."
        }
    }

    private fun hasNetworkPermission() = Build.VERSION.SDK_INT < 37 ||
        checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    private fun withNetworkPermission(address: String? = null, action: () -> Unit) {
        if (hasNetworkPermission() || address == "127.0.0.1" || address == "::1") { action(); return }
        permissionAction = action
        showState("Allow finding this phone", "Automatic connection requires local network access.")
        if (Build.VERSION.SDK_INT >= 37) requestPermissions(arrayOf(Manifest.permission.ACCESS_LOCAL_NETWORK), REQUEST_NETWORK)
    }

    private fun hasMicrophone() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun renderVoiceSearch() {
        if (!::voiceRow.isInitialized) return
        voiceRow.summary(when {
            !hasMicrophone() -> "Allow the microphone"
            prefs.voiceLanguage == VoiceLanguage.AUTOMATIC -> "In your languages"
            else -> VoiceLanguage.name(prefs.voiceLanguage)
        })
        microphoneRow.summary(prefs.voiceMicrophone.label)
        speakChoice.setEnabled(hasMicrophone())
    }

    /** Seen on the car screen at once. */
    private fun messagesChanged() { com.headswap.desk.notify.CarNotices.settingsChanged(); renderMessages() }

    private fun renderMessages() {
        val waits = if (androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)) "" else "Starts after the next activation"
        carCallsChoice.summary(waits.ifEmpty { "Answer, decline, mute and hang up. Also for the calls of WhatsApp, Messenger and others" })
        noticesChoice.summary(waits.ifEmpty { "As on the phone: what is silent or blocked in Android stays so" })
        noticeTextChoice.setEnabled(prefs.huNotificationsEnabled)
        settingsNavigator.summary("messages", when {
            prefs.carCalls && prefs.huNotificationsEnabled -> "On the car screen"
            prefs.carCalls -> "Calls only"
            prefs.huNotificationsEnabled -> "Notifications only"
            else -> "On the phone only"
        })
    }

    private fun chooseMicrophone() {
        val all = VoiceMicrophone.entries
        ui.choose("Microphone for voice search", all.map {
            DesktopSetupViews.Option(it.label, when (it) {
                VoiceMicrophone.AUTOMATIC -> "The phone listens. If it hears nothing, the car listens, if it has a microphone for the phone"
                VoiceMicrophone.PHONE -> "For a phone in a holder, near you"
                VoiceMicrophone.CAR -> "For a phone in a bag or a pocket. Not every head unit offers its microphone"
            })
        }, all.indexOf(prefs.voiceMicrophone)) { index ->
            prefs.voiceMicrophone = all[index]
            renderVoiceSearch()
        }
    }

    /** The microphone first. Without it no language helps. */
    private fun chooseVoiceLanguage() {
        if (!hasMicrophone()) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE); return }
        val phone = VoiceEar.phoneLanguages()
        val tags = listOf(VoiceLanguage.AUTOMATIC) + VoiceLanguage.offered(phone)
        ui.choose("What you speak", tags.map { tag ->
            if (tag == VoiceLanguage.AUTOMATIC) DesktopSetupViews.Option("Automatic",
                "The languages of your phone and its keyboard: " + VoiceLanguage.spoken(tag, phone, VoiceEar.keyboardLanguages(this)).joinToString(", ", transform = VoiceLanguage::name))
            else DesktopSetupViews.Option(VoiceLanguage.name(tag))
        }, tags.indexOf(prefs.voiceLanguage)) { index ->
            prefs.voiceLanguage = tags[index]
            renderVoiceSearch()
        }
    }

    /** Says first what for. Android asks afterwards. */
    private fun requestCallPermission() {
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) { PermissionAnswer.openSettings(this); return }
        Sheet.Builder(this).setTitle("Phone calls")
            .setMessage("NewEra learns from Android that a call goes on. It pauses the sound of your apps in the car and tells the head unit about the call. Who calls is shown on your car screen only, and kept nowhere.")
            .setNegativeButton("Not now", null)
            .setPositiveButton("Allow") { _, _ -> requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), REQUEST_PHONE_CALLS) }.show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MICROPHONE) {
            renderVoiceSearch()
            // Android stops asking after two refusals, and its own page is the only way left.
            if (!hasMicrophone() && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) PermissionAnswer.openSettings(this)
            return
        }
        if (requestCode == REQUEST_PHONE_CALLS) {
            refreshGrants()
            renderCarCalls()
            // Android stops asking after two refusals, and its own page is the only way left.
            if (!PermissionAnswer.interrupted(grantResults) && permissions.any {
                    checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED } && permissions.none {
                    checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED || shouldShowRequestPermissionRationale(it) })
                PermissionAnswer.openSettings(this)
            return
        }
        if (requestCode == REQUEST_BLUETOOTH) {
            if (BluetoothSwitch.mayAsk(this)) connectCalls(explain = false) else if (!PermissionAnswer.interrupted(grantResults)) openBluetoothSettings()
            return
        }
        if (requestCode == REQUEST_SETTINGS_NOTIFICATIONS) {
            DesktopPermissionList.answered(this, permissions)
            refreshPermissionList()
            renderSettingsOverview()
            return
        }
        if (requestCode == REQUEST_PAIRING_NOTIFICATIONS) {
            val action = pairingPermissionAction
            pairingPermissionAction = null
            if (PermissionAnswer.interrupted(grantResults) && action != null && !notificationsAskedAgain) {
                AppLog.i("NOTIFICATIONS: Android did not ask, asking again", false)
                notificationsAskedAgain = true
                notificationsAsked = false
                main.postDelayed({ if (visible && pairingPermissionAction == null) askForNotifications(action) }, ASK_AGAIN_MS)
                return
            }
            action?.invoke()
            return
        }
        if (requestCode != REQUEST_NETWORK) return
        val action = permissionAction
        permissionAction = null
        if (hasNetworkPermission() && visible) action?.invoke() else if (visible) {
            showState("Local network permission required", "Allow it in the app settings, then try again.")
        }
    }

    private fun savedEndpoint(): DexEndpoint? {
        return if (prefs.connectPort in 1..65535 && DexAccess.acceptsHost(prefs.host)) DexEndpoint(prefs.host, prefs.connectPort) else null
    }
    private fun manualEndpoint(port: EditText): DexEndpoint? {
        val address = host.text.toString().trim()
        val number = port.text.toString().toIntOrNull()
        if (!DexAccess.acceptsHost(address)) {
            host.error = "This phone's own IP is required"
            return null
        }
        if (number == null || number !in 1..65535) { port.error = "Enter a port from 1 to 65535"; return null }
        return DexEndpoint(address, number)
    }

    private fun openDebugSettings() {
        try { startActivity(PhonePairingService.wirelessDebuggingIntent()) }
        catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
    private fun watch(field: EditText, edited: () -> Unit) {
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { if (!applyingFields) edited() }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }
    private fun TextView.updateText(value: String) { if (text.toString() != value) text = value }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
