package com.headswap.desk.link.bt

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper

/** The devices that are connected now, for music (A2DP) or calls (HEADSET), via public API. */
internal object BtDevices {
    private const val PROXY_TIMEOUT_MS = 2_000L

    /** What is paired with this phone, the likeliest car first. Empty without the permission and while Bluetooth is off. */
    @SuppressLint("MissingPermission")
    fun paired(ctx: Context): List<BtDevice> = runCatching {
        BluetoothSwitch.adapter(ctx)?.bondedDevices.orEmpty()
            // No head unit speaks Bluetooth LE alone: that is a watch, a tag or a lamp.
            .filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
            .map { BtDevice(it.address, it.alias ?: it.name ?: it.address, it.bluetoothClass?.deviceClass ?: 0) }
            .sortedWith(BtKind.carsFirst)
    }.getOrDefault(emptyList())

    /** [done] comes on the main thread, exactly once. Nothing is connected without the permission or with Bluetooth off. */
    @SuppressLint("MissingPermission")
    fun connected(ctx: Context, profiles: IntArray, done: (List<BtDevice>) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        val adapter = BluetoothSwitch.adapter(ctx)
        if (adapter == null || !BluetoothSwitch.mayAsk(ctx) || !adapter.isEnabled) return done(emptyList())
        // Changed by the main thread only: the answers of Android are moved over.
        var left = profiles.size
        var finished = false
        val found = LinkedHashMap<String, BtDevice>()
        fun finish() {
            if (finished) return
            finished = true
            done(found.values.toList())
        }
        fun answered(devices: List<BtDevice>) {
            devices.forEach { one -> found.merge(one.address, one) { old, new -> old.copy(calls = old.calls || new.calls) } }
            if (--left == 0) finish()
        }
        main.postDelayed({ finish() }, PROXY_TIMEOUT_MS) // Android may never answer.
        for (profile in profiles) {
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                    val devices = runCatching {
                        proxy.connectedDevices.map { BtDevice(it.address, it.alias ?: it.name.orEmpty(), it.bluetoothClass?.deviceClass ?: 0, calls = p == BluetoothProfile.HEADSET) }
                    }.getOrDefault(emptyList())
                    runCatching { adapter.closeProfileProxy(p, proxy) }
                    main.post { answered(devices) }
                }
                override fun onServiceDisconnected(p: Int) {}
            }
            val asked = runCatching { adapter.getProfileProxy(ctx.applicationContext, listener, profile) }.getOrDefault(false)
            if (!asked) main.post { answered(emptyList()) }
        }
    }
}

/** Bluetooth of the phone itself. An app cannot switch it on, and should not: Android asks the person. */
internal object BluetoothSwitch {
    fun adapter(context: Context): BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    fun isOn(context: Context): Boolean = runCatching { adapter(context)?.isEnabled == true }.getOrDefault(false)
    fun mayAsk(context: Context) = context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** false if this phone has no such question. Its own settings are left then. */
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun ask(activity: Activity, request: Int): Boolean =
        mayAsk(activity) && runCatching { activity.startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), request) }.isSuccess
}
