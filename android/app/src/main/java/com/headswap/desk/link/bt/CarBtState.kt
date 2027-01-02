package com.headswap.desk.link.bt

import android.bluetooth.BluetoothProfile
import android.content.Context
import com.headswap.desk.link.car.CarMac
import com.headswap.desk.link.car.CarProfile

/**
 * Whether the phone is connected to the car over Bluetooth (A2DP or HEADSET). Needed by the "reconnect Bluetooth" check: the
 * car ACL may have come before we started listening for carlife.
 */
object CarBtState {
    private val PROFILES = intArrayOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)

    /**
     * The [done] answer comes on the main thread, exactly once. [mac] - the chosen car's address; null (no car chosen) - a
     * device that says it is a car. Headphones and a watch never count: they are on the phone all day. No BLUETOOTH_CONNECT
     * permission or Bluetooth off - false.
     */
    fun check(ctx: Context, mac: String?, done: (Boolean) -> Unit) = BtDevices.connected(ctx, PROFILES) { devices ->
        done(devices.any { if (mac == null) BtKind.isCar(it.deviceClass) else CarMac.same(it.address, mac) })
    }

    /** The devices that are connected now and say that they are a car. */
    internal fun cars(ctx: Context, done: (List<BtDevice>) -> Unit) = BtDevices.connected(ctx, PROFILES) { devices ->
        done(devices.filter { BtKind.isCar(it.deviceClass) })
    }

    /** The chosen car or any other, for what must not happen while somebody sits in one. */
    fun anyCar(ctx: Context, done: (Boolean) -> Unit) = BtDevices.connected(ctx, PROFILES) { devices ->
        val mine = CarProfile(ctx).btMac
        done(devices.any { BtKind.isCar(it.deviceClass) || CarMac.same(it.address, mine) })
    }
}
