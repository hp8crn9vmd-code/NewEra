package com.headswap.desk.phone

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager

/**
 * Whether a call can be heard and spoken in the car. CarLife and CarLink carry no calls: their sound and the microphone of
 * the car go over Bluetooth, straight between the car and Android. So this is the one thing that has to be on.
 */
internal object HandsFree {
    /** [name] is the car, as its owner called it. Empty if Android does not say. */
    data class Status(val state: State, val name: String = "")
    enum class State {
        /** This phone has no Bluetooth. */
        NONE,
        OFF,
        /** On, but nothing is connected that takes calls. */
        ALONE,
        CONNECTED,
    }

    fun mayAsk(context: Context) = context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun status(context: Context): Status {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return Status(State.NONE)
        if (!runCatching { adapter.isEnabled }.getOrDefault(false)) return Status(State.OFF)
        val device = context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
        val connected = device != null || mayAsk(context) &&
            runCatching { adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED }.getOrDefault(false)
        return if (connected) Status(State.CONNECTED, device?.productName?.toString().orEmpty().trim()) else Status(State.ALONE)
    }

    /** Android's own question. An app cannot switch Bluetooth on by itself, and should not. */
    fun turnOn() = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)

    /** Says that something has changed. Call the answer to end it. */
    fun watch(context: Context, changed: () -> Unit): () -> Unit {
        val app = context.applicationContext
        val receiver = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = changed() }
        app.registerReceiver(receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply {
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }, Context.RECEIVER_EXPORTED)
        return { runCatching { app.unregisterReceiver(receiver) } }
    }
}
