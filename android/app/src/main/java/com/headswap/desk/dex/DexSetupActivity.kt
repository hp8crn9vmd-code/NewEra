package com.headswap.desk.dex

import com.headswap.desk.link.ReceiverAudioCalibration
import android.Manifest
import android.app.Activity
import com.headswap.desk.reserve.ReserveBlock
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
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
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.headswap.desk.AppLog
import com.headswap.desk.AppLocale
import com.headswap.desk.BuildConfig
import com.headswap.desk.R
import com.headswap.desk.BridgeService
import com.headswap.desk.aa.AaPrefs
import com.headswap.desk.aa.DesktopResolution
import com.headswap.desk.CarLifeState
import com.headswap.desk.component.DesktopComponentEntry
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.MainActivity
import com.headswap.desk.ui.Actions
import com.headswap.desk.link.car.CarLifeConnectionMode
import com.headswap.desk.link.car.WirelessPrefs
import com.headswap.desk.link.car.WirelessCarLife
import com.headswap.desk.link.car.WirelessSetupActivity
import com.headswap.desk.ui.LogShare
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import rikka.shizuku.Shizuku

/** USB desktop setup; local ADB activation is a separate, explicit action. */
open class DexSetupActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }

    private var reserveCard: com.headswap.desk.reserve.ReserveCard? = null
    private var reserveResumed = false
    private lateinit var prefs: DexPrefs
    private val clusterPrefs by lazy { AaPrefs(this) }
    private lateinit var title: TextView
    private var reportedTitle = ""
    private var reportedHint = ""
    private lateinit var connectionBadge: DesktopSetupViews.StatusBadge
    private lateinit var statusLogButton: Button
    private lateinit var updateSection: LinearLayout
    private lateinit var updateTitle: TextView
    private var updateShown: String? = null
    private lateinit var updateStatus: TextView
    private lateinit var setupMissingList: LinearLayout
    private var setupMissingShown: List<InitialSetupStatusPolicy.Item>? = null
    private var connectFill = 0
    private lateinit var hint: TextView
    private lateinit var progress: ProgressBar
    private lateinit var installedVersions: TextView
    private lateinit var connectionModeChoice: Button
    private lateinit var wirelessSetupButton: Button
    private lateinit var connectionOptionsRow: DesktopSetupViews.NavigationRow
    private lateinit var connectionOptionsBody: LinearLayout
    private lateinit var connectionOptionsLock: TextView
    private var connectionOptionsExpanded = false
    private var pairingPermissionAction: (() -> Unit)? = null
    private lateinit var initialSetupSection: LinearLayout
    private lateinit var activationStatus: TextView
    private lateinit var activationStatusHint: TextView
    private lateinit var activationProgress: ProgressBar
    private lateinit var initialSetupIntro: LinearLayout
    private lateinit var setupReviewButton: Button
    private var homeAction = PhoneHomeActionPolicy.Action.ACTIVATE
    private lateinit var setupDoneButton: Button
    private var setupRequested = false
    private var phoneReplyAttempt: String? = null
    private lateinit var connectButton: Button
    private lateinit var phoneActivationSection: LinearLayout
    private lateinit var computerActivationSection: LinearLayout
    private lateinit var computerActivationInstructions: TextView
    private lateinit var phoneActivationButton: Button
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
    private lateinit var idleModeChoice: Button
    private lateinit var idleTimeoutChoice: Button
    private var idleModeHelp = ""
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
    private lateinit var desktopChoice: Button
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
    private val ui by lazy { DesktopSetupViews(this) }
    private var autoConnectSwitch: android.widget.Switch? = null
    private var autoConnectHint: TextView? = null
    private var autoConnectReverting = false

    private fun renderAutoConnectHint() {
        val pro = com.headswap.desk.reserve.ReserveTierAccess.isPro(this)
        setAutoConnectSwitch(pro && prefs.autoConnectUsb)
        val enabled = pro && !accessChoiceLocked()
        autoConnectSwitch?.let { if (it.isEnabled != enabled) it.isEnabled = enabled }
        autoConnectHint?.let {
            val visibility = if (pro) View.GONE else View.VISIBLE
            if (it.visibility != visibility) it.visibility = visibility
        }
    }

    private fun reserveBlockReason(): ReserveBlock? = ReserveBlock.reason(
        homeVisible = reserveResumed && ::homePage.isInitialized && homePage.isShown && homePage.visibility == View.VISIBLE,
        setupScreen = wizardStep,
        phoneDisplay = display?.displayId == android.view.Display.DEFAULT_DISPLAY,
        activeOrPending = accessChoiceLocked() || CarLifeState.running,
        disconnected = runCatching { getSystemService(UsbManager::class.java).accessoryList.isNullOrEmpty() }.getOrDefault(false),
        autoConnect = com.headswap.desk.reserve.ReserveTierAccess.automatic(this)
    )

    private fun applyAutoConnectSetting(on: Boolean) {
        if (on && !com.headswap.desk.reserve.ReserveTierAccess.isPro(this)) { renderAutoConnectHint(); return }
        prefs.autoConnectUsb = on
        setAutoConnectSwitch(on)
        Actions.observeUsbConnection(this)
        renderAccessControls()
        reserveCard?.refresh()
    }

    private fun requestRechargeAutoConnectOff() {
        if (reserveBlockReason() != ReserveBlock.AUTO_CONNECT) return
        AlertDialog.Builder(this).setTitle("Turn off automatic connection?")
            .setMessage("NewEra will connect only when you tap Connect. After recharging, you can turn automatic connection back on under Connection options.")
            .setNegativeButton("Keep on", null)
            .setPositiveButton("Turn off") { _, _ ->
                if (reserveBlockReason() == ReserveBlock.AUTO_CONNECT) applyAutoConnectSetting(false)
                else reserveCard?.refresh()
            }.show()
    }

    /** Moves the switch without treating it as the user's choice. */
    private fun setAutoConnectSwitch(on: Boolean) {
        val sw = autoConnectSwitch ?: return
        if (sw.isChecked == on) return
        autoConnectReverting = true
        sw.isChecked = on
        autoConnectReverting = false
    }
    private lateinit var homePage: ScrollView
    private lateinit var settingsPage: ScrollView
    private lateinit var settingsSurface: LinearLayout
    private var homeScrollToRestore: Int? = null
    private lateinit var settingsNavigator: DesktopSettingsNavigator
    private lateinit var activationAccessRow: DesktopSetupViews.PermissionRow
    private lateinit var appPermissionList: LinearLayout
    private val wizardStep get() = this is DesktopWizardActivationActivity
    private var wizardProfileAvailable = false
    private lateinit var autoMusicChoice: DesktopSetupViews.Toggle
    private lateinit var imageSettings: LinearLayout
    private lateinit var audioSettings: LinearLayout
    private lateinit var phoneSettings: LinearLayout
    private lateinit var phoneControlDetails: LinearLayout
    private lateinit var accessChoice: Button
    private lateinit var adbOptions: Button
    private var manualAdbOpen = false
    private lateinit var adbAdvanced: LinearLayout
    private lateinit var finishComputerAccess: Button
    private lateinit var accessHint: TextView
    private lateinit var accessChangeHint: TextView
    private lateinit var densityChoice: Button
    private lateinit var resolutionChoice: Button
    private lateinit var fpsChoice: Button
    private var videoTuningHelp = ""
    private lateinit var usbAudioChoice: DesktopSetupViews.Toggle
    private var usbAudioHelp = ""
    private lateinit var usbAudioStatus: TextView
    private lateinit var panelControlChoice: DesktopSetupViews.Toggle
    private lateinit var navigationChoice: DesktopSetupViews.Toggle
    private lateinit var streetNamesChoice: DesktopSetupViews.Toggle
    private var panelControlHelp = ""
    private lateinit var panelControlStatus: TextView
    private var densityHelp = ""
    private lateinit var dpiAppsButton: Button
    private val densityPresets = listOf(0, 128, 160, 200)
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
        private const val REQUEST_SHIZUKU = 1005
        private const val DISCOVERY_TIMEOUT_MS = 12_000L
        // Survives Activity recreation: returning to the app cannot start a second ADB worker.
        private val workerBusy = AtomicBoolean(false)
        private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "dex-setup").apply { isDaemon = true } }
    }

    private val refresh = object : Runnable {
        override fun run() {
            if (!visible) return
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
            if (!WirelessCarLife.preferUsb(this@DexSetupActivity)) {
                continuePendingConnection()
                when {
                    stopped -> {
                        observedStop = true
                        cancelContinuation()
                        showState(getString(R.string.ux_stopped), "Tap Connect to start.")
                    }
                    desktopConnectionReady() -> showState(desktopName, DesktopAudioState.status)
                    BridgeService.alive -> showState("Connecting over Wi-Fi…", CarLifeState.status, busy = true)
                    workerBusy.get() || permissionAction != null || shizukuPermissionToken != null ||
                        flow.phase in setOf(DexSetupFlow.Phase.FIND_PAIRING, DexSetupFlow.Phase.PAIRING,
                            DexSetupFlow.Phase.FIND_CONNECT, DexSetupFlow.Phase.PROBING, DexSetupFlow.Phase.ACTIVATING) -> Unit
                    !DesktopAccess.isReadyForProjection(this@DexSetupActivity) -> showAccessSetup()
                    else -> { armed = false; monitorBridge = false; showState(getString(R.string.ux_ready), "Wi-Fi CarLife") }
                }
                requestRender()
                main.postDelayed(this, nextRefreshDelay())
                return
            }
            Actions.observeUsbConnection(this@DexSetupActivity)
            if (stopped) {
                observedStop = true
                cancelContinuation()
                showState(getString(R.string.ux_stopped), if (Actions.isManualConnect()) "Tap Connect to start." else "Plug in USB or tap Connect.")
                main.postDelayed(this, nextRefreshDelay())
                return
            }
            if (WirelessPrefs(this@DexSetupActivity).mode == CarLifeConnectionMode.USB && Actions.isUsbDetachedIdle()) {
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
                    desktopConnectionReady() -> showState(desktopName,
                        if (prefs.usbPlaybackAudio) DesktopAudioState.status else "Audio on phone")
                    DexState.running && CarLifeState.running -> showState("Waiting for CarLife…",
                        "Open CarLife on the head unit.", busy = true)
                    Actions.lastUsbResult.state == Actions.UsbScanState.FAILED && !BridgeService.alive -> {
                        armed = false
                        lastError = Actions.lastUsbResult.detail.orEmpty()
                        showState("USB didn't connect", "Replug the cable and tap Connect.")
                    }
                    Actions.lastUsbResult.state == Actions.UsbScanState.WAITING_FOR_ACCESSORY -> {
                        showUsbResult(Actions.lastUsbResult)
                    }
                    bridgeStartedAt != 0L && now - bridgeStartedAt > 40_000 -> {
                        armed = false
                        showState("No video yet", "Tap Connect to retry.")
                    }
                    BridgeService.alive -> showState("Starting $desktopName…", "Waiting for CarLife.", busy = true)
                }
            }
            // This only checks USB, never ADB. The USB gate deduplicates permission dialogs/starts.
            if (armed && !screenBusy && !CarLifeState.running && !monitorBridge && now - lastUsbScanAt >= 1_500) {
                scanUsb(retryPermission = false)
            }
            detail.updateText(buildString {
                if (lastDiscovery.isNotBlank()) append(lastDiscovery).append('\n')
                if (lastError.isNotBlank()) append(lastError).append('\n')
                append("Desktop: ").append(DexState.status)
                append("\nCarLife: ").append(CarLifeState.status)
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
    private val settingsShown: Boolean get() = ::settingsSurface.isInitialized && settingsSurface.visibility == View.VISIBLE

    /**
     * Fast polling only while something is changing (connecting, activating, a dialog pending).
     * A steady connected or stopped screen refreshes at a calmer rate to save battery; user
     * actions still re-render immediately through their own handlers.
     */
    private fun nextRefreshDelay(): Long = DesktopRefreshPolicy.delayMs(
        transitional = screenBusy || armed || deferredConnect || restartAt != 0L || workerBusy.get() ||
            permissionAction != null || shizukuPermissionToken != null || activationStopPending ||
            PhonePairingService.active || phoneLaunchCommitted ||
            connectionButtonState == DesktopConnectionButtonPolicy.State.CONNECTING,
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
        prefs = DexPrefs(this)
        completeInitialSetupIfReady()
        launchInitialSetup = savedInstanceState == null && prefs.initialSetupAutoPending &&
            !prefs.initialSetupCompleted && !intent.getBooleanExtra(EXTRA_SHOW_ACTIVATION, false) &&
            !intent.getBooleanExtra(EXTRA_SHOW_PERMISSIONS, false) &&
            !intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false)
        prefs.enabled = true
        setupRequested = savedInstanceState?.getBoolean("setup_requested") == true || intent.getBooleanExtra(EXTRA_SHOW_ACTIVATION, false)
        manualAdbOpen = savedInstanceState?.getBoolean("manual_adb_open") == true
        connectionOptionsExpanded = savedInstanceState?.getBoolean("connection_options_expanded") == true
        homeScrollToRestore = savedInstanceState?.getInt("home_scroll")
        buildView()
        openSettings(savedInstanceState?.getBoolean("settings_open") == true)
        settingsNavigator.restore(savedInstanceState)
        if (savedInstanceState == null) {
            if (intent.getBooleanExtra(EXTRA_SHOW_PERMISSIONS, false)) openPermissionSettings()
            else if (setupRequested) openActivationSetup()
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
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, usbFilter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(usbReceiver, usbFilter)
        receiverRegistered = true

    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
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
            stopped -> showState(getString(R.string.ux_stopped), if (Actions.isManualConnect()) "Tap Connect to start." else "Plug in USB or tap Connect.")
            WirelessPrefs(this).mode == CarLifeConnectionMode.USB && Actions.isUsbDetachedIdle() -> showUsbDetached()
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
        cancelContinuation()
        code.text.clear()
        phonePairCode.text.clear()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        reserveResumed = true
        selectedPanel = DesktopComponents.selected(this)
        com.headswap.desk.update.Updater.maybeCheck(this)
        renderInstalledVersions()
        main.post { if (!isFinishing) maybeAutoReactivate() }
        if (wizardStep) wizardProfileAvailable = DesktopOnboardingActivity.profileAvailable(this, prefs)
        refreshPermissionList()
        renderAccessControls()
        navigationChoice.control.isChecked = clusterPrefs.metaNavi
        streetNamesChoice.control.isChecked = clusterPrefs.metaNaviStreetNames
        phoneIdle.onStart()
        renderAutoConnectHint()
    }



    override fun onPause() {
        reserveResumed = false
        phoneIdle.onStop()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (::prefs.isInitialized) phoneIdle.onFocusChanged(hasFocus)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (::prefs.isInitialized) phoneIdle.onUserInteraction()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("settings_open", settingsShown)
        settingsNavigator.save(outState)
        outState.putInt("home_scroll", homeScrollToRestore ?: homePage.scrollY)
        outState.putBoolean("connection_options_expanded", connectionOptionsExpanded)
        outState.putBoolean("manual_adb_open", manualAdbOpen)
        outState.putBoolean("setup_requested", setupRequested)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        reserveCard?.dispose()
        reserveCard = null
        closeDiscovery()
        if (shizukuListenersRegistered) {
            Shizuku.removeBinderReceivedListener(shizukuReceived)
            Shizuku.removeBinderDeadListener(shizukuDead)
            Shizuku.removeRequestPermissionResultListener(shizukuPermissionResult)
        }
        if (receiverRegistered) unregisterReceiver(usbReceiver)

        super.onDestroy()
    }

    private fun buildView() {
        val frame = FrameLayout(this).apply { setBackgroundColor(ui.background) }
        window.setDecorFitsSystemWindows(false)
        frame.setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        fun page(content: LinearLayout): ScrollView = ScrollView(this).apply {
            isFillViewport = true
            content.setPadding(dp(16), dp(12), dp(16), dp(24))
            content.isFocusableInTouchMode = true
            addView(ui.readableWidth(content))
        }
        val home = ui.column()
        val settings = ui.column()
        homePage = page(home).apply {
            frame.addView(this, FrameLayout.LayoutParams(-1, -1))
            addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                val position = homeScrollToRestore
                if (position != null && view.visibility == View.VISIBLE && height > 0) {
                    scrollTo(0, position)
                    homeScrollToRestore = null
                }
            }
        }
        val settingsHeader = ui.column().apply { setPadding(dp(16), dp(12), dp(16), 0) }
        settingsPage = page(settings)
        settingsSurface = ui.column().apply {
            addView(ui.readableWidth(settingsHeader), LinearLayout.LayoutParams(-1, -2))
            addView(settingsPage, LinearLayout.LayoutParams(-1, 0, 1f))
            visibility = View.GONE
            frame.addView(this, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(frame)

        val header = LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            home.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        ui.brand(header, 36)
        val headerCopy = ui.column()
        header.addView(headerCopy, LinearLayout.LayoutParams(0, -2, 1f))
        ui.text(headerCopy, "NewEra", 20f, true).apply {
            setPadding(0, 0, 0, 0)
            isAccessibilityHeading = true
        }
        installedVersions = ui.text(headerCopy, "", 12f).apply { setPadding(0, 0, 0, 0) }
        renderInstalledVersions()
        ui.iconButton(header, R.drawable.ic_settings, getString(R.string.ux_settings)) { openSettings(true) }
        updateSection = ui.section(home, highlighted = true).apply { visibility = View.GONE }
        updateTitle = ui.text(updateSection, "", 18f, true)
        val updateActions = ui.buttonRow(updateSection)
        ui.inRow(ui.button(updateActions, "Update now", DesktopSetupViews.Emphasis.PRIMARY) {
            com.headswap.desk.update.Updater.start(this)
        }, first = true)
        ui.inRow(ui.button(updateActions, "Later", DesktopSetupViews.Emphasis.QUIET) {
            updateShown?.let { com.headswap.desk.update.Updater.dismiss(this, it) }
            renderUpdateBanner()
        }, first = false)
        initialSetupSection = ui.section(home, highlighted = true)
        ui.text(initialSetupSection, getString(R.string.ux_setup_remaining), 18f, true)
        initialSetupIntro = ui.group(initialSetupSection)
        setupMissingList = ui.group(initialSetupIntro)
        setupReviewButton = ui.button(initialSetupIntro, getString(R.string.ux_review_setup), DesktopSetupViews.Emphasis.QUIET) { openRequiredSetup() }
        settingsNavigator = DesktopSettingsNavigator(ui, settingsPage, settings, settingsHeader) {
            if (wizardStep) returnToWizardPermissions() else if (intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false)) finish() else openSettings(false)
        }
        val activation = settingsNavigator.subpage("activation", getString(R.string.ux_activation), "", R.drawable.ic_power)
        if (wizardStep) ui.text(activation, "Initial setup · 3 of 3", 14f)
        activationStatus = ui.text(activation, "", 20f, true).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        activationStatusHint = ui.text(activation, "", 14f)
        activationProgress = ProgressBar(this).apply {
            visibility = View.GONE
            activation.addView(this, LinearLayout.LayoutParams(dp(28), dp(28)))
        }
        val connection = ui.section(home)
        connectionBadge = ui.statusBadge(connection)
        title = ui.text(connection, getString(R.string.ux_ready_to_set_up), 22f, true).apply {
            isAccessibilityHeading = true
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        hint = ui.text(connection, "", 15f).apply { visibility = View.GONE }
        accessHint = ui.text(connection, "", 13f)
        progress = ProgressBar(this).apply {
            visibility = View.GONE
            indeterminateTintList = ColorStateList.valueOf(NewEraPalette.accent)
            connection.addView(this, LinearLayout.LayoutParams(dp(28), dp(28)).apply { topMargin = dp(4) })
        }
        connectButton = ui.button(connection, getString(R.string.ux_connect), DesktopSetupViews.Emphasis.PRIMARY) {
            // Honor the action the user saw, even if USB disconnected since the last refresh.
            when (homeAction) {
                PhoneHomeActionPolicy.Action.DISCONNECT, PhoneHomeActionPolicy.Action.CANCEL -> stop()
                PhoneHomeActionPolicy.Action.CONNECT -> {
                    if (!com.headswap.desk.reserve.ReserveAdLease.inUse()) beginConnect(explicit = true)
                }
                PhoneHomeActionPolicy.Action.FINISH_SETUP -> openRequiredSetup()
                PhoneHomeActionPolicy.Action.ACTIVATE -> openActivationSetup()
                PhoneHomeActionPolicy.Action.SET_UP_WIFI -> if (!accessChoiceLocked() && !com.headswap.desk.reserve.ReserveAdLease.inUse()) {
                    WirelessCarLife.configure(this)
                }
                PhoneHomeActionPolicy.Action.CHOOSE_PROFILE -> if (!accessChoiceLocked()) {
                    DesktopProfilePicker.show(this, prefs.desktopMode, { !accessChoiceLocked() }, ::selectDesktopProfile)
                }
                PhoneHomeActionPolicy.Action.ACTIVATING, PhoneHomeActionPolicy.Action.RECHARGING -> Unit
            }
        }
        statusLogButton = ui.button(connection, "Send log", DesktopSetupViews.Emphasis.QUIET) { LogShare.shareLog(this) }.apply { visibility = View.GONE }
        phoneScreenButton = ui.button(connection, "Turn off phone panel") { togglePhoneScreen() }
        phoneCurtainButton = ui.button(connection, "Turn off phone screen") {
            phoneIdle.showNow(manualCurtain = true)
        }
        phoneScreenHint = ui.text(connection, "", 13f)



        reserveCard?.dispose()
        reserveCard = com.headswap.desk.reserve.ReserveCard(this,
            blockedReason = ::reserveBlockReason,
            onDisableAutoConnect = ::requestRechargeAutoConnectOff
        ).also { card ->
            home.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); bottomMargin = dp(12) })
        }
        val options = ui.group(home)
        connectionOptionsRow = ui.navigation(options, getString(R.string.ux_connection_options)) {
            connectionOptionsExpanded = !connectionOptionsExpanded
            showConnectionOptions()
        }
        connectionOptionsBody = ui.section(options)
        desktopChoice = ui.choice(connectionOptionsBody, getString(R.string.ux_profile_choice, desktopProfileName)) {
            if (!accessChoiceLocked()) DesktopProfilePicker.show(this, prefs.desktopMode, { !accessChoiceLocked() }, ::selectDesktopProfile)
        }
        connectionModeChoice = ui.choice(connectionOptionsBody, "") {
            if (!accessChoiceLocked()) {
                val wireless = WirelessPrefs(this)
                val choices = CarLifeConnectionMode.entries.toTypedArray()
                AlertDialog.Builder(this).setTitle(R.string.ux_connection_type)
                    .setSingleChoiceItems(arrayOf("USB", "Wi-Fi", getString(R.string.ux_automatic)), choices.indexOf(wireless.mode)) { dialog, index ->
                        dialog.dismiss()
                        if (!accessChoiceLocked()) wireless.mode = choices[index]
                        renderAccessControls()
                    }.setNegativeButton("Cancel", null).show()
            }
        }
        ui.help(connectionModeChoice, "Connection type") {
            "USB uses the cable. Wi-Fi uses the configured wireless head unit. Automatic uses USB when the cable is connected, otherwise Wi-Fi."
        }
        wirelessSetupButton = ui.button(connectionOptionsBody, getString(R.string.ux_wireless_setup)) {
            startActivity(Intent(this, WirelessSetupActivity::class.java))
        }
        val autoConnect = ui.toggle(connectionOptionsBody, getString(R.string.ux_auto_connect), prefs.autoConnectUsb) { checked ->
            if (autoConnectReverting) return@toggle
            applyAutoConnectSetting(checked)
        }
        autoConnectSwitch = autoConnect.control
        ui.help(autoConnect.row, "Connect automatically") {
            "On: CarLife starts as soon as the cable is connected.\n\nOff: CarLife starts only when you tap “Connect”, and stays stopped after the cable is unplugged until you tap it again."
        }
        autoConnectHint = ui.text(connectionOptionsBody,
            "Automatic connection needs Drive Reserve. Maps and Phone are available with a manual connection.", 13f)
        connectionOptionsLock = ui.text(connectionOptionsBody, "", 13f).apply { visibility = View.GONE }
        showConnectionOptions()
        // The next action is always the first card; update announcements never displace it.
        home.removeView(connection)
        home.addView(connection, 1)
        home.removeView(options)
        home.addView(options, home.indexOfChild(initialSetupSection) + 1)
        home.removeView(updateSection)
        home.addView(updateSection)

        accessChoice = ui.choice(activation, "") { chooseAccessMode() }
        accessChangeHint = ui.text(activation, "", 13f)
        phoneActivationSection = ui.group(activation)
        ui.text(phoneActivationSection,
            "1. Connect to Wi-Fi and tap “Activate”: Wireless debugging opens.\n2. Turn it on. First time only: tap “Pair device with pairing code”.\n3. Enter the 6 digits in the NewEra notification. Done.", 14f)
        phoneActivationHint = ui.text(phoneActivationSection, "", 14f)
        phonePairSection = ui.group(phoneActivationSection).apply { visibility = View.GONE }
        ui.text(phonePairSection, "Find the code under Wireless debugging → Pair device with pairing code, and keep that dialog open. Reply in the NewEra notification, or use split screen to type it here.", 13f)
        phonePairCode = field(phonePairSection, "6-digit code", "", 1005, secret = true, legacyBusyControl = false)
        phoneActivationButton = ui.button(phoneActivationSection, "Activate", DesktopSetupViews.Emphasis.PRIMARY) {
            if (PhonePairingService.replyAttempt() != null) beginPhonePair() else beginPhoneActivation()
        }
        cancelPhoneActivationButton = ui.button(phoneActivationSection, "Cancel activation", DesktopSetupViews.Emphasis.QUIET) {
            PhonePairingService.snapshot.attempt?.let { PhonePairingService.cancel(this, it) }
            renderAccessControls()
        }
        computerActivationSection = ui.group(activation)
        computerActivationInstructions = ui.text(computerActivationSection, "", 14f).apply { setTextIsSelectable(true) }
        ui.text(computerActivationSection,
            "On Android 17, auto-restore after USB reconnect also needs one Wi-Fi activation.", 13f)
        if (wizardStep) {
            ui.text(computerActivationSection, "Copies the commands to run on a computer.", 13f)
            wizardComputerAction = ui.button(computerActivationSection, "Activate", DesktopSetupViews.Emphasis.PRIMARY) {
                val guide = DesktopActivationGuide.instructions(prefs.usbPlaybackAudio, prefs.desktopPanelControl)
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("NewEra activation", guide))
                android.widget.Toast.makeText(this, "Instructions with commands copied", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        ui.button(computerActivationSection, "Download Android Platform Tools") {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DesktopActivationGuide.PLATFORM_TOOLS_URL))) }
                .onFailure { android.widget.Toast.makeText(this, "Open developer.android.com/tools/releases/platform-tools", android.widget.Toast.LENGTH_LONG).show() }
        }
        shizukuSetup = ui.group(activation).apply { visibility = View.GONE }

        shizukuHelp = ui.text(shizukuSetup, "1. Start Shizuku.\n2. Tap “Grant Shizuku access”.\nAfter a phone restart, start Shizuku again.")
        shizukuManagerButton = ui.button(shizukuSetup, "Open Shizuku") { openShizuku() }
        shizukuGrantButton = ui.button(shizukuSetup, "Grant Shizuku access", DesktopSetupViews.Emphasis.PRIMARY) { beginShizuku(explicit = true) }

        setup = ui.group(activation)
        ui.text(setup, "DeX pairing over ADB", 16f, true)
        ui.text(setup, "1. Turn on Wi-Fi and Wireless debugging.\n2. Open Settings and NewEra in split screen.\n3. Choose “Pair device with pairing code”.")
        ui.text(setup, "Keep the code dialog open. Only the code is needed; NewEra finds the phone by itself.", 14f, true)
        ui.button(setup, "Open debugging settings") { withNetworkPermission { openDebugSettings() } }
        code = field(setup, "6-digit code", "", 1003, secret = true)
        ui.button(setup, "Pair and connect", DesktopSetupViews.Emphasis.PRIMARY) { beginPair(manual = false) }.also(inputViews::add)

        adbOptions = ui.button(activation, "Enter address and ports manually") {
            manualAdbOpen = !manualAdbOpen
            renderAccessControls()
        }
        adbAdvanced = ui.group(activation)
        ui.text(adbAdvanced, "Usually not needed.", 13f)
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

        setupDoneButton = ui.button(activation, "To home screen", DesktopSetupViews.Emphasis.QUIET) {
            if (wizardStep) {
                wizardProfileAvailable = DesktopOnboardingActivity.profileAvailable(this, prefs)
                if (wizardCanFinish()) {
                    prefs.initialSetupCompleted = true
                    prefs.initialSetupAutoPending = false
                    prefs.initialSetupInProgress = false
                    finish()
                } else renderAccessControls()
                return@button
            }
            if (intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false)) {
                finish()
                return@button
            }
            setupRequested = false
            openSettings(false)
            renderAccessControls()
        }
        if (wizardStep) ui.button(activation, "Close setup", DesktopSetupViews.Emphasis.QUIET) {
            prefs.initialSetupInProgress = false
            finish()
        }
        finishComputerAccess = ui.button(activation, "End access and close NewEra") {
            finishActivationForBackendChange()
        }
        activationRepairSection = ui.section(activation, "Activation setup not finished").apply { visibility = View.GONE }
        activationRepairHint = ui.text(activationRepairSection, "")
        activationRepairButton = ui.button(activationRepairSection, "Fix activation setup") { confirmRestoreDebugMode() }
        detail = ui.text(adbAdvanced, "", 12f).apply { setTextIsSelectable(true) }
        watch(host) { hostEdited = true }
        watch(pairPort) { pairPortEdited = true }
        watch(connectPort) { connectPortEdited = true }
        setup.visibility = if (prefs.useDesktopService || prefs.hasPaired) View.GONE else View.VISIBLE

        buildDisplaySettings()
        buildOutputSettings()
        buildPermissionSettings()
        val updates = settingsNavigator.subpage("updates", "Updates", "Check for verified app updates", R.drawable.ic_refresh)
        updateStatus = ui.text(updates, "", 14f)
        val autoUpdate = ui.toggle(updates, "Check for updates automatically",
            com.headswap.desk.update.UpdatePrefs(this).enabled) { on ->
            com.headswap.desk.update.UpdatePrefs(this).enabled = on
            if (on) com.headswap.desk.update.Updater.maybeCheck(this)
        }
        ui.help(autoUpdate.row, "Check for updates automatically") {
            "NewEra checks its GitHub releases when the app opens. Updates are verified (checksum, package name and signature) before Android's installer opens."
        }
        ui.button(updates, "Check for updates") {
            if (com.headswap.desk.update.Updater.available(this) != null) com.headswap.desk.update.Updater.start(this)
            else com.headswap.desk.update.Updater.check(this, manual = true)
        }
        val maintenance = settingsNavigator.subpage("maintenance", getString(R.string.ux_settings_support), "Setup and diagnostic logs", R.drawable.ic_report)
        ui.button(maintenance, "Run initial setup again") {
            prefs.initialSetupInProgress = false
            setupResumeScheduled = false
            startActivity(Intent(this, DesktopOnboardingActivity::class.java))
        }
        ui.button(maintenance, "Send log") { LogShare.shareLog(this) }
        settingsNavigator.pinFirst("activation", "permissions")
        renderAccessControls()
    }

    private fun buildDisplaySettings() {
        imageSettings = settingsNavigator.subpage("video", "Video and display", "Resolution, interface size and bitrate", R.drawable.ic_video)
        resolutionChoice = ui.choice(imageSettings, "") {
            if (!accessChoiceLocked()) {
                val values = DesktopResolution.entries
                android.app.AlertDialog.Builder(this).setTitle("Head unit screen resolution")
                    .setSingleChoiceItems(values.map { it.title }.toTypedArray(), values.indexOf(prefs.desktopResolution)) { dialog, index ->
                        dialog.dismiss()
                        if (!accessChoiceLocked()) {
                            if (values[index] == DesktopResolution.CUSTOM) showCustomResolution()
                            else prefs.desktopResolution = values[index]
                        }
                        renderAccessControls()
                    }.setNegativeButton("Cancel", null).show()
            }
        }
        densityChoice = ui.choice(imageSettings, "") {
            if (!accessChoiceLocked()) {
                val densityValues = (densityPresets + prefs.desktopDensity).distinct()
                android.app.AlertDialog.Builder(this).setTitle("Interface size on the head unit")
                    .setSingleChoiceItems((densityValues.map { if (it == 0) "Auto — matches the selected resolution" else "$it DPI" } + "Custom size…").toTypedArray(),
                        densityValues.indexOf(prefs.desktopDensity)) { dialog, index ->
                        dialog.dismiss()
                        if (!accessChoiceLocked()) {
                            if (index == densityValues.size) showCustomDensity()
                            else prefs.desktopDensity = densityValues[index]
                        }
                        renderAccessControls()
                    }.setNegativeButton("Cancel", null).show()
            }
        }
        fpsChoice = ui.choice(imageSettings, "") {
            if (!accessChoiceLocked()) {
                val values = (listOf(1, 2, 4, 6, 8, 12, 16, 20) + prefs.desktopBitrateMbps).distinct().sorted()
                AlertDialog.Builder(this).setTitle("Video bitrate")
                    .setSingleChoiceItems((values.map { "$it Mbps" } + "Custom bitrate…").toTypedArray(),
                        values.indexOf(prefs.desktopBitrateMbps)) { dialog, index ->
                        dialog.dismiss()
                        if (!accessChoiceLocked()) {
                            if (index == values.size) showCustomBitrate()
                            else prefs.desktopBitrateMbps = values[index]
                        }
                        renderAccessControls()
                    }.setNegativeButton("Cancel", null).show()
            }
        }
        ui.help(resolutionChoice, "Head unit screen resolution") { densityHelp }
        ui.help(densityChoice, "Interface size on the head unit") {
            "The selected DPI sets the interface size on the head unit. The phone's display scaling is kept.\n\n$densityHelp"
        }
        ui.help(fpsChoice, "Video bitrate") { videoTuningHelp }
        dpiAppsButton = ui.button(imageSettings, "Fix app DPI") {
            startActivity(Intent(this, DpiCorrectionActivity::class.java))
        }
        ui.help(dpiAppsButton, "Fix app DPI") {
            "Choose apps that need individual scaling correction. It applies in Android Desktop on the next connection. The phone's display scaling is kept."
        }
    }

    /** Local installed package versions only; never called from the periodic status renderer. */
    private fun renderInstalledVersions() {
        installedVersions.updateText("Version ${BuildConfig.VERSION_NAME}")
    }

    private fun buildOutputSettings() {
        audioSettings = settingsNavigator.subpage("audio", "Audio", "Output, synchronization and playback", R.drawable.ic_equalizer)
        usbAudioChoice = ui.toggle(audioSettings, "Send audio over USB (CarLife)", prefs.usbPlaybackAudio) { checked ->
            if (!applyingAccessChoice && !accessChoiceLocked() && prefs.useDelegated) {
                prefs.usbPlaybackAudio = checked
                renderAccessControls()
            }
        }
        ui.help(usbAudioChoice.row, "Send audio over USB (CarLife)") { usbAudioHelp }
        usbAudioStatus = ui.text(audioSettings, "", 13f)
        ui.button(audioSettings, "Audio sync") { showReceiverAudioTiming() }
        autoMusicChoice = ui.toggle(audioSettings, "Automatically resume music on connection", prefs.autoMusicPlayback) {
            prefs.autoMusicPlayback = it
        }
        ui.help(autoMusicChoice.row, "Automatically resume music on connection") {
            "In “NewEra access” mode, music resumes once video and audio are ready. Open the player and start a track first: this feature resumes existing playback. Auto-resume isn't available in Shizuku mode yet."
        }
        phoneSettings = settingsNavigator.subpage("phone-display", "Phone screen control", "", R.drawable.ic_video)
        ui.text(phoneSettings, "Turn the phone screen off while connected.", 14f)
        panelControlChoice = ui.toggle(phoneSettings, "Phone display control", prefs.desktopPanelControl) { checked ->
            if (!applyingAccessChoice && !accessChoiceLocked()) {
                prefs.desktopPanelControl = checked
                phoneIdle.refresh()
                renderAccessControls()
            }
        }
        ui.help(panelControlChoice.row, "Phone display control") { panelControlHelp }
        phoneControlDetails = ui.group(phoneSettings)
        panelControlStatus = ui.text(phoneControlDetails, "", 13f)
        idleModeChoice = ui.choice(phoneControlDetails, "Screen-off method") {
            val modes = listOf(PhoneIdleMode.PANEL, PhoneIdleMode.CURTAIN)
            android.app.AlertDialog.Builder(this).setTitle("Phone screen-off method")
                .setSingleChoiceItems(modes.map { it.label }.toTypedArray(), modes.indexOf(prefs.phoneScreenMode)) { dialog, index ->
                    prefs.phoneScreenMode = modes[index]
                    dialog.dismiss()
                    phoneIdle.refresh()
                    renderAccessControls()
                }.setNegativeButton("Cancel", null).show()
        }
        ui.help(idleModeChoice, "Phone screen-off method") { idleModeHelp }
        idleTimeoutChoice = ui.choice(phoneControlDetails, "Turn off via ▾") {
            val choices = PhoneIdleTimeout.entries
            android.app.AlertDialog.Builder(this).setTitle("Turn off the screen when connected to CarLife")
                .setSingleChoiceItems((choices.map { it.label } + "No timer").toTypedArray(),
                    if (prefs.phoneTimerEnabled) prefs.phoneIdleTimeout.ordinal else choices.size) { dialog, index ->
                    prefs.phoneTimerEnabled = index < choices.size
                    if (index < choices.size) prefs.phoneIdleTimeout = choices[index]
                    dialog.dismiss()
                    phoneIdle.refresh()
                    renderPhoneScreenControl()
                }.setNegativeButton("Cancel", null).show()
        }
        ui.help(idleTimeoutChoice, "Phone screen timeout") {
            "Choose the idle time while connected to CarLife. “Same as phone” uses the system timeout; “No timer” disables automatic screen-off.\n\n$idleModeHelp"
        }
        val hud = settingsNavigator.subpage("cluster", "Instrument cluster and HUD", "Navigation and street-name prompts", R.drawable.ic_car)
        ui.text(hud, "Navigation and media information are sent only to compatible instrument clusters and HUDs.", 14f)
        navigationChoice = ui.toggle(hud, "Navigation prompts on the instrument cluster and HUD", clusterPrefs.metaNavi) {
            clusterPrefs.metaNavi = it
            renderSettingsOverview()
        }
        ui.help(navigationChoice.row, "Navigation prompts on the instrument cluster and HUD") {
            "Allow NewEra notification access and start route guidance. On Android 16 and newer, NewEra can also take the turn and distance from the Navigator or Maps card in the open head unit window. Prompts appear if the head unit subscribes to navigation."
        }
        streetNamesChoice = ui.toggle(hud, "Show street name prompts", clusterPrefs.metaNaviStreetNames) {
            clusterPrefs.metaNaviStreetNames = it
        }
        ui.help(streetNamesChoice.row, "Show street name prompts") {
            "Sends the street name of the next maneuver to a compatible instrument cluster or HUD. Display and screen selection depend on the car. Experimental feature."
        }
        val appNotifications = ui.button(hud, "App notification settings") {
            openNotificationSettings(Intent(Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS),
                Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS,
                "Open app notification settings on the phone and allow notifications for your navigation app.")
        }
        ui.help(appNotifications, "App notification settings") {
            "Opens Android system settings. Allow your navigation app's route guidance notifications so NewEra can pass on prompts."
        }

    }

    private fun showReceiverAudioTiming() {
        val selected = ReceiverAudioCalibration.selected(this)
        val dialog = AlertDialog.Builder(this).setTitle("Audio sync")
        if (selected == null) {
            dialog.setMessage("Sync works automatically. After the first CarLife connection, you can set an offset for your head unit here.")
                .setPositiveButton("Got it", null).show()
            return
        }
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(4))
            setSingleLine(); setText(selected.ms.toString()); selectAll()
            contentDescription = "Additional audio delay, milliseconds"
        }
        val alert = dialog.setMessage("${selected.name}\n\nNewEra syncs the streams automatically. If audio from the CarLife speakers is still ahead of the picture, specify by how much: from 0 to 2000 ms. 0 means automatic only. This offset doesn't apply to Bluetooth.")
            .setView(input).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create()
        alert.setOnShowListener {
            alert.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val ms = input.text.toString().toIntOrNull()
                if (ms == null || ms !in 0..ReceiverAudioCalibration.MAX_MS) input.error = "Enter 0 to 2000 ms"
                else { ReceiverAudioCalibration.set(this, selected, ms); alert.dismiss() }
            }
        }
        alert.show()
    }

    private fun buildPermissionSettings() {
        val permissions = settingsNavigator.subpage("permissions", getString(R.string.ux_settings_permissions), "", R.drawable.ic_shield)
        ui.help(ui.text(permissions, "Permission status", 16f, true), "Permission status") {
            "A green check means access is granted, a red cross means it isn't. Tap a row to set up the permission. The status updates when you return."
        }
        appPermissionList = ui.group(permissions)
        refreshPermissionList()
    }

    private fun refreshPermissionList() {
        if (!::appPermissionList.isInitialized) return
        appPermissionList.removeAllViews()
        DesktopPermissionList(this, ui).headswap(appPermissionList) { parent ->
            activationAccessRow = ui.permission(parent, "Desktop access") { openActivationSetup() }
            val access = DesktopAccess.isReady(this)
            activationAccessRow.update(access, if (access) "Permissions granted" else "App activation required")
        }
    }

    private fun hasNotificationAccess(): Boolean = runCatching {
        getSystemService(android.app.NotificationManager::class.java).isNotificationListenerAccessGranted(
            android.content.ComponentName(this, com.headswap.desk.cluster.ClusterNavigationListener::class.java))
    }.getOrDefault(false)

    private fun renderSettingsOverview() {
        if (!::settingsNavigator.isInitialized || !settingsShown) return
        settingsNavigator.summary("cluster", if (clusterPrefs.metaNavi) "Navigation prompts enabled" else "Navigation prompts disabled")
        val listener = hasNotificationAccess()
        val battery = DesktopOnboardingActivity.batteryExempt(this)
        val notificationBlock = PhonePairingService.notificationBlock(this, needsCode = true)
        val missing = mutableListOf<String>()
        val usbRequired = DesktopUsbDebugging.required(this)
        val usbState = DesktopUsbDebugging.state(this)
        if (usbRequired && usbState == DesktopUsbDebuggingPolicy.State.DISABLED) missing += "USB debugging"
        if (!DesktopAccess.isReady(this)) missing += "app activation"
        if (clusterPrefs.metaNavi && !listener) missing += "notification access"
        if (notificationBlock != null) missing += when (notificationBlock) {
            PairingNotificationBlock.CODE_CHANNEL -> "code entry notification"
            PairingNotificationBlock.PROGRESS_CHANNEL -> "activation notifications"
            PairingNotificationBlock.APP -> "NewEra notifications"
        }
        settingsNavigator.summary("permissions", when {
            missing.isNotEmpty() -> "Needs setup: ${missing.joinToString(", ")}"
            !battery -> "Permissions granted · you can remove the battery restriction"
            else -> "All set"
        })
        val access = DesktopAccess.isReady(this)
        if (::activationAccessRow.isInitialized)
            activationAccessRow.update(access, if (access) "Permissions granted" else "App activation required")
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
        android.app.AlertDialog.Builder(this).setTitle("Notification settings").setMessage(instructions)
            .setPositiveButton("Close", null).show()
    }

    private fun openSettings(open: Boolean) {
        if (open && !settingsShown) settingsNavigator.open(null)
        homePage.visibility = if (open) View.GONE else View.VISIBLE
        settingsSurface.visibility = if (open) View.VISIBLE else View.GONE
        setTitle(if (open) "Settings" else "NewEra")
        // Settings widgets are skipped while hidden; bring them up to date before they are seen.
        if (open && ::connectButton.isInitialized) renderAccessControls()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (settingsShown) settingsNavigator.back() else super.onBackPressed()
    }

    private fun showConnectionOptions() {
        connectionOptionsRow.setExpanded(connectionOptionsExpanded)
        connectionOptionsBody.visibility = if (connectionOptionsExpanded) View.VISIBLE else View.GONE
    }

    private fun field(parent: LinearLayout, label: String, initial: String, id: Int, secret: Boolean = false,
        address: Boolean = false, legacyBusyControl: Boolean = true) = EditText(this).apply {
        this.id = id
        hint = label
        contentDescription = label
        setTextColor(NewEraPalette.textPrimary); setHintTextColor(NewEraPalette.textSecondary); setSingleLine(true)
        minHeight = dp(48)
        inputType = when {
            address -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            secret -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> InputType.TYPE_CLASS_NUMBER
        }
        filters = arrayOf(InputFilter.LengthFilter(if (address) 80 else if (secret) 6 else 5))
        setText(initial)
        isSaveEnabled = !secret
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        parent.addView(this, LinearLayout.LayoutParams(-1, dp(52)))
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
        AlertDialog.Builder(this).setTitle("Activation method")
            .setSingleChoiceItems(methods.map { it.label }.toTypedArray(), methods.indexOf(prefs.activationMethod)) { dialog, index ->
                dialog.dismiss()
                val method = methods[index]
                if (accessChoiceLocked() || method == prefs.activationMethod) return@setSingleChoiceItems
                val backend = method.backend(prefs.desktopMode)
                if (backend == null) {
                    AlertDialog.Builder(this).setTitle("Samsung DeX")
                        .setMessage("For this profile, use Shizuku or Wi-Fi pairing. Activation from a computer is available for Android Desktop and components.")
                        .setPositiveButton("Got it", null).show()
                    return@setSingleChoiceItems
                }
                if (requireBackendHandoff(backend)) return@setSingleChoiceItems
                cancelContinuation()
                prefs.activationMethod = method
                manualAdbOpen = false
                renderAccessControls()
                showAccessSetup()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun selectDesktopProfile(mode: Int, entry: DesktopComponentEntry?, mediaAllowed: Boolean) {
        if (accessChoiceLocked()) return
        if (requireBackendHandoff(prefs.accessModeFor(mode))) return
        if (entry == null) DesktopComponents.clear(this)
        else if (!DesktopComponents.select(this, entry, mediaAllowed)) {
            AlertDialog.Builder(this).setTitle("Component changed")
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
        AlertDialog.Builder(this).setTitle("Switching to ${accessLabel(next)}")
            .setMessage("First end the current activation. NewEra will close and release the desktop service. Then open the app and choose again.")
            .setPositiveButton("End access and close") { _, _ -> finishActivationForBackendChange() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun finishActivationForBackendChange() {
        if (accessChoiceLocked() || !DelegatedDesktopAccess.ownsActivation) return
        if (DelegatedDesktopAccess.requestStop()) {
            endingComputerAccess = true
            cancelContinuation()
            val recovery = if (IndependentRecoveryAccess.hasManagedState(this))
                " NewEra's own additional debugging will be closed if its owner is verified. If the restore isn't confirmed, a message about unfinished setup will remain on the next launch." else ""
            showState("Ending NewEra access…", "The app will close after the desktop is released.$recovery", busy = true)
            renderAccessControls()
        }
    }

    private fun numberField(label: String, value: Int, maxDigits: Int) = EditText(this).apply {
        hint = label
        inputType = InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(InputFilter.LengthFilter(maxDigits))
        setSingleLine(true)
        setText(value.toString())
        selectAll()
    }

    private fun showCustomResolution() {
        val width = numberField("Width, pixels", prefs.customDesktopWidth, 5)
        val height = numberField("Height, pixels", prefs.customDesktopHeight, 5)
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(TextView(this@DexSetupActivity).apply {
                text = "Width 640–1920, height 480–1080. Landscape, even values. The size must be supported by the phone and the head unit."
            })
            addView(width)
            addView(height)
        }
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Custom resolution")
            .setView(fields).setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (accessChoiceLocked()) { dialog.dismiss(); renderAccessControls(); return@setOnClickListener }
                val w = width.text.toString().toIntOrNull()
                val h = height.text.toString().toIntOrNull()
                if (w == null || w !in 640..1920 || w % 2 != 0) {
                    width.error = "Enter an even width from 640 to 1920"; return@setOnClickListener
                }
                if (h == null || h !in 480..1080 || h % 2 != 0 || h > w) {
                    height.error = "Even height 480–1080, not greater than the width"; return@setOnClickListener
                }
                runCatching { prefs.setCustomDesktopSize(w, h) }
                    .onSuccess { dialog.dismiss(); renderAccessControls() }
                    .onFailure { height.error = it.message ?: "Size not supported" }
            }
        }
        dialog.show()
    }

    private fun showCustomBitrate() {
        val value = numberField("Mbps", prefs.desktopBitrateMbps, 2)
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(TextView(this@DexSetupActivity).apply {
                text = "A whole number from 1 to 20 Mbps. The frame rate adjusts automatically. The actual bitrate may be lower depending on the head unit and connection."
            })
            addView(value)
        }
        val dialog = AlertDialog.Builder(this).setTitle("Custom video bitrate")
            .setView(fields).setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (accessChoiceLocked()) { dialog.dismiss(); renderAccessControls(); return@setOnClickListener }
                val mbps = value.text.toString().trim().toIntOrNull()
                if (mbps == null || mbps !in 1..20) {
                    value.error = "Enter a whole number from 1 to 20"; return@setOnClickListener
                }
                prefs.desktopBitrateMbps = mbps
                dialog.dismiss()
                renderAccessControls()
            }
        }
        dialog.show()
    }

    private fun showCustomDensity() {
        val value = numberField("DPI", prefs.desktopDensity.takeIf { it > 0 } ?: 160, 4)
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(TextView(this@DexSetupActivity).apply {
                text = "From 96 to 640 DPI. A higher number means a larger interface. This setting only affects the head unit desktop."
            })
            addView(value)
        }
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Custom interface size")
            .setView(fields).setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (accessChoiceLocked()) { dialog.dismiss(); renderAccessControls(); return@setOnClickListener }
                val dpi = value.text.toString().toIntOrNull()
                if (dpi == null || dpi !in 96..640) {
                    value.error = "Enter a number from 96 to 640"; return@setOnClickListener
                }
                prefs.desktopDensity = dpi
                dialog.dismiss()
                renderAccessControls()
            }
        }
        dialog.show()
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
                showState("Grant Shizuku access", "Confirm the request for NewEra. The connection will then continue automatically.", busy = true)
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
            showState("Access active", "Tap “Finish setup”, then connect the head unit.")
            return
        }
        if (!Actions.mayStart(this)) { showState(getString(R.string.ux_ready), "Tap Connect for Maps and Phone."); return }
        com.headswap.desk.reserve.ReserveTierAccess.profileBlock(this)?.let { showState("Choose Android Desktop", it); return }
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
                showState("Connecting over Wi-Fi…", "Open CarLife on the head unit.", busy = true)
            } else {
                armed = false
                showState("Set up Wi-Fi CarLife", WirelessCarLife.unavailableReason(this) ?: CarLifeState.status)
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
        if (DelegatedDesktopAccess.isReady(this)) {
            showState(getString(R.string.ux_ready), "Tap Connect to start.")
        } else {
            showState("Activation needed", "Activate NewEra once to connect.")
        }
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

    private fun returnToWizardPermissions() {
        prefs.initialSetupStep = 1
        startActivity(Intent(this, DesktopOnboardingActivity::class.java))
        finish()
    }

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

    private fun beginPhoneActivation() {
        if (canRetryFailedProjection()) {
            stopProjectionForActivation()
            return
        }
        if (!canStartPhoneActivation()) return
        if (DesktopUsbDebugging.confirmedMissing(this)) {
            AlertDialog.Builder(this).setTitle("Turn on USB debugging")
                .setMessage(DesktopUsbDebugging.MISSING)
                .setNegativeButton("Later", null)
                .setPositiveButton("Open settings") { _, _ -> openDebugSettings() }.show()
            return
        }
        if (DesktopActivationCoordinator.currentStep(this) == DesktopReadinessPolicy.Step.RECONFIGURATION_REQUIRED) {
            showState("Access needs updating", "New features need extra permissions. End the current access below, then activate again.")
            return
        }
        if (independentRecoveryApplicable() && !prefs.independentRecoveryWithoutWifi) {
            AlertDialog.Builder(this).setTitle("Automatic restoration")
                .setMessage("To restore after USB disconnects, NewEra will enable network ADB debugging for previously authorized keys. It is reachable over network interfaces, without TLS. This mode stays on until normal ADB mode is restored or the phone reboots.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Allow and activate") { _, _ ->
                    if (canStartPhoneActivation()) {
                        prefs.independentRecoveryWithoutWifi = true
                        startNotificationActivation(openSettings = activationNeedsDebugSettings())
                    }
                }.show()
        } else startNotificationActivation(openSettings = activationNeedsDebugSettings())
    }

    /** Activation opens Wireless debugging when a code is needed or the switch is off; otherwise it runs silently. */
    private fun activationNeedsDebugSettings(): Boolean =
        !DesktopActivationCoordinator.isReady(this) && (!prefs.hasPaired || !PhonePairingService.wirelessDebuggingOn(this))

    private fun startNotificationActivation(openSettings: Boolean, allowWithoutNotification: Boolean = false,
        requestNotificationPermission: Boolean = true) {
        if (!canStartPhoneActivation()) return
        if (DesktopActivationCoordinator.isReady(this)) {
            prepareAttempt(explicit = true)
            PhonePairingService.start(this, allowWithoutNotification = allowWithoutNotification)
            observePhoneActivation(force = true)
            return
        }
        if (!allowWithoutNotification && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            requestNotificationPermission) {
            pairingPermissionAction = { startNotificationActivation(openSettings, requestNotificationPermission = false) }
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_PAIRING_NOTIFICATIONS)
            return
        }
        val block = PhonePairingService.notificationBlock(this, !prefs.hasPaired)
        if (!allowWithoutNotification && block != null) {
            showPairingNotificationBlocked(block, openSettings)
            return
        }
        withNetworkPermission {
            if (!visible || !canStartPhoneActivation()) return@withNetworkPermission
            prepareAttempt(explicit = true)
            if (PhonePairingService.start(this, allowWithoutNotification = allowWithoutNotification) == null) {
                PhonePairingService.notificationBlock(this, !prefs.hasPaired)?.let { showPairingNotificationBlocked(it, openSettings) }
                return@withNetworkPermission
            }
            showState("Activation on the phone", if (openSettings)
                "Turn on Wireless debugging, tap “Pair device with pairing code”, then enter the 6 digits in the NewEra notification."
            else "Checking saved access…", busy = true)
            if (openSettings) openDebugSettings()
        }
    }

    private fun showPairingNotificationBlocked(block: PairingNotificationBlock, openSettings: Boolean = !prefs.hasPaired) {
        val reason = when (block) {
            PairingNotificationBlock.APP -> "NewEra notifications are turned off."
            PairingNotificationBlock.CODE_CHANNEL -> "The “Pairing code entry” channel is turned off."
            PairingNotificationBlock.PROGRESS_CHANNEL -> "The “NewEra activation” channel is turned off."
        }
        AlertDialog.Builder(this).setTitle("Pairing code entry")
            .setMessage("$reason Turn on notifications or continue by entering the code in the app. It's the same activation.")
            .setPositiveButton("Notification settings") { _, _ ->
                runCatching { startActivity(PhonePairingService.notificationSettings(this, block)) }
                    .onFailure { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
            }
            .setNegativeButton("Enter in app") { _, _ ->
                startNotificationActivation(openSettings, allowWithoutNotification = true)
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
                    showState("The connection is still ending", "Wait for it to stop and tap “Reactivate”.")
                } else main.postDelayed(this, 100)
            }
        })
    }

    private fun confirmRestoreDebugMode() {
        if (accessChoiceLocked() || !DesktopActivationUiPolicy.showRepair(IndependentRecoveryAccess.snapshot(this).kind)) return
        AlertDialog.Builder(this).setTitle("Restore normal ADB mode?")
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
                    onSuccess = { showState("Normal ADB mode restored", "The additional port is closed and restoration without Wi-Fi is off. Android's “Wireless debugging” setting is kept. If needed, activate the desktop over Wi-Fi again.") },
                    onFailure = { showState("Mode restore not confirmed", it.message ?: "Couldn't confirm that normal mode was restored. Try again or restart the phone.") }
                )
                renderAccessControls()
            }
        }
    }

    private fun observePhoneActivation(force: Boolean = false): Boolean {
        if (!prefs.useDelegated) return false
        if (!PhonePairingService.active && PhonePairingService.resumeCommittedActivation(this)) {
            phoneLaunchCommitted = false
            showState("Checking desktop…", "Permissions granted. Checking the independent display and automatic restoration.", busy = true)
            return true
        }
        val attempt = PhonePairingService.snapshot
        if (PhonePairingService.active) {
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
            if (!setupResumeScheduled && prefs.initialSetupInProgress && prefs.initialSetupStep == 2 &&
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
                showState("NewEra access active", "Connect CarLife using the selected method. Reactivation will check access without unnecessary pairing.")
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
                showState("Desktop preparation not finished", "App permissions are kept. Tap “Reactivate” to check the connection and prepare the independent display.")
                return true
            }
            return false
        }
        val key = "${status.phase}:${status.startedElapsedMs}:${status.message}"
        when (status.phase) {
            PhoneActivationStatus.Phase.PENDING -> {
                phoneLaunchCommitted = true
                showState("Enabling NewEra access…", "Wait for the restart and the activation result.", busy = true)
                return true
            }
            PhoneActivationStatus.Phase.FAILED -> if (force || phoneStatusSeen != key || phoneLaunchCommitted) {
                phoneStatusSeen = key
                phoneLaunchCommitted = false
                cancelContinuation()
                showState("Activation not completed", status.message)
                return true
            }
            PhoneActivationStatus.Phase.READY, PhoneActivationStatus.Phase.IDLE -> {
                phoneLaunchCommitted = false
            }
        }
        return false
    }

    private fun showShizukuSetup(status: DexPrivilegeAccess.Status, denied: Boolean = false) {
        setup.visibility = View.GONE
        shizukuSetup.visibility = if (status == DexPrivilegeAccess.Status.READY) View.GONE else View.VISIBLE
        shizukuManagerButton.updateText(if (status == DexPrivilegeAccess.Status.NOT_INSTALLED) "Install Shizuku" else "Open Shizuku")
        val instruction = when (status) {
            DexPrivilegeAccess.Status.NOT_INSTALLED -> "Install Shizuku from its official page, start it and return here."
            DexPrivilegeAccess.Status.NOT_RUNNING -> "The Shizuku service isn't running. Open it and start it; when you return, NewEra will continue connecting automatically."
            DexPrivilegeAccess.Status.PERMISSION_REQUIRED -> if (denied) "Access not granted. Tap “Connect” to request it again." else "Tap “Connect” and grant NewEra access in the Shizuku prompt."
            DexPrivilegeAccess.Status.DENIED_PERMANENTLY -> "Open Shizuku → “Authorized apps” and allow NewEra. Then return here."
            DexPrivilegeAccess.Status.READY -> "Connect CarLife using the selected method; the desktop will start automatically. With a USB connection and the Shizuku service running, Wi-Fi isn't needed."
        }
        shizukuHelp.updateText(if (status == DexPrivilegeAccess.Status.NOT_INSTALLED)
            "Setup is done in the official Shizuku app."
        else "After the phone reboots, Shizuku must be started again.")
        val heading = when (status) {
            DexPrivilegeAccess.Status.NOT_INSTALLED -> "Shizuku required"
            DexPrivilegeAccess.Status.NOT_RUNNING -> "Start Shizuku"
            DexPrivilegeAccess.Status.PERMISSION_REQUIRED, DexPrivilegeAccess.Status.DENIED_PERMANENTLY -> "Grant Shizuku access"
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

    private fun accessChoiceLocked(): Boolean = endingComputerAccess || activationStopPending || PhonePairingService.active || phoneLaunchCommitted || screenBusy || armed || monitorBridge || workerBusy.get() ||
        BridgeService.alive || DexState.running || restartAt != 0L || permissionAction != null || shizukuPermissionToken != null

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
            hostMissing = facts != null && facts.hostRequired && !facts.host,
            projectionReady = desktopConnectionReady(), setupReady = setupReady,
            attemptFailed = !setupReady && PhonePairingService.snapshot.phase == PhonePairingService.Phase.FAILED,
            recoveryRequested = IndependentRecoveryAccess.requested(this),
            recoveryNeedsApply = facts?.modePending == true,
            recoveryNeedsVerification = facts?.recoveryNeedsVerification == true,
            usbDebuggingMissing = facts?.usbDebuggingMissing == true)
    }

    private fun activationSummary(status: DesktopActivationUiPolicy.Status): String = when (status.state) {
        DesktopActivationUiPolicy.State.ACTIVATING -> "In progress…"
        DesktopActivationUiPolicy.State.INCOMPLETE -> "Preparation not finished"
        DesktopActivationUiPolicy.State.NEEDS_ACCESS -> "Activation required"
        DesktopActivationUiPolicy.State.NEEDS_UPDATED_ACCESS -> "Access needs updating"
        DesktopActivationUiPolicy.State.DESKTOP_UNAVAILABLE -> "Desktop unavailable"
        DesktopActivationUiPolicy.State.CONNECTED -> "Desktop connected"
        DesktopActivationUiPolicy.State.READY, DesktopActivationUiPolicy.State.ACCESS_ACTIVE -> "Access active"
        DesktopActivationUiPolicy.State.FAILED -> "Activation not completed"
        DesktopActivationUiPolicy.State.USB_DEBUGGING_REQUIRED -> "Turn on USB debugging"
    }

    private fun recoveryExplanation(status: DesktopActivationUiPolicy.Status): String = when (status.recovery) {
        DesktopActivationUiPolicy.Recovery.NEEDS_SETUP -> "Restoration after disconnect needs setup. Reactivation will check the selected restoration method."
        DesktopActivationUiPolicy.Recovery.UNVERIFIED -> "Readiness for the next reconnection isn't confirmed yet."
        DesktopActivationUiPolicy.Recovery.NOT_REQUIRED, DesktopActivationUiPolicy.Recovery.READY -> ""
    }

    private fun activationExplanation(status: DesktopActivationUiPolicy.Status): String = when (status.state) {
        DesktopActivationUiPolicy.State.ACTIVATING -> reportedHint
        DesktopActivationUiPolicy.State.INCOMPLETE -> "Permissions are kept, but the last check didn't finish. Tap “Reactivate”."
        DesktopActivationUiPolicy.State.NEEDS_ACCESS -> "Activate NewEra using the selected method, then connect CarLife."
        DesktopActivationUiPolicy.State.NEEDS_UPDATED_ACCESS -> "New features need extra permissions. End the current access below, then activate again."
        DesktopActivationUiPolicy.State.DESKTOP_UNAVAILABLE -> "Permissions are kept, but the head unit display isn't available. Reconnect; if that doesn't help, reactivate."
        DesktopActivationUiPolicy.State.CONNECTED -> listOf("Video is being sent to CarLife. ${DesktopAudioState.status}", recoveryExplanation(status)).filter(String::isNotBlank).joinToString("\n")
        DesktopActivationUiPolicy.State.ACCESS_ACTIVE -> listOf("App permissions and the desktop are available.", recoveryExplanation(status)).filter(String::isNotBlank).joinToString("\n")
        DesktopActivationUiPolicy.State.READY -> "Ready. Tap “Connect” on the home screen. Reactivate after a phone restart or an app update."
        DesktopActivationUiPolicy.State.FAILED -> PhonePairingService.snapshot.message
        DesktopActivationUiPolicy.State.USB_DEBUGGING_REQUIRED -> DesktopUsbDebugging.MISSING
    }

    private fun renderAccessControls() {
        val desktop = prefs.useDesktopService
        val enabled = !accessChoiceLocked()
        val computerReady = prefs.useDelegated && DelegatedDesktopAccess.isReady(this)
        val accessReady = DesktopAccess.isReady(this)
        renderSetupStatus()
        renderUpdateBanner()
        setupDoneButton.visibility = if (wizardStep || !PhonePairingService.active && !phoneLaunchCommitted) View.VISIBLE else View.GONE
        setupDoneButton.isEnabled = !wizardStep || (!PhonePairingService.active && !phoneLaunchCommitted && wizardCanFinish())
        setupDoneButton.updateText(if (wizardStep) "Finish setup" else if (intent.getBooleanExtra(EXTRA_RETURN_TO_SETUP, false)) "Back to setup" else "To home screen")
        val activationReady = DesktopAccess.activationSetupComplete(this)
        val activationUi = activationUiStatus(activationReady)
        val activationInProgress = restoringDebugMode || activationStopPending || PhonePairingService.active || phoneLaunchCommitted
        if (settingsShown) renderActivationPage(activationUi, activationInProgress)
        val wirelessPrefs = WirelessPrefs(this)
        val wirelessSelected = wirelessPrefs.enabled
        val transportLabel = when (wirelessPrefs.mode) {
            CarLifeConnectionMode.USB -> "USB"
            CarLifeConnectionMode.WIFI -> "Wi-Fi"
            CarLifeConnectionMode.AUTO -> getString(R.string.ux_automatic)
        }
        connectionModeChoice.updateText(getString(R.string.ux_connection_choice, transportLabel))
        connectionModeChoice.isEnabled = enabled
        wirelessSetupButton.visibility = if (wirelessSelected) View.VISIBLE else View.GONE
        wirelessSetupButton.isEnabled = enabled
        connectionOptionsRow.updateSummary("$desktopProfileName · $transportLabel")
        desktopChoice.updateText(getString(R.string.ux_profile_choice, desktopProfileName))
        desktopChoice.isEnabled = enabled
        connectionOptionsLock.updateText(if (enabled) "" else if (BridgeService.alive || CarLifeState.running || DexState.running)
            "Disconnect to change the connection options."
        else "Wait for the current operation to finish before changing these options.")
        connectionOptionsLock.visibility = if (enabled) View.GONE else View.VISIBLE
        if (settingsShown) renderSettingsControls(desktop, enabled, activationInProgress)
        renderAutoConnectHint()
        renderConnectionControl(activationReady)
        val accessNote = when {
            computerReady && !DelegatedDesktopInstrumentation.keyboardRoutingReady -> "NewEra is waiting for a keyboard for the head unit screen."
            connectionButtonState == DesktopConnectionButtonPolicy.State.CONNECTED -> {
                val connectedVia = if (CarLifeState.wirelessSession) "Wi-Fi" else "USB"
                val resolution = if (desktop) prefs.desktopResolutionLabel else "1280 × 720"
                "$connectedVia CarLife · $resolution"
            }
            else -> ""
        }
        accessHint.updateText(accessNote)
        accessHint.visibility = if (accessNote.isEmpty()) View.GONE else View.VISIBLE
        if (settingsShown) renderPhoneActivationControls()
        renderPhoneScreenControl()
        renderSettingsOverview()
    }

    private fun openRequiredSetup() {
        val missing = setupMissing()
        if (missing == listOf(InitialSetupStatusPolicy.Item.ACTIVATION) || missing.isEmpty()) openActivationSetup()
        else startActivity(Intent(this, DesktopOnboardingActivity::class.java))
    }

    private fun setupMissing(): List<InitialSetupStatusPolicy.Item> = InitialSetupStatusPolicy.missing(
        desktopAvailable = DesktopOnboardingActivity.profileAvailable(this, prefs),
        notificationsAllowed = PhonePairingService.notificationBlock(this, needsCode = true) == null,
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

    /** The setup card lists exactly what is still missing and disappears when nothing is. */
    private fun renderSetupStatus() {
        if (wizardStep || completeInitialSetupIfReady()) {
            if (initialSetupSection.visibility != View.GONE) initialSetupSection.visibility = View.GONE
            return
        }
        initialSetupSection.visibility = View.VISIBLE
        val missing = setupMissing()
        if (missing == setupMissingShown) return
        setupMissingShown = missing
        setupMissingList.removeAllViews()
        missing.forEach { item ->
            ui.text(setupMissingList, "•  ${item.label}", 15f).setTextColor(NewEraPalette.textPrimary)
        }
    }

    /**
     * After a reboot or an app update Wi-Fi activation is lost. Start the saved-pairing check once,
     * so the persistent notification guides the user to Wireless debugging (and a code only if needed).
     */
    private fun maybeAutoReactivate() {
        if (wizardStep || !visible || !com.headswap.desk.reserve.ReserveTierAccess.automatic(this)) return
        val key = "boot${runCatching { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(0)}-v${BuildConfig.VERSION_CODE}"
        val start = AutoReactivationPolicy.shouldStart(
            useWifiActivation = prefs.useDelegated && prefs.activationMethod == ActivationMethod.WIFI,
            pairedBefore = prefs.hasPaired, setupCompleted = prefs.initialSetupCompleted,
            accessReady = DesktopAccess.isReady(this), activationRunning = PhonePairingService.active || phoneLaunchCommitted,
            notificationsAllowed = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
                PhonePairingService.notificationBlock(this, needsCode = true) == null,
            lastAttemptKey = prefs.autoReactivationKey, currentKey = key)
        if (!start || !canStartPhoneActivation()) return
        prefs.autoReactivationKey = key
        AppLog.i("Auto reactivation after reboot/update ($key)")
        startNotificationActivation(openSettings = false)
    }

    /** The update card is hidden during a car session so it never competes with driving controls. */
    private fun renderUpdateBanner() {
        val release = if (accessChoiceLocked() || wizardStep || com.headswap.desk.reserve.ReserveAdLease.inUse()) null else com.headswap.desk.update.Updater.banner(this)
        val version = release?.version
        if (version != updateShown) {
            updateShown = version
            updateSection.visibility = if (version == null) View.GONE else View.VISIBLE
            if (version != null) updateTitle.updateText("Update $version available")
        }
        if (settingsShown && ::updateStatus.isInitialized) {
            val available = com.headswap.desk.update.Updater.available(this)
            updateStatus.updateText(when {
                com.headswap.desk.update.Updater.step == com.headswap.desk.update.Updater.Step.CHECKING -> "Checking…"
                available != null -> "Version ${available.version} is available"
                else -> "Installed: ${BuildConfig.VERSION_NAME}"
            })
        }
    }

    private fun renderActivationPage(activationUi: DesktopActivationUiPolicy.Status, activationInProgress: Boolean) {
        settingsNavigator.summary("activation", activationSummary(activationUi))
        activationProgress.visibility = if (activationInProgress) View.VISIBLE else View.GONE
        activationStatus.updateText(if (activationInProgress) reportedTitle.ifEmpty { getString(R.string.ux_activating) }
            else activationSummary(activationUi))
        activationStatusHint.updateText(activationExplanation(activationUi))
    }

    private fun renderSettingsControls(desktop: Boolean, enabled: Boolean, activationInProgress: Boolean) {
        if (desktop) setup.visibility = View.GONE
        adbOptions.visibility = if (desktop) View.GONE else View.VISIBLE
        adbAdvanced.visibility = if (!desktop && manualAdbOpen) View.VISIBLE else View.GONE
        adbOptions.updateText(if (manualAdbOpen) "Hide manual entry" else "Enter address and ports manually")
        accessChoice.updateText("Method: ${prefs.activationMethod.label} ▾")
        accessChoice.isEnabled = enabled
        accessChangeHint.visibility = if (enabled) View.GONE else View.VISIBLE
        accessChangeHint.updateText("Stop the connection to change the activation method.")
        activationRepairSection.visibility = if (!activationInProgress &&
            DesktopActivationUiPolicy.showRepair(IndependentRecoveryAccess.snapshot(this).kind)) View.VISIBLE else View.GONE
        activationRepairButton.isEnabled = enabled
        activationRepairHint.updateText("Closure of the additional network debugging isn't confirmed. " +
            if (enabled) "The fix will ask for separate confirmation: it may interrupt debugging connections from a computer and other apps."
            else "Stop the connection first. Then you can fix the setup with separate confirmation.")
        finishComputerAccess.visibility = if (!wizardStep && DelegatedDesktopAccess.ownsActivation) View.VISIBLE else View.GONE
        finishComputerAccess.isEnabled = enabled && DelegatedDesktopAccess.ownsActivation
        densityChoice.isEnabled = enabled
        dpiAppsButton.isEnabled = desktop
        resolutionChoice.isEnabled = enabled && desktop
        fpsChoice.isEnabled = enabled && desktop
        resolutionChoice.updateText("Resolution: ${prefs.desktopResolutionLabel} ▾")
        densityChoice.updateText("Interface size: ${if (prefs.desktopDensity == 0) "auto" else "${prefs.desktopDensity} DPI"} ▾")
        fpsChoice.updateText("Video bitrate: ${prefs.desktopBitrateMbps} Mbps ▾")
        videoTuningHelp = if (desktop)
            "The frame rate adapts to the picture and the capabilities of the phone and head unit. The selected bitrate sets the upper limit of the video stream."
            else "In DeX fallback ADB mode, automatic FPS and the selected bitrate are unavailable. For these settings in DeX, use Shizuku."
        densityHelp = when {
            !enabled -> "Stop the connection to change video settings."
            !desktop -> "DeX over ADB uses 1280 × 720. The selected DPI applies on the next connection."
            else -> "Changes take effect on the next connection. “Auto” picks the DPI based on the resolution."
        }
        applyingAccessChoice = true
        try { usbAudioChoice.control.isChecked = prefs.usbPlaybackAudio } finally { applyingAccessChoice = false }
        usbAudioChoice.setEnabled(enabled && prefs.useDelegated)
        autoMusicChoice.setEnabled(prefs.useDelegated)
        usbAudioHelp = when {
            !prefs.useDelegated -> "Sending audio to CarLife is available in “NewEra access” mode. Here you can keep audio on the car's Bluetooth."
            !enabled -> "Stop the connection to change audio output. ${if (prefs.usbPlaybackAudio) "Music and prompts are sent via CarLife." else "Audio stays on the phone's regular output."}"
            !prefs.usbPlaybackAudio -> "Audio stays on the phone's regular output, such as the car's Bluetooth."
            !DesktopAudioAccess.hasPermission(this) -> "Audio output selected. Activate access to send the phone's music and prompts to CarLife."
            else -> "The phone's music and prompts are sent via CarLife. Changes to this setting apply after reactivation."
        }
        usbAudioStatus.updateText(when {
            !prefs.useDelegated || !prefs.usbPlaybackAudio -> ""
            DesktopAudioState.error != null -> DesktopAudioState.error.orEmpty()
            !DesktopAudioAccess.hasPermission(this) -> "Activation required for audio output"
            else -> DesktopAudioState.status
        })
        usbAudioStatus.visibility = if (usbAudioStatus.text.isEmpty()) View.GONE else View.VISIBLE
        applyingAccessChoice = true
        try { panelControlChoice.control.isChecked = prefs.desktopPanelControl } finally { applyingAccessChoice = false }
        panelControlChoice.setEnabled(enabled && desktop)
        settingsNavigator.summary("phone-display", if (prefs.desktopPanelControl) "Controlled by NewEra" else "Controlled by the phone")
        settingsNavigator.summary("video", "${prefs.desktopResolutionLabel} · ${prefs.desktopBitrateMbps} Mbps")
        settingsNavigator.summary("audio", if (prefs.useDelegated && prefs.usbPlaybackAudio)
            "CarLife audio selected" else "Phone audio output")
        settingsNavigator.summary("cluster", if (clusterPrefs.metaNavi) "Navigation prompts enabled" else "Navigation prompts disabled")
        phoneControlDetails.visibility = View.VISIBLE
        idleModeChoice.isEnabled = desktop && prefs.desktopPanelControl
        idleTimeoutChoice.isEnabled = desktop && prefs.desktopPanelControl
        panelControlHelp = when {
            !desktop -> "Screen control is unavailable in DeX fallback ADB mode. Use Shizuku or the Android Desktop profile."
            !enabled -> "Stop the connection to change screen control access. The method and timer of the already enabled feature can be set below."
            !prefs.desktopPanelControl -> "Turn on screen control to change the screen-off method and timer. Saved values are shown below."
            prefs.phoneScreenMode == PhoneIdleMode.CURTAIN -> "Keep NewEra open on the phone. Double-tap to remove dimming."
            PhonePanelPolicy.prefersCurtain -> "On this model, hardware power-off may blank the picture on the head unit. To keep the picture, choose “Dim screen”."
            DelegatedPanelAccess.unsupportedThisActivation -> PhoneActivationPolicy.PANEL_MESSAGE
            !DelegatedPanelAccess.isAvailable(this) -> "For the timer and double-tap, repeat activation on the phone or with --screen on a computer. NewEra will request panel control and access to read the screen timeout."
            else -> "Before turning off the panel, NewEra opens its own screen for double-tap. The previous phone app may pause until wake."
        }
        panelControlStatus.updateText(when {
            DexState.phoneScreenError != null -> DexState.phoneScreenError.orEmpty()
            !prefs.desktopPanelControl -> ""
            !desktop -> "Unavailable for the selected activation method"
            prefs.phoneScreenMode == PhoneIdleMode.CURTAIN -> ""
            prefs.useDelegated && DelegatedPanelAccess.unsupportedThisActivation -> PhoneActivationPolicy.PANEL_MESSAGE
            prefs.useDelegated && !DelegatedPanelAccess.isAvailable(this) -> "Activation required for panel control"
            else -> ""
        })
        panelControlStatus.visibility = if (panelControlStatus.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun renderPhoneActivationControls() {
        val method = prefs.activationMethod
        val desktopWifi = prefs.useDelegated && method == ActivationMethod.WIFI
        phoneActivationSection.visibility = if (desktopWifi) View.VISIBLE else View.GONE
        phoneActivationSection.keepScreenOn = desktopWifi && (PhonePairingService.active || phoneLaunchCommitted)
        if (wizardStep) {
            wizardComputerAction.updateText(if (DelegatedDesktopAccess.isReady(this)) "Reactivate" else "Activate")
            shizukuGrantButton.updateText(if (method == ActivationMethod.SHIZUKU && DesktopAccess.isReady(this)) "Reactivate" else "Activate")
        }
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
        phoneActivationButton.updateText(when {
            phoneReplyAttempt != null -> "Confirm code"
            activationStopPending || PhonePairingService.active || phoneLaunchCommitted -> "Activating…"
            DesktopUsbDebugging.confirmedMissing(this) -> "Open debugging settings"
            baseReady -> "Reactivate"
            else -> "Activate"
        })
        phoneActivationButton.isEnabled = phoneReplyAttempt != null || canRetryFailedProjection() ||
            (!activationStopPending && !PhonePairingService.active && !phoneLaunchCommitted &&
            !screenBusy && !workerBusy.get() && permissionAction == null && !BridgeService.alive && !DexState.running)
        cancelPhoneActivationButton.visibility = if (PhonePairingService.active && attempt.phase != PhonePairingService.Phase.DISPATCHED) View.VISIBLE else View.GONE
        phoneActivationHint.updateText(when {
            // The page heading already shows the live activation message; never repeat it here.
            PhonePairingService.active -> ""
            DesktopUsbDebugging.required(this) && DesktopUsbDebugging.state(this) != DesktopUsbDebuggingPolicy.State.ENABLED ->
                DesktopUsbDebugging.INSTRUCTION
            canRetryFailedProjection() -> "Reactivation will stop the failed connection and check the desktop again."
            BridgeService.alive || DexState.running -> "To reactivate, first stop the connection on the home screen."
            baseReady -> "Current access is checked first. If it's ready, no new codes or Wi-Fi connection are needed."
            prefs.hasPaired -> "The saved pairing will be checked automatically. A new code is only needed if Android removed the authorization."
            else -> "The code is entered once. On reactivation, NewEra uses the saved pairing."
        })
        val hintVisibility = if (phoneActivationHint.text.isEmpty()) View.GONE else View.VISIBLE
        if (phoneActivationHint.visibility != hintVisibility) phoneActivationHint.visibility = hintVisibility
    }


    private fun renderConnectionControl(activationReady: Boolean) {
        val wireless = !WirelessCarLife.preferUsb(this)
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
        val blockedProfile = com.headswap.desk.reserve.ReserveTierAccess.profileBlock(this)
        val activationBusy = restoringDebugMode || activationStopPending || PhonePairingService.active || phoneLaunchCommitted
        homeAction = PhoneHomeActionPolicy.action(state, activationBusy,
            com.headswap.desk.reserve.ReserveAdLease.inUse(), blockedProfile != null,
            activationReady, initialSetupSection.visibility == View.VISIBLE,
            wirelessNeedsSetup = wireless && WirelessCarLife.missingPermissions(this).isNotEmpty())
        val actionLabel = getString(when (homeAction) {
            PhoneHomeActionPolicy.Action.CONNECT -> R.string.ux_connect
            PhoneHomeActionPolicy.Action.DISCONNECT -> R.string.ux_disconnect
            PhoneHomeActionPolicy.Action.CANCEL -> R.string.ux_cancel_connect
            PhoneHomeActionPolicy.Action.FINISH_SETUP -> R.string.ux_finish_setup
            PhoneHomeActionPolicy.Action.ACTIVATE -> R.string.ux_activate
            PhoneHomeActionPolicy.Action.SET_UP_WIFI -> R.string.ux_wireless_setup
            PhoneHomeActionPolicy.Action.ACTIVATING -> R.string.ux_activating
            PhoneHomeActionPolicy.Action.CHOOSE_PROFILE -> R.string.ux_choose_desktop
            PhoneHomeActionPolicy.Action.RECHARGING -> R.string.ux_recharge_busy
        })
        connectButton.updateText(actionLabel)
        val fill = if (homeAction == PhoneHomeActionPolicy.Action.DISCONNECT) NewEraPalette.dangerFill
            else if (homeAction == PhoneHomeActionPolicy.Action.CANCEL) NewEraPalette.surfaceRaised
            else NewEraPalette.accent
        if (connectFill != fill) {
            connectFill = fill
            with(ui) { connectButton.setEmphasis(DesktopSetupViews.Emphasis.PRIMARY, fill) }
        }
        val failed = DexState.error != null || !wireless && Actions.lastUsbResult.state == Actions.UsbScanState.FAILED
        val badge = DesktopStatusBadgePolicy.badge(state, failed, stopped, DesktopAccess.isReady(this))
        val badgeLabel = getString(when (badge) {
            DesktopStatusBadgePolicy.Badge.CONNECTED -> R.string.ux_connected
            DesktopStatusBadgePolicy.Badge.CONNECTING -> R.string.ux_connecting
            DesktopStatusBadgePolicy.Badge.NEEDS_ATTENTION -> R.string.ux_needs_attention
            DesktopStatusBadgePolicy.Badge.ACTIVATION_NEEDED -> R.string.ux_activation_required
            DesktopStatusBadgePolicy.Badge.NOT_CONNECTED -> R.string.ux_not_connected
        })
        val reported = reportedTitle.ifEmpty { getString(R.string.ux_ready_to_set_up) }
        val routine = reported == getString(R.string.ux_stopped) || reported == getString(R.string.ux_ready) ||
            reported == getString(R.string.ux_ready_to_set_up) || reported == getString(R.string.ux_activation_required)
        val guidance = when (homeAction) {
            PhoneHomeActionPolicy.Action.FINISH_SETUP -> if (routine)
                "Finish initial setup" to "Complete the remaining setup steps to connect the head unit." else null
            PhoneHomeActionPolicy.Action.ACTIVATE -> if (routine)
                getString(R.string.ux_activation_required) to "Activate NewEra on this phone to connect the head unit." else null
            PhoneHomeActionPolicy.Action.CHOOSE_PROFILE -> getString(R.string.ux_choose_desktop) to blockedProfile.orEmpty()
            PhoneHomeActionPolicy.Action.SET_UP_WIFI -> "Wi-Fi setup required" to
                "Allow the required permissions before connecting over Wi-Fi."
            PhoneHomeActionPolicy.Action.RECHARGING -> getString(R.string.ux_recharge_busy) to
                "Finish or cancel the reward video before connecting."
            else -> null
        }
        val headline = guidance?.first ?: reported
        val explanation = guidance?.second ?: reportedHint
        val badgeVisible = headline != badgeLabel && (guidance == null || badge == DesktopStatusBadgePolicy.Badge.NEEDS_ATTENTION)
        connectionBadge.show(badgeLabel, badge.tone, badgeVisible)
        title.updateText(headline)
        val titleColor = if (!badgeVisible && headline == badgeLabel) ui.toneColor(badge.tone) else NewEraPalette.textPrimary
        if (title.currentTextColor != titleColor) title.setTextColor(titleColor)
        hint.updateText(explanation)
        hint.visibility = if (explanation.isEmpty()) View.GONE else View.VISIBLE
        val logVisibility = if (DesktopStatusBadgePolicy.offersLog(badge)) View.VISIBLE else View.GONE
        if (statusLogButton.visibility != logVisibility) statusLogButton.visibility = logVisibility
        connectButton.isEnabled = homeAction.enabled && !phoneLaunchCommitted && !PhonePairingService.active &&
            (homeAction.stopsSession || !accessChoiceLocked())
        connectButton.contentDescription = actionLabel
        connectButton.tooltipText = null
        setupReviewButton.visibility = if (homeAction == PhoneHomeActionPolicy.Action.FINISH_SETUP) View.GONE else View.VISIBLE
        setupReviewButton.isEnabled = !accessChoiceLocked()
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
        idleModeChoice.updateText("Screen-off method: ${mode.label} ▾")
        idleTimeoutChoice.updateText("Turn off after: ${if (prefs.phoneTimerEnabled) prefs.phoneIdleTimeout.label else "No timer"} ▾")
        idleModeHelp = when {
            mode == PhoneIdleMode.CURTAIN -> "The NewEra window on the phone is dimmed. Keep it open. Double-tap the screen to restore the picture."
            prefs.useDelegated && DelegatedPanelAccess.unsupportedThisActivation -> PhoneActivationPolicy.PANEL_MESSAGE
            prefs.useDelegated && !DelegatedPanelAccess.hasPermission(this) -> "For hardware panel power-off, repeat activation with screen control."
            else -> "The phone panel is powered off during projection. Double-tap to restore the picture."
        }
        phoneCurtainButton.visibility = if (available && prefs.desktopPanelControl && mode == PhoneIdleMode.CURTAIN && !DexState.phoneScreenOff) View.VISIBLE else View.GONE
        phoneCurtainButton.updateText("Dim phone screen")
        phoneCurtainButton.isEnabled = desktopConnectionReady() && !DexState.phoneScreenBusy
        phoneScreenButton.visibility = if (DexState.phoneScreenOff || canBlankPanel && mode == PhoneIdleMode.PANEL) View.VISIBLE else View.GONE
        phoneScreenHint.visibility = visibility
        phoneScreenButton.updateText(when {
            DexState.phoneScreenBusy -> "Changing screen state…"
            DexState.phoneScreenOff -> "Turn on phone screen"
            else -> "Turn off phone panel"
        })
        val enabled = (canBlankPanel || DexState.phoneScreenOff) && !DexState.phoneScreenBusy
        if (phoneScreenButton.isEnabled != enabled) phoneScreenButton.isEnabled = enabled
        // The method explanation lives behind ⓘ in Settings; home shows only errors.
        phoneScreenHint.updateText(DexState.phoneScreenError.orEmpty())
        if (phoneScreenHint.text.isEmpty()) phoneScreenHint.visibility = View.GONE
    }

    private fun togglePhoneScreen() {
        if (!(prefs.useShizuku || prefs.useDelegated && DelegatedPanelAccess.isAvailable(this)) || !BridgeService.alive || !DexState.running || stopped || DexState.phoneScreenBusy) return
        val action = if (DexState.phoneScreenOff) BridgeService.ACTION_PHONE_SCREEN_ON else BridgeService.ACTION_PHONE_SCREEN_OFF
        try { startService(Intent(this, BridgeService::class.java).setAction(action)) }
        catch (_: Exception) {
            android.app.AlertDialog.Builder(this)
                .setMessage("Couldn't change the phone screen state. Try again after the desktop connects.")
                .setPositiveButton("Got it", null).show()
        }
    }

    private fun beginConnect(explicit: Boolean) {
        if (!visible || endingComputerAccess || phoneLaunchCommitted || PhonePairingService.active) return
        if (DesktopBackendTransitionPolicy.blocksProjection(DelegatedDesktopAccess.ownsActivation, prefs.accessMode)) {
            if (explicit) showBackendHandoff(prefs.accessMode)
            else showState("End the previous activation", "Tap “End access and close NewEra”, then open the app to connect via ${accessLabel(prefs.accessMode)}.")
            return
        }
        Actions.observeUsbConnection(this)
        if (!CarLifeState.running && !explicit && !Actions.mayStart(this)) {
            showState(getString(R.string.ux_ready), "Tap Connect for Maps and Phone.")
            return
        }
        if (!CarLifeState.running) com.headswap.desk.reserve.ReserveTierAccess.profileBlock(this)?.let {
            showState("Choose Android Desktop", it); return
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
                    showState(desktopName, "")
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
                showState("Checking the phone…", "After the check, the CarLife connection will continue automatically.", busy = true)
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
        showState(getString(R.string.ux_stopped), if (Actions.isManualConnect()) "Tap Connect to start." else "Plug in USB or tap Connect.")
    }

    private fun usbAttached() {
        if (phoneLaunchCommitted || PhonePairingService.active || WirelessPrefs(this).mode == CarLifeConnectionMode.WIFI) return
        Actions.observeUsbConnection(this)
        if (stopped) return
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
                showState(getString(R.string.ux_ready), "Open CarLife on the head unit and plug in USB.")
            }
            Actions.UsbScanState.PERMISSION_REQUESTED -> showState("Allow USB access", "Confirm the prompt on the phone.")
            Actions.UsbScanState.STARTING, Actions.UsbScanState.ALREADY_RUNNING -> {
                monitorBridge = true
                if (bridgeStartedAt == 0L) bridgeStartedAt = SystemClock.elapsedRealtime()
                showState("Starting $desktopName…", "Waiting for CarLife.", busy = true)
            }
            Actions.UsbScanState.FAILED -> {
                armed = false
                lastError = result.detail.orEmpty()
                showState("USB didn't connect", "Allow USB access or replug, then tap Connect.")
            }
        }
    }

    private fun showUsbDetached() {
        cancelContinuation()
        bridgeStartedAt = 0
        lastError = ""
        if (BridgeService.alive) {
            showState("USB disconnected", "Waiting briefly for the cable.")
        } else {
            showState("Session stopped", "")
        }
    }

    private fun showSetup() {
        if (prefs.useDelegated) { showDelegatedSetup(); return }
        if (prefs.useShizuku) { showShizukuSetup(DexPrivilegeAccess.status(this)); return }
        setup.visibility = View.VISIBLE
        showState("First connection required", "Enter the code from the debugging settings once. After that the app will connect automatically.")
    }

    private fun showState(value: String, explanation: String, busy: Boolean = false) {
        reportedTitle = value
        val panelWarning = prefs.useDelegated && DelegatedPanelAccess.unsupportedThisActivation &&
            !explanation.contains(PhoneActivationPolicy.PANEL_MESSAGE)
        reportedHint = if (panelWarning) explanation + "\n" + PhoneActivationPolicy.PANEL_MESSAGE else explanation
        screenBusy = busy
        val visibility = if (busy) View.VISIBLE else View.GONE
        if (progress.visibility != visibility) progress.visibility = visibility
        inputViews.forEach { if (it.isEnabled == busy) it.isEnabled = !busy }
        requestRender()
    }

    private fun friendlyFailure(error: Throwable, phase: DexSetupFlow.Phase): String {
        val pairing = phase == DexSetupFlow.Phase.PAIRING
        val problem = error as? DexAccessException
        return when (problem?.reason) {
            DexAccessReason.PERMISSION_DENIED -> "Allow the app to access the local network, then reconnect."
            DexAccessReason.INVALID_HOST, DexAccessReason.NETWORK_UNREACHABLE -> "Connect to Wi-Fi and turn on wireless debugging, then try again."
            DexAccessReason.IDENTITY_FAILURE -> "Couldn't open the saved key. Send the log from Settings → Maintenance."
            DexAccessReason.AUTHORIZATION_REJECTED, DexAccessReason.TLS_VERSION_UNSUPPORTED, DexAccessReason.TLS_PROTOCOL,
            DexAccessReason.LOCAL_ADB_CONFIGURATION, DexAccessReason.LOCAL_ADB_RESTORE_REQUIRED,
            DexAccessReason.USB_DEBUGGING_DISABLED -> problem?.message.orEmpty()
            DexAccessReason.PAIR_REJECTED -> "Open a new pairing dialog and enter the new code. Keep that dialog open until finished."
            else -> if (pairing) "Open a new code dialog in split screen and try again. If it keeps failing, send the log from Settings → Maintenance." else "Check that Wireless debugging is on, then tap “Connect”. If the phone forgot the pairing, set it up again under Settings → Activation."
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

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_SETTINGS_NOTIFICATIONS) {
            refreshPermissionList()
            renderSettingsOverview()
            return
        }
        if (requestCode == REQUEST_PAIRING_NOTIFICATIONS) {
            val action = pairingPermissionAction
            pairingPermissionAction = null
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
