package com.headswap.desk.link.car

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.headswap.desk.AppLocale
import com.headswap.desk.CarLifeState
import com.headswap.desk.dex.DesktopSetupViews

/** Configuration only. The foreground BridgeService owns all connection resources. */
class WirelessSetupActivity : Activity() {
    private enum class ConnectionAction(val label: String) {
        CONNECT("Connect over Wi-Fi"),
        ALLOW("Allow connection permissions"),
        APP_SETTINGS("Open app permissions"),
    }

    private lateinit var ui: DesktopSetupViews
    private lateinit var status: TextView
    private lateinit var connectionButton: Button
    private var connectionAction = ConnectionAction.CONNECT
    private lateinit var selectedCar: TextView
    private lateinit var network: TextView
    private val main = Handler(Looper.getMainLooper())
    private var afterPermission: (() -> Unit)? = null
    private var permissionSettingsNeeded = false
    private val refresh = object : Runnable {
        override fun run() { updateStatus(); main.postDelayed(this, 1000) }
    }

    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(AppLocale.wrap(base))

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        permissionSettingsNeeded = state?.getBoolean("permission_settings_needed") == true
        ui = DesktopSetupViews(this)
        val content = ui.column().apply { setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(24)) }
        setContentView(ui.phoneScroll(this, content))
        ui.pageHeader(content, "CarLife over Wi-Fi") { finish() }
        ui.text(content, "For head units with wireless CarLife. NewEra activation is a separate step on the home screen.")
        val connection = ui.section(content, "Connection")
        ui.toggle(connection, "Wireless connection", WirelessPrefs(this).enabled) {
            WirelessPrefs(this).enabled = it
            updateStatus()
        }
        status = ui.text(connection, "", 16f, true).apply { accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE }
        connectionButton = ui.button(connection, connectionAction.label, DesktopSetupViews.Emphasis.PRIMARY) {
            when (connectionAction) {
                ConnectionAction.CONNECT -> withPermissions { WirelessCarLife.startReady(this); updateStatus() }
                ConnectionAction.ALLOW -> withPermissions { updateStatus() }
                ConnectionAction.APP_SETTINGS -> openAppPermissions()
            }
        }
        ui.text(connection, "Turn on the phone's Wi-Fi and Bluetooth. Open wireless CarLife on the head unit. The connection, video and audio are carried over Wi-Fi.", 13f)
        val shortcuts = ui.buttonRow(connection)
        ui.inRow(ui.button(shortcuts, "Wi-Fi", DesktopSetupViews.Emphasis.QUIET) { openSettings(Settings.Panel.ACTION_WIFI) }, first = true)
        ui.inRow(ui.button(shortcuts, "Bluetooth", DesktopSetupViews.Emphasis.QUIET) { openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }, first = false)

        val car = ui.section(content, "My head unit")
        selectedCar = ui.text(car, "", 16f, true)
        ui.text(car, "Choose the paired Bluetooth device of your head unit. When it appears, NewEra can start the connection automatically if desktop access is active.", 13f)
        val carActions = ui.buttonRow(car)
        ui.inRow(ui.button(carActions, "Choose head unit") { withPermissions { CarPairing.start(this) } }, first = true)
        ui.inRow(ui.button(carActions, "Forget", DesktopSetupViews.Emphasis.QUIET) {
            AlertDialog.Builder(this).setTitle("Forget selected head unit?")
                .setMessage("You can choose the head unit again later.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Forget") { _, _ -> CarPairing.forget(this); updateStatus() }.show()
        }, first = false)

        val wifi = ui.section(content, "Head unit network")
        network = ui.text(wifi, "", 16f, true)
        ui.text(wifi, "Wi-Fi Direct is configured automatically over Bluetooth. If the head unit uses its own access point, enter its network. If it connects to the phone's hotspot, turn the hotspot on in Android settings.", 13f)
        val netActions = ui.buttonRow(wifi)
        ui.inRow(ui.button(netActions, "Enter network") { editNetwork() }, first = true)
        ui.inRow(ui.button(netActions, "Remove", DesktopSetupViews.Emphasis.QUIET) {
            AlertDialog.Builder(this).setTitle("Remove saved network?")
                .setMessage("NewEra will forget the saved network name and password.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove") { _, _ -> CarWifi(this).clear(); updateStatus() }.show()
        }, first = false)
        ui.text(content, "This mode requires the head unit itself to support wireless CarLife. Bluetooth alone is not enough.", 13f)
    }

    override fun onResume() { super.onResume(); main.removeCallbacks(refresh); main.post(refresh) }
    override fun onPause() { main.removeCallbacks(refresh); super.onPause() }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("permission_settings_needed", permissionSettingsNeeded)
        super.onSaveInstanceState(outState)
    }

    private fun updateStatus() {
        if (!::status.isInitialized) return
        val wirelessEnabled = WirelessPrefs(this).enabled
        val permissionsMissing = wirelessEnabled && WirelessCarLife.missingPermissions(this).isNotEmpty()
        if (wirelessEnabled && !permissionsMissing) permissionSettingsNeeded = false
        val connected = CarLifeState.wirelessSession && CarLifeState.running
        val unavailable = WirelessCarLife.unavailableReason(this)
        connectionAction = when {
            connected || !permissionsMissing -> ConnectionAction.CONNECT
            permissionSettingsNeeded -> ConnectionAction.APP_SETTINGS
            else -> ConnectionAction.ALLOW
        }
        val message = when {
            connected -> "CarLife connected over Wi-Fi"
            connectionAction == ConnectionAction.APP_SETTINGS -> "Allow the required permissions in Android app settings."
            unavailable != null -> unavailable
            CarLifeState.wireless != null -> CarLifeState.wireless
            else -> "Ready to connect"
        }
        if (status.text.toString() != message) status.text = message
        if (connectionButton.text.toString() != connectionAction.label) connectionButton.text = connectionAction.label
        val enabled = wirelessEnabled && !connected && (permissionsMissing || unavailable == null)
        if (connectionButton.isEnabled != enabled) connectionButton.isEnabled = enabled
        val carText = CarProfile(this).let { it.btName ?: if (it.isSet) "Head unit selected" else "No head unit selected yet" }
        val networkText = CarWifi(this).ssid?.let { "Saved network: $it" } ?: "No network set manually"
        if (selectedCar.text.toString() != carText) selectedCar.text = carText
        if (network.text.toString() != networkText) network.text = networkText
    }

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
            status.text = "Turn on the wireless connection first"
            return
        }
        val missing = WirelessCarLife.missingPermissions(this)
        if (missing.isEmpty()) { action(); return }
        if (permissionSettingsNeeded) { openAppPermissions(); return }
        afterPermission = action
        requestPermissions(missing.toTypedArray(), REQUEST_PERMISSIONS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_PERMISSIONS) return
        val next = afterPermission
        afterPermission = null
        permissionSettingsNeeded = permissions.zip(grantResults.toList()).any { (permission, result) ->
            result != PackageManager.PERMISSION_GRANTED && !shouldShowRequestPermissionRationale(permission)
        }
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED } &&
            WirelessCarLife.missingPermissions(this).isEmpty()) next?.invoke()
        updateStatus()
    }

    private fun openAppPermissions() {
        runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }.onFailure {
            AlertDialog.Builder(this).setTitle("App permissions")
                .setMessage("Open Android Settings, find NewEra under Apps, then open Permissions.")
                .setPositiveButton("OK", null).show()
        }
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
