package com.headswap.desk

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import com.headswap.desk.aa.AaProbe
import com.headswap.desk.link.car.CarPairing
import com.headswap.desk.link.diag.NetProbe
import com.headswap.desk.ui.Actions
import com.headswap.desk.ui.DevScreen
import com.headswap.desk.ui.DiagScreen
import com.headswap.desk.ui.HomeScreen
import com.headswap.desk.ui.OnboardingScreen
import com.headswap.desk.ui.Screen
import com.headswap.desk.ui.SettingsScreen
import com.headswap.desk.ui.SettingsSection
import com.headswap.desk.ui.SettingsSectionScreen
import com.headswap.desk.ui.StepId
import com.headswap.desk.ui.UiPrefs
import com.headswap.desk.ui.UpgradeNotice
import com.headswap.desk.dex.DexSetupActivity

/**
 * The only activity: keeps the screen stack (home, settings, developer, onboarding) and accepts intent commands
 * (`--es cmd ...`). All work with services and USB is in ui.Actions, the screens are in the ui package.
 */
class MainActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppTheme.wrap(base))
    }

    private lateinit var root: FrameLayout
    private val stack = ArrayList<Screen>()
    private val keys = ArrayList<String>()
    private var resumed = false
    private val handler = Handler(Looper.getMainLooper())

    private val refresh = object : Runnable {
        override fun run() {
            current()?.tick()
            handler.postDelayed(this, 500)
        }
    }

    private val permReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Actions.handleUsbPermissionResult(context, intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep historical explicit intents working, but never expose AA setup or
        // upstream APK updates from this DeX fork.
        forwardToDex(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        forwardToDex(intent)
    }

    private fun forwardToDex(incoming: Intent?) {
        startActivity(Intent(this, DexSetupActivity::class.java).apply {
            if (incoming?.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED) {
                action = incoming.action
                incoming.extras?.let { putExtras(it) }
            }
        })
        finish()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        current()?.onShow()
        handler.post(refresh)
        com.headswap.desk.update.Updater.maybeCheck(this)
    }

    override fun onPause() {
        resumed = false
        handler.removeCallbacks(refresh)
        current()?.onHide()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_SCREENS, keys)
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(permReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (current()?.onBack() == true) return
        if (stack.size > 1) back() else super.onBackPressed()
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        current()?.onPermissionResult()
        if (requestCode == REQ_LOCAL_NETWORK) AppLog.i("ACCESS_LOCAL_NETWORK: ${NetProbe.localNetworkGranted(this)}")
        if (requestCode == REQ_PHONE_STATE) {
            AppLog.i("calls: READ_PHONE_STATE ${if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) "granted" else "denied"}")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CarPairing.REQ_CAR_PAIR) {
            CarPairing.onResult(this, resultCode, data)
            current()?.onActivityResultDone()
        }
    }

    /** Wireless debugging: the system ACCESS_LOCAL_NETWORK request (Android 17+). */
    private fun requestLocalNetwork() {
        if (Build.VERSION.SDK_INT < 37) {
            AppLog.i("ACCESS_LOCAL_NETWORK: API ${Build.VERSION.SDK_INT}, no such permission, the local network is open")
            return
        }
        requestPermissions(arrayOf("android.permission.ACCESS_LOCAL_NETWORK"), REQ_LOCAL_NETWORK)
    }

    // --- navigation ---

    private fun current(): Screen? = stack.lastOrNull()

    private fun push(key: String, s: Screen) {
        if (resumed) current()?.onHide()
        stack.add(s)
        keys.add(key)
        root.removeAllViews()
        root.addView(s.view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        if (resumed) s.onShow()
    }

    fun back() {
        if (stack.size <= 1) return
        if (resumed) current()?.onHide()
        stack.removeAt(stack.size - 1)
        keys.removeAt(keys.size - 1)
        val s = stack.last()
        root.removeAllViews()
        root.addView(s.view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        if (resumed) s.onShow()
    }

    /** Collapse the stack to the home screen. */
    private fun toHome() {
        while (stack.size > 1) back()
        if (stack.isEmpty()) push("home", HomeScreen(this))
    }

    fun showSettings() = push("settings", SettingsScreen(this))

    fun showSettingsSection(s: SettingsSection) = push("settings:${s.key}", SettingsSectionScreen(this, s))

    fun showDev() = push("dev", DevScreen(this))

    fun showDiag() = push("diag", DiagScreen(this))

    /** rerun = show all steps; checklist = straight to the readiness checklist. */
    fun showOnboarding(rerun: Boolean = false, checklist: Boolean = false, startAt: StepId? = null) {
        push(if (checklist) "checklist" else if (rerun) "onboarding_all" else "onboarding", OnboardingScreen(this, rerun, checklist, startAt))
    }

    private fun restoreScreens(saved: Bundle?) {
        push("home", HomeScreen(this))
        val savedKeys = saved?.getStringArrayList(STATE_SCREENS) ?: return
        for (k in savedKeys.drop(1)) {
            when (k) {
                "settings" -> showSettings()
                "dev" -> showDev()
                "diag" -> showDiag()
                "onboarding" -> showOnboarding()
                "onboarding_all" -> showOnboarding(rerun = true)
                "checklist" -> showOnboarding(checklist = true)
                else -> SettingsSection.byKey(k.removePrefix("settings:"))?.let { showSettingsSection(it) }     // the settings section after a theme/language change
            }
        }
    }

    // --- intent commands ---

    private fun handleIntent(intent: Intent?, reason: String) {
        val cmd = intent?.getStringExtra(EXTRA_CMD)
        if (intent != null && cmd != null) {
            intent.removeExtra(EXTRA_CMD)        // do not repeat the command when the activity is recreated
            AppLog.i("command from intent: $cmd")
            when (cmd) {
                "aa_selftest" -> Actions.aaSelftest(this)
                "aa_probe" -> AaProbe.run(this)                // a check of an AA session to 127.0.0.1:5277 without CarLife (targetSdk 37)
                // local-network probe for wireless: UDP 7999 beacon, 8999 responder (--ei seconds N --es to <ip>)
                "net_probe" -> NetProbe.run(this, intent.getIntExtra("seconds", 20), intent.getStringExtra("to"))
                "net_perm" -> requestLocalNetwork()
                "open_aa" -> Actions.openAaSettings(this)
                // wireless auto-start without the car's Bluetooth: the same as ACL_CONNECTED / ACL_DISCONNECTED of the
                // chosen car
                "car_auto" -> startForegroundService(Intent(this, BridgeService::class.java).setAction(BridgeService.ACTION_WIFI_B_AUTO))
                "car_auto_off" -> startForegroundService(Intent(this, BridgeService::class.java).setAction(BridgeService.ACTION_WIFI_B_AUTO_OFF))
                "mic_test" -> Actions.micTest(this)
                "transcode_test" -> Actions.transcodeTest(this, intent.getStringExtra("opts") ?: "")
                "screen_main" -> toHome()
                "screen_settings" -> {                         // --es section appearance|video|sound|headunit|apps|updates
                    toHome()
                    showSettings()
                    SettingsSection.byKey(intent.getStringExtra("section"))?.let { showSettingsSection(it) }
                }
                "screen_dev" -> { toHome(); showDev() }
                "onboarding" -> {
                    toHome()
                    // --es step mode|devmode|activate|autostart|notif|... opens onboarding right at the given step
                    val step = StepId.values().firstOrNull { it.key == intent.getStringExtra("step") }
                    showOnboarding(rerun = true, startAt = step)
                }
                "checklist" -> { toHome(); showOnboarding(checklist = true) }
                "update_check" -> AppLog.i("DeX fork: upstream updates are disabled")
                "a11y_notice" -> UpgradeNotice.show(this)      // the "Accessibility opt-out" window forced, the flag is left alone
                "theme" -> {                                   // --es mode system|light|medium|dark
                    AppTheme.set(this, intent.getStringExtra("mode") ?: AppTheme.SYSTEM)
                    recreate()
                }
                else -> AppLog.i("unknown command '$cmd' (available: aa_selftest, aa_probe, net_probe, net_perm, mic_test, transcode_test, open_aa, car_auto, car_auto_off, a11y_notice)")
            }
            if (intent.hasExtra("scroll_y")) current()?.scrollTo(intent.getIntExtra("scroll_y", 0))     // debug: snapshots of the bottom of the screen
            return
        }
        if (intent?.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED) {
            val acc = accessoryFromIntent(intent)
            AppLog.i("== USB_ACCESSORY_ATTACHED, in the intent: ${if (acc != null) describe(acc) else "no accessory"}")
        }
        Actions.scan(this, reason)
    }

    @Suppress("DEPRECATION")
    private fun accessoryFromIntent(intent: Intent): UsbAccessory? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
        else intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY)

    companion object {
        const val ACTION_PERMISSION = "com.headswap.desk.USB_PERMISSION"
        private const val REQ_LOCAL_NETWORK = 37
        private const val REQ_PHONE_STATE = 40      // 38 - the CDM dialog (CarPairing), 39 - BLUETOOTH_CONNECT

        /** adb shell am start -n com.newera.app/com.headswap.desk.MainActivity --es cmd aa_selftest */
        const val EXTRA_CMD = "cmd"
        private const val STATE_SCREENS = "screens"

        /** All accessory fields in one line. The serial without the accessory permission throws SecurityException. */
        fun describe(a: UsbAccessory): String {
            val serial = try { "\"${a.serial}\"" } catch (_: SecurityException) { "(no permission)" }
            return "manufacturer=\"${a.manufacturer}\" model=\"${a.model}\" description=\"${a.description}\" " +
                "version=\"${a.version}\" uri=\"${a.uri}\" serial=$serial"
        }
    }
}
