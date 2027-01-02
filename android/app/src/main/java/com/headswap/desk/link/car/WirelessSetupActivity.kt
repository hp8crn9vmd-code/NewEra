package com.headswap.desk.link.car

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import carlinkpro.wireless.WirelessTarget
import com.headswap.desk.CarLifeState
import com.headswap.desk.R
import com.headswap.desk.dex.DesktopSetupViews
import com.headswap.desk.dex.PermissionAnswer
import com.headswap.desk.link.bt.BluetoothSwitch
import com.headswap.desk.link.bt.BtListenPolicy
import com.headswap.desk.link.carlink.CarLinkLauncher
import com.headswap.desk.link.carlink.CarLinkState
import com.headswap.desk.link.carlink.HeadUnitPin
import com.headswap.desk.link.carlink.KnownHeadUnits
import com.headswap.desk.link.carlink.NearbyHeadUnits
import com.newera.launcher.ui.Sheet

/** Configuration only. The foreground BridgeService owns all connection resources. */
class WirelessSetupActivity : Activity() {
    private enum class Next(val label: String) { USE_WIFI("Use Wi-Fi"), ALLOW("Allow"), ALLOW_IN_SETTINGS("Open app settings"), BLUETOOTH("Turn on Bluetooth"), CHOOSE("Choose head unit"), CONNECT("Connect"), DISCONNECT("Disconnect") }

    private lateinit var ui: DesktopSetupViews
    private lateinit var status: DesktopSetupViews.Status
    private lateinit var nextButton: Button
    private lateinit var nearbyCard: DesktopSetupViews.Card
    private lateinit var car: DesktopSetupViews.Row
    private lateinit var forgetCar: DesktopSetupViews.Row
    private lateinit var network: DesktopSetupViews.Row
    private lateinit var removeNetwork: DesktopSetupViews.Row
    private lateinit var wifiState: DesktopSetupViews.Row
    private lateinit var bluetoothState: DesktopSetupViews.Row
    private var next = Next.CONNECT
    private var asked = false
    /** Android does not ask any more, so only its settings can allow what is missing. */
    private var onlyInSettings = false
    private val main = Handler(Looper.getMainLooper())
    private var afterPermission: (() -> Unit)? = null
    private var pinDialog: Sheet? = null
    private val nearby by lazy { NearbyHeadUnits(this, ::showNearby) }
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

        nearbyCard = ui.card(content, "Found nearby", "Tap yours. The first time it asks for the PIN shown on the car screen.")
        nearbyCard.visible(false)

        val unit = ui.card(content, "Head unit", "If yours is not found nearby, choose its paired Bluetooth device. NewEra can then connect as soon as the car appears. The head unit itself has to support a wireless connection.").rows
        car = ui.navigation(unit, "Bluetooth device") { chooseCar() }
        forgetCar = ui.action(unit, "Forget this head unit") {
            Sheet.Builder(this).setTitle("Forget this head unit?")
                .setMessage("You can choose it again later.")
                .setNegativeButton("Cancel", null)
                .setDestructive().setPositiveButton("Forget") { _, _ -> CarPairing.forget(this); updateStatus() }.show()
        }

        val wifi = ui.card(content, "Network", "Most head units set up Wi-Fi over Bluetooth by themselves. Enter a network only if yours has its own access point.").rows
        network = ui.navigation(wifi, "Head unit network") { editNetwork() }
        removeNetwork = ui.action(wifi, "Remove this network") {
            Sheet.Builder(this).setTitle("Remove this network?")
                .setMessage("NewEra forgets its name and password.")
                .setNegativeButton("Cancel", null)
                .setDestructive().setPositiveButton("Remove") { _, _ -> CarWifi(this).clear(); updateStatus() }.show()
        }

