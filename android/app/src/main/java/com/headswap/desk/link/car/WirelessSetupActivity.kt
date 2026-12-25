package com.headswap.desk.link.car

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import com.headswap.desk.CarLifeState
import com.headswap.desk.R
import com.headswap.desk.dex.DesktopSetupViews

/** Configuration only. The foreground BridgeService owns all connection resources. */
class WirelessSetupActivity : Activity() {
    private enum class Next(val label: String) { USE_WIFI("Use Wi-Fi"), ALLOW("Allow"), CHOOSE("Choose head unit"), CONNECT("Connect"), DISCONNECT("Disconnect") }

    private lateinit var ui: DesktopSetupViews
    private lateinit var status: DesktopSetupViews.Status
    private lateinit var nextButton: Button
    private lateinit var car: DesktopSetupViews.Row
    private lateinit var forgetCar: DesktopSetupViews.Row
    private lateinit var network: DesktopSetupViews.Row
    private lateinit var removeNetwork: DesktopSetupViews.Row
    private lateinit var wifiState: DesktopSetupViews.Row
    private lateinit var bluetoothState: DesktopSetupViews.Row
    private var next = Next.CONNECT
    private val main = Handler(Looper.getMainLooper())
    private var afterPermission: (() -> Unit)? = null
    private val refresh = object : Runnable {
        override fun run() { updateStatus(); main.postDelayed(this, 1000) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        ui = DesktopSetupViews(this)
        val content = ui.page()
        setContentView(ui.phoneScroll(this, content))
        ui.pageHeader(content, "Wireless head unit") { finish() }
        val connection = ui.section(content)
        status = ui.status(connection)
        nextButton = ui.button(connection, next.label, DesktopSetupViews.Emphasis.PRIMARY) { act() }

        val unit = ui.card(content, "Head unit", "Choose its paired Bluetooth device. NewEra can then connect as soon as the car appears. The head unit itself has to support wireless CarLife.").rows
        car = ui.navigation(unit, "Bluetooth device") { withPermissions { CarPairing.start(this) } }
        forgetCar = ui.action(unit, "Forget this head unit") {
            AlertDialog.Builder(this).setTitle("Forget this head unit?")
                .setMessage("You can choose it again later.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Forget") { _, _ -> CarPairing.forget(this); updateStatus() }.show()
        }

        val wifi = ui.card(content, "Network", "Most head units set up Wi-Fi over Bluetooth by themselves. Enter a network only if yours has its own access point.").rows
        network = ui.navigation(wifi, "Head unit network") { editNetwork() }
        removeNetwork = ui.action(wifi, "Remove this network") {
            AlertDialog.Builder(this).setTitle("Remove this network?")
                .setMessage("NewEra forgets its name and password.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove") { _, _ -> CarWifi(this).clear(); updateStatus() }.show()
        }

        val phone = ui.card(content, "On this phone").rows
        wifiState = ui.navigation(phone, "Wi-Fi", icon = R.drawable.ic_wifi) { openSettings(Settings.Panel.ACTION_WIFI) }
        bluetoothState = ui.navigation(phone, "Bluetooth", icon = R.drawable.ic_bluetooth) { openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }
        updateStatus()
    }

    private fun act() {
        when (next) {
            Next.USE_WIFI -> { WirelessPrefs(this).enabled = true; updateStatus() }
            Next.ALLOW -> withPermissions { updateStatus() }
            Next.CHOOSE -> withPermissions { CarPairing.start(this) }
            Next.CONNECT -> withPermissions { WirelessCarLife.startReady(this); updateStatus() }
            Next.DISCONNECT -> { com.headswap.desk.ui.Actions.stopBridge(this); updateStatus() }
        }
    }

    override fun onResume() { super.onResume(); main.removeCallbacks(refresh); main.post(refresh) }
    override fun onPause() { main.removeCallbacks(refresh); super.onPause() }

    private fun updateStatus() {
        if (!::bluetoothState.isInitialized) return
        val prefs = WirelessPrefs(this)
        val chosen = CarProfile(this).let { it.btName ?: if (it.isSet) "Chosen" else null }
        val connected = CarLifeState.wirelessSession && CarLifeState.running && !CarLifeState.carLink
        val refusal = WirelessCarLife.unavailableReason(this)
        next = when {
            connected -> Next.DISCONNECT
            !prefs.enabled -> Next.USE_WIFI
            WirelessCarLife.missingPermissions(this).isNotEmpty() -> Next.ALLOW
            prefs.mode == CarLifeConnectionMode.AUTO && !WirelessCarLife.hasConfiguredCar(this) -> Next.CHOOSE
            else -> Next.CONNECT
        }
        val progress = CarLifeState.wireless
        when {
            connected -> status.show(R.drawable.ic_check, DesktopSetupViews.Tone.SUCCESS, "Connected", "CarLife runs over Wi-Fi.")
            next == Next.USE_WIFI -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.NEUTRAL, "Wi-Fi is not used", "NewEra connects over USB now.")
            next == Next.ALLOW -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.WARNING, "One permission is needed", "Android has to allow nearby devices and the local network.")
            next == Next.CHOOSE -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.WARNING, "Choose your head unit", "NewEra has to know which car to look for.")
            refusal != null -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.WARNING, "Not ready yet", refusal)
            progress != null -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.PROGRESS, "Wireless CarLife", progress)
            else -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.PROGRESS, "Ready to connect", "Turn on Wi-Fi and Bluetooth, and open wireless CarLife on the head unit.")
        }
        if (nextButton.text.toString() != next.label) nextButton.text = next.label
        nextButton.isEnabled = next != Next.CONNECT || refusal == null
        car.summary(chosen ?: "Not chosen yet")
        forgetCar.visible(chosen != null)
        val saved = CarWifi(this).ssid
        network.summary(saved ?: "Automatic")
        removeNetwork.visible(saved != null)
        wifiState.summary(onOff { getSystemService(android.net.wifi.WifiManager::class.java).isWifiEnabled })
        bluetoothState.summary(onOff { getSystemService(android.bluetooth.BluetoothManager::class.java).adapter?.isEnabled == true })
    }

    private fun onOff(read: () -> Boolean): String = runCatching(read).fold({ if (it) "On" else "Off" }, { "" })

    private fun openSettings(action: String) {
        try { startActivity(Intent(action)) }
        catch (_: android.content.ActivityNotFoundException) {
            AlertDialog.Builder(this).setTitle("Open phone settings")
                .setMessage("Open Wi-Fi or Bluetooth in your phone's Settings.")
                .setPositiveButton("OK", null).show()
        } catch (_: SecurityException) {
            AlertDialog.Builder(this).setMessage("Open this setting manually on the phone.")
                .setPositiveButton("OK", null).show()
        }
    }

    private fun withPermissions(action: () -> Unit) {
        if (!WirelessPrefs(this).enabled) {
            updateStatus()
            return
        }
        val missing = WirelessCarLife.missingPermissions(this)
        if (missing.isEmpty()) { action(); return }
        afterPermission = action
        requestPermissions(missing.toTypedArray(), REQUEST_PERMISSIONS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_PERMISSIONS) return
        val next = afterPermission
        afterPermission = null
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED } &&
            WirelessCarLife.missingPermissions(this).isEmpty()) next?.invoke()
        updateStatus()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CarPairing.REQ_CAR_PAIR) { CarPairing.onResult(this, resultCode, data); updateStatus() }
    }

    private fun editNetwork() {
        val saved = CarWifi(this)
        val box = ui.column().apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        val name = EditText(this).apply {
            hint = "Head unit Wi-Fi network name"
            setSingleLine(true)
            setText(saved.ssid)
        }
        val password = EditText(this).apply {
            hint = "Password (leave empty for an open network)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            isSaveEnabled = false
            setText(saved.pass)
        }
        box.addView(name); box.addView(password)
        val dialog = AlertDialog.Builder(this).setTitle("Head unit network").setView(box)
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val ssid = name.text.toString()
                val pass = password.text.toString()
                if (ssid.isBlank() || ssid.toByteArray(Charsets.UTF_8).size > 32) {
                    name.error = "Enter a network name of up to 32 bytes"
                } else if (pass.isNotEmpty() && pass.length !in 8..63) {
                    password.error = "The password must be 8–63 characters"
                } else {
                    saved.save(ssid, pass)
                    dialog.dismiss()
                    updateStatus()
                }
            }
        }
        dialog.show()
    }

    companion object { private const val REQUEST_PERMISSIONS = 196 }
}
