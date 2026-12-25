package com.headswap.desk.link.carlink

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import carlinkpro.sdk.AutoDiscovery
import carlinkpro.sdk.DiscoveryListener
import carlinkpro.sdk.Mode
import carlinkpro.sdk.WirelessTarget
import com.headswap.desk.AppLocale
import com.headswap.desk.CarLifeState
import com.headswap.desk.dex.DesktopSetupViews
import com.headswap.desk.ui.Actions

/** Finds a CarLink head unit, asks for its PIN and starts it. BridgeService owns the connection itself. */
class CarLinkSetupActivity : Activity() {
    private lateinit var ui: DesktopSetupViews
    private lateinit var status: TextView
    private lateinit var connectUsb: Button
    private lateinit var search: Button
    private lateinit var stop: Button
    private lateinit var forget: Button
    private lateinit var found: LinearLayout
    private val main = Handler(Looper.getMainLooper())
    private var discovery: AutoDiscovery? = null
    /** A local answer (a refusal, a search result) shown until the next connection changes the shared status. */
    private var note: String? = null
    private var dialog: AlertDialog? = null

    private val refresh = object : Runnable {
        override fun run() { render(); main.postDelayed(this, 1000) }
    }

    private val usbPermission = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Trust the system's current answer, not the broadcast's extras.
            val accessory = CarLinkLauncher.accessory(this@CarLinkSetupActivity)
            if (accessory != null && usb().hasPermission(accessory)) openUsb(accessory) else say("USB access was not granted")
        }
    }

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        ui = DesktopSetupViews(this)
        val content = ui.column().apply { setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        setContentView(ui.phoneScroll(this, content))
        ui.pageHeader(content, "CarLink (experimental)") { finish() }
        ui.text(content, "For head units with ICCOA CarLink. This has not been tested in a real car yet. CarLife keeps working as before.")

        val connection = ui.section(content, "Connection")
        status = ui.text(connection, "", 16f, true).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        connectUsb = ui.button(connection, "Connect over USB", DesktopSetupViews.Emphasis.PRIMARY) { connectUsb() }
        search = ui.button(connection, "Search over Wi-Fi") { withRadios(::search) }
        found = ui.column().also { connection.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        stop = ui.button(connection, "Disconnect", DesktopSetupViews.Emphasis.QUIET) { note = null; Actions.stopBridge(this) }
        ui.text(connection, "Open CarLink on the head unit first. It shows a PIN: over USB it is needed once, over Wi-Fi every time.", 13f)

        val pairing = ui.section(content, "Pairing")
        ui.text(pairing, "NewEra remembers one USB head unit. Forget it before pairing with another car.", 13f)
        forget = ui.button(pairing, "Forget USB head unit", DesktopSetupViews.Emphasis.QUIET) { confirmForget("Forget the paired head unit?") }

        registerReceiver(usbPermission, IntentFilter(USB_PERMISSION), Context.RECEIVER_NOT_EXPORTED)
    }

    override fun onResume() { super.onResume(); main.removeCallbacks(refresh); main.post(refresh) }
    override fun onPause() { main.removeCallbacks(refresh); super.onPause() }

    override fun onStop() { stopSearch(); super.onStop() }

    override fun onDestroy() {
        dialog?.dismiss()
        unregisterReceiver(usbPermission)
        super.onDestroy()
    }

    private fun usb() = getSystemService(UsbManager::class.java)

    private fun say(text: String) { note = text; render() }

    private fun render() {
        val connected = CarLifeState.running && CarLifeState.carLink
        val message = when {
            connected -> CarLinkState.status
            note != null -> note.orEmpty()
            CarLifeState.running -> "CarLife is connected"
            else -> CarLinkState.status
        }
        if (status.text.toString() != message) status.text = message
        connectUsb.isEnabled = !CarLifeState.running
        search.isEnabled = !CarLifeState.running
        stop.visibility = if (connected) View.VISIBLE else View.GONE
        forget.isEnabled = !CarLifeState.running
        if (CarLinkState.repairNeeded && !CarLifeState.running) {
            CarLinkState.repairNeeded = false
            confirmForget("This head unit doesn't match the saved pairing. Forget the old pairing and pair again?")
        }
    }

    // ---------------- USB ----------------

    private fun connectUsb() {
        CarLinkLauncher.blocker(this)?.let { say(it); return }
        val accessory = CarLinkLauncher.accessory(this)
        if (accessory == null) {
            say("No CarLink head unit on the cable. Open CarLink on the head unit and reconnect the cable")
            return
        }
        if (usb().hasPermission(accessory)) { openUsb(accessory); return }
        say("Allow USB access in the system dialog")
        usb().requestPermission(accessory, PendingIntent.getBroadcast(this, 0,
            Intent(USB_PERMISSION).setPackage(packageName), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    private fun openUsb(accessory: UsbAccessory) {
        if (CarLinkPairing.usbPaired(this)) launch { CarLinkLauncher.usb(this, accessory, null) }
        else askPin { pin -> launch { CarLinkLauncher.usb(this, accessory, pin) } }
    }

    private fun launch(start: () -> Boolean) {
        stopSearch()
        note = null
        start()
        render()
    }

    // ---------------- Wi-Fi ----------------

    private fun search() {
        CarLinkLauncher.blocker(this)?.let { say(it); return }
        stopSearch()
        found.removeAllViews()
        say("Searching for head units nearby…")
        val next = AutoDiscovery(this, object : DiscoveryListener {
            override fun onWireless(target: WirelessTarget) {
                ui.button(found, target.name.ifBlank { "CarLink head unit" }) {
                    askPin { pin -> launch { CarLinkLauncher.wifi(this@CarLinkSetupActivity, target, pin) } }
                }
                say("Choose your head unit")
            }
            override fun onUnavailable(mode: Mode) {
                if (mode == Mode.WIRELESS) say("Couldn't search. Turn on Bluetooth and Wi-Fi and try again")
            }
        })
        discovery = next
        try { next.start(wireless = true) }
        catch (_: SecurityException) { stopSearch(); say("Allow access to nearby devices") }
    }

    private fun stopSearch() { discovery?.close(); discovery = null }

    private fun withRadios(action: () -> Unit) {
        val missing = CarLinkLauncher.missingPermissions(this)
        if (missing.isEmpty()) action() else requestPermissions(missing.toTypedArray(), REQUEST_RADIOS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_RADIOS) return
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) search()
        else say("Allow access to nearby devices to search over Wi-Fi")
    }

    // ---------------- dialogs ----------------

    private fun askPin(use: (String) -> Unit) {
        val input = EditText(this).apply {
            hint = "PIN"
            setSingleLine(true)
            isSaveEnabled = false
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val box = ui.column().apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0); addView(input) }
        val next = AlertDialog.Builder(this).setTitle("Head unit PIN").setMessage("Enter the PIN shown on the head unit screen.")
            .setView(box).setNegativeButton("Cancel", null).setPositiveButton("Connect", null).create()
        next.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        next.setOnShowListener {
            next.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pin = input.text.toString().trim()
                if (pin.isEmpty()) input.error = "Enter the PIN"
                else { input.text.clear(); next.dismiss(); use(pin) }
            }
        }
        show(next)
    }

    private fun confirmForget(message: String) = show(AlertDialog.Builder(this).setMessage(message)
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Forget") { _, _ ->
            val app = applicationContext
            CarLinkState.status = "Pairing removed. Connect and enter the PIN"
            note = null
            Thread({ CarLinkPairing.forgetUsb(app) }, "carlink-forget").start()
        }.create())

    private fun show(next: AlertDialog) {
        dialog?.dismiss()
        dialog = next
        next.show()
    }

    private companion object {
        const val REQUEST_RADIOS = 197
        const val USB_PERMISSION = "com.headswap.desk.CARLINK_USB_PERMISSION"
    }
}
