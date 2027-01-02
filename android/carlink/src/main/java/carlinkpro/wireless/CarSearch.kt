// SPDX-License-Identifier: GPL-3.0-or-later
package carlinkpro.wireless

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import org.aionlink.iccoa.AdvertisementEvidence

/** A head unit that announces CarLink over Bluetooth. [name] may be empty; [token] stays when the address changes. */
class WirelessTarget(val device: BluetoothDevice, val name: String, val token: String?) {
    val address: String get() = device.address
}

/** One search. Results come on the main thread, again each time a head unit is heard. */
@SuppressLint("MissingPermission") // The app asks for the permissions before it searches.
class CarSearch(context: Context, private val found: (WirelessTarget) -> Unit, private val failed: (Int) -> Unit = {}) : AutoCloseable {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var running = false

    private val callback = object : ScanCallback() {
        override fun onScanResult(type: Int, result: ScanResult) {
            if (!running || !result.isConnectable) return
            val record = result.scanRecord
            val name = record?.deviceName ?: try { result.device.name } catch (_: SecurityException) { null }
            val data = record?.serviceData.orEmpty().mapKeys { it.key.uuid.toString() }
            val services = record?.serviceUuids.orEmpty().map { it.uuid.toString() } + data.keys
            val token = AdvertisementEvidence.token(data[AdvertisementEvidence.TOKEN_DATA])
            if (token != null || AdvertisementEvidence.matches(name, services)) found(WirelessTarget(result.device, name.orEmpty().trim(), token))
        }
        override fun onScanFailed(errorCode: Int) { running = false; failed(errorCode) }
    }

    /**
     * [quiet] is for a search of minutes while nobody looks: Android then only wakes NewEra for head units, which also works
     * with the screen off. Otherwise everything around is looked at, as some head units only carry CarLink in their name.
     * False when Bluetooth is off.
     */
    fun start(quiet: Boolean = false): Boolean {
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner ?: return false
        val filters = if (!quiet) emptyList() else
            listOf(AdvertisementEvidence.ADVERTISED_SERVICE, AdvertisementEvidence.GATT_SERVICE).map {
                ScanFilter.Builder().setServiceUuid(ParcelUuid.fromString(it)).build()
            } + ScanFilter.Builder().setServiceData(ParcelUuid.fromString(AdvertisementEvidence.TOKEN_DATA), ByteArray(0)).build()
        val mode = if (quiet) ScanSettings.SCAN_MODE_LOW_POWER else ScanSettings.SCAN_MODE_LOW_LATENCY
        scanner.startScan(filters, ScanSettings.Builder().setScanMode(mode).build(), callback)
        running = true
        return true
    }

    override fun close() {
        if (!running) return
        running = false
        runCatching { adapter?.bluetoothLeScanner?.stopScan(callback) } // Bluetooth may have been switched off meanwhile.
    }
}