        val phone = ui.card(content, "On this phone").rows
        wifiState = ui.navigation(phone, "Wi-Fi", icon = R.drawable.ic_wifi) { openSettings(Settings.Panel.ACTION_WIFI) }
        bluetoothState = ui.navigation(phone, "Bluetooth", icon = R.drawable.ic_bluetooth) {
            if (BluetoothSwitch.isOn(this)) openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) else turnOnBluetooth(REQUEST_BLUETOOTH)
        }
        updateStatus()
    }

    private fun act() {
        when (next) {
            Next.USE_WIFI -> { WirelessPrefs(this).enabled = true; updateStatus() }
            Next.ALLOW, Next.ALLOW_IN_SETTINGS -> withPermissions { updateStatus() }
            Next.BLUETOOTH -> turnOnBluetooth(REQUEST_BLUETOOTH)
            Next.CHOOSE -> chooseCar()
            Next.CONNECT -> withPermissions { WirelessCarLife.startReady(this); updateStatus() }
            Next.DISCONNECT -> { com.headswap.desk.ui.Actions.stopBridge(this); updateStatus() }
        }
    }

    override fun onResume() { super.onResume(); main.removeCallbacks(refresh); main.post(refresh) }
    override fun onPause() { main.removeCallbacks(refresh); super.onPause() }
    override fun onStop() { nearby.stop(); showNearby(emptyList()); super.onStop() }
    override fun onDestroy() { pinDialog?.dismiss(); super.onDestroy() }

    private fun showNearby(units: List<WirelessTarget>) {
        if (!::nearbyCard.isInitialized || units.isEmpty() && nearbyCard.rows.childCount == 0) return
        nearbyCard.rows.removeAllViews()
        val known = KnownHeadUnits(this)
        for (unit in units) ui.navigation(nearbyCard.rows, NearbyHeadUnits.name(unit), icon = R.drawable.ic_car) { connect(unit) }
            .summary(if (known.find(unit)?.paired == true) "Paired. Connects without a PIN" else "New. Needs the PIN once")
        nearbyCard.visible(units.isNotEmpty())
    }

    private fun connect(unit: WirelessTarget) {
        pinDialog?.dismiss()
        if (KnownHeadUnits(this).find(unit)?.paired == true) {
            CarLinkLauncher.wifi(this, unit, pin = null)
            updateStatus()
            return
        }
        pinDialog = HeadUnitPin.ask(this, ui, NearbyHeadUnits.name(unit),
            "Enter the PIN shown on the car screen. It is needed only once.", wireless = true, {}) { pin ->
            CarLinkLauncher.wifi(this, unit, pin)
            updateStatus()
        }
    }

    private fun updateStatus() {
        if (!::bluetoothState.isInitialized) return
        val prefs = WirelessPrefs(this)
        val chosen = CarProfile(this).let { it.btName ?: if (it.isSet) "Chosen" else null }
        val connected = CarLifeState.wirelessSession && CarLifeState.running
        nearby.run(!isFinishing && prefs.enabled && !CarLifeState.running)
        if (CarLifeState.running) showNearby(emptyList())
        val refusal = WirelessCarLife.unavailableReason(this)
        val permissionsMissing = WirelessCarLife.missingPermissions(this).isNotEmpty()
        if (!permissionsMissing) onlyInSettings = false
        val bluetoothOn = BluetoothSwitch.adapter(this) == null || BluetoothSwitch.isOn(this)
        next = when {
            connected -> Next.DISCONNECT
            !prefs.enabled -> Next.USE_WIFI
            onlyInSettings -> Next.ALLOW_IN_SETTINGS
            permissionsMissing ||
                !asked && chosen == null && CarLinkLauncher.missingPermissions(this).isNotEmpty() -> Next.ALLOW
            !bluetoothOn && BtListenPolicy.saysOff(waiting = true, sessionActive = CarLifeState.running, CarProfile(this).connMode, CarWifi(this).isSet) -> Next.BLUETOOTH
            prefs.mode == CarLifeConnectionMode.AUTO && !WirelessCarLife.hasConfiguredCar(this) -> Next.CHOOSE
            else -> Next.CONNECT
        }
        val progress = CarLifeState.wireless
        when {
            connected && CarLifeState.carLink && CarLifeState.videoMode == null ->
                status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.PROGRESS, "Connecting", CarLifeState.status)
            connected -> status.show(R.drawable.ic_check, DesktopSetupViews.Tone.SUCCESS, "Connected", "Over Wi-Fi.")
            next == Next.USE_WIFI -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.NEUTRAL, "Wi-Fi is not used", "NewEra connects over USB now.")
            next == Next.ALLOW -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.WARNING, "One permission is needed", "Android has to allow nearby devices and the local network.")
            next == Next.ALLOW_IN_SETTINGS -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.WARNING, "One permission is needed", "In the app settings, open Permissions and allow Nearby devices.")
            next == Next.BLUETOOTH -> status.show(R.drawable.ic_bluetooth, DesktopSetupViews.Tone.WARNING, "Bluetooth is off", "The head unit finds this phone over Bluetooth, and NewEra finds the head unit.")
            CarLinkState.note != null -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.WARNING, "Couldn't connect", CarLinkState.note.orEmpty())
            next == Next.CHOOSE -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.PROGRESS, "Looking for your head unit", "Open CarLife or CarLink on it. In a BYD, CarLink is under phone connection. If nothing appears here, choose its Bluetooth device.")
            refusal != null -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.WARNING, "Not ready yet", refusal)
            progress != null -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.PROGRESS, "Connecting", progress)
            else -> status.show(R.drawable.ic_wifi, DesktopSetupViews.Tone.PROGRESS, "Ready to connect", "Turn on Wi-Fi and Bluetooth, and open CarLife or CarLink on the head unit.")
        }
        if (nextButton.text.toString() != next.label) nextButton.text = next.label
        nextButton.isEnabled = next != Next.CONNECT || refusal == null
        car.summary(chosen ?: "Not chosen yet")
        forgetCar.visible(chosen != null)
        val saved = CarWifi(this).ssid
        network.summary(saved ?: "Automatic")
        removeNetwork.visible(saved != null)
        wifiState.summary(onOff { getSystemService(android.net.wifi.WifiManager::class.java).isWifiEnabled })
        bluetoothState.summary(onOff { BluetoothSwitch.isOn(this) })
    }

    /** Paired devices are known only while Bluetooth is on. */
    private fun chooseCar() = withPermissions {
        if (BluetoothSwitch.isOn(this)) CarPairing.start(this) else turnOnBluetooth(REQUEST_BLUETOOTH_TO_CHOOSE)
    }

    private fun turnOnBluetooth(request: Int) = withPermissions {
        if (!BluetoothSwitch.ask(this, request)) openSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
    }

    private fun onOff(read: () -> Boolean): String = runCatching(read).fold({ if (it) "On" else "Off" }, { "" })

    private fun openSettings(action: String) {
        try { startActivity(Intent(action)) }
        catch (_: android.content.ActivityNotFoundException) {
            Sheet.Builder(this).setTitle("Open phone settings")
                .setMessage("Open Wi-Fi or Bluetooth in your phone's Settings.")
                .setPositiveButton("OK", null).show()
        } catch (_: SecurityException) {
            Sheet.Builder(this).setMessage("Open this setting manually on the phone.")
                .setPositiveButton("OK", null).show()
        }
    }

    private fun withPermissions(action: () -> Unit) {
        if (!WirelessPrefs(this).enabled) {
            updateStatus()
            return
        }
        // Asked together, so that the search doesn't need a second question. A refused search blocks nothing else.
        val missing = CarLinkLauncher.missingPermissions(this)
        val needed = WirelessCarLife.missingPermissions(this)
        if (missing.isEmpty() || asked && needed.isEmpty()) { action(); return }
        if (onlyInSettings && needed.isNotEmpty()) { PermissionAnswer.openSettings(this); return }
        asked = true
        afterPermission = action
        requestPermissions(missing.toTypedArray(), REQUEST_PERMISSIONS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_PERMISSIONS) return
        val next = afterPermission
        afterPermission = null
        val needed = WirelessCarLife.missingPermissions(this)
        // No answer at all means that the question was interrupted.
        if (grantResults.isNotEmpty()) onlyInSettings = PermissionAnswer.onlyInSettings(this, needed)
        if (needed.isEmpty()) next?.invoke()
        updateStatus()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_BLUETOOTH_TO_CHOOSE && resultCode == RESULT_OK) CarPairing.start(this)
        if (requestCode == REQUEST_BLUETOOTH) updateStatus()
        if (requestCode == CarPairing.REQ_CAR_PAIR) { CarPairing.onResult(this, resultCode, data); updateStatus() }
    }

    private fun editNetwork() {
        val saved = CarWifi(this)
        val box = ui.dialogColumn()
        val name = ui.field("Head unit Wi-Fi network name").apply { setText(saved.ssid) }
        val password = ui.field("Password (leave empty for an open network)").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            setText(saved.pass)
        }
        box.addView(name); box.addView(password)
        val dialog = Sheet.Builder(this).setTitle("Head unit network").setView(box)
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        dialog.setOnShowListener {
            dialog.getButton(Sheet.BUTTON_POSITIVE).setOnClickListener {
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

    companion object {
        private const val REQUEST_PERMISSIONS = 196
        private const val REQUEST_BLUETOOTH = 197
        private const val REQUEST_BLUETOOTH_TO_CHOOSE = 198
    }
}
