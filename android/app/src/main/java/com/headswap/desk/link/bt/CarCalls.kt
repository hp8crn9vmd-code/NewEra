package com.headswap.desk.link.bt

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.headswap.desk.link.bt.CarCallPolicy.State
import com.headswap.desk.link.bt.CarCallPolicy.Status
import com.headswap.desk.link.car.CarProfile

/**
 * Whether a call can be heard and spoken in the car. CarLife and CarLink carry no calls: their sound and the microphone of
 * the car go over Bluetooth, straight between the car and Android. So this is the one thing that has to be on.
 */
internal class CarCalls(private val context: Context, private val changed: () -> Unit) {
    var status: Status = first()
        private set
    private var receiver: BroadcastReceiver? = null
    private var round = 0

    fun start() {
        if (receiver != null) return
        val added = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = look() }
        // Android's Bluetooth is an app of its own. What it says reaches only a receiver that is open to other apps, and
        // nobody else may send these two.
        context.registerReceiver(added, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply {
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }, Context.RECEIVER_EXPORTED)
        receiver = added
        look()
    }

    fun stop() {
        round++
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
    }

    private fun look() {
        val asked = ++round
        val now = first()
        // What was known stays until Android has answered, so that the page does not flicker.
        if (now.state == State.NONE || now.state == State.OFF || !BluetoothSwitch.mayAsk(context)) { show(now); return }
        BtDevices.connected(context, intArrayOf(BluetoothProfile.HEADSET)) { devices ->
            if (asked == round) show(CarCallPolicy.status(devices, CarProfile(context).btMac))
        }
    }

    private fun show(next: Status) { status = next; changed() }

    /** What can be said at once. Without the permission Android names the device and does not say what it is. */
    private fun first(): Status {
        if (BluetoothSwitch.adapter(context) == null) return Status(State.NONE)
        if (!BluetoothSwitch.isOn(context)) return Status(State.OFF)
        if (BluetoothSwitch.mayAsk(context)) return Status(State.ALONE)
        val name = context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }?.productName?.toString().orEmpty().trim()
        return if (name.isEmpty()) Status(State.ALONE) else Status(State.OTHER, name)
    }
}
