// SPDX-License-Identifier: GPL-3.0-or-later
package carlinkpro.wireless

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.SystemClock
import carlinkpro.End
import carlinkpro.RouteFailure
import java.util.UUID
import org.aionlink.iccoa.AdvertisementEvidence
import org.aionlink.iccoa.ServerInfo
import org.aionlink.iccoa.ServerInfoBuffer
import org.aionlink.iccoa.ServerInfoException

/**
 * The Bluetooth step as FT does it in cars: connect, ask for a long message size, find the service, listen, introduce the
 * phone. Switching the notifications on in the head unit as well made a Toyota stop, so that is only done when it stays
 * silent, and reading the answer directly is the last resort.
 */
@SuppressLint("MissingPermission") // The app asks for the permissions before it starts a connection.
internal class GattRadio(private val context: Context, private val device: BluetoothDevice,
                         private val note: (String) -> Unit) : CarRadio {
    private sealed interface Signal {
        data class Link(val status: Int, val state: Int) : Signal
        data class Mtu(val mtu: Int) : Signal
        data class Services(val status: Int) : Signal
        data class Written(val status: Int) : Signal
        class Received(val bytes: ByteArray) : Signal
    }

    private val signals = Signals<Signal>()
    private val lock = Any()
    @Volatile private var closed = false
    @Volatile private var link: BluetoothGatt? = null
    private var opening = false // guarded by lock
    private var ready = false
    private val answer = ServerInfoBuffer()

    private val callback = object : BluetoothGattCallback() {
        private fun send(gatt: BluetoothGatt, signal: Signal) { if (gatt === link) signals.send(signal) }
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            // The first callback may come before connectGatt has returned.
            synchronized(lock) { if (opening) { opening = false; link = gatt } }
            send(gatt, Signal.Link(status, newState))
        }
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) = send(gatt, Signal.Mtu(mtu))
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = send(gatt, Signal.Services(status))
        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (characteristic.uuid == CLIENT_INFO) send(gatt, Signal.Written(status))
        }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid == SERVER_INFO) send(gatt, Signal.Received(value.copyOf()))
        }
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            if (characteristic.uuid == SERVER_INFO && status == BluetoothGatt.GATT_SUCCESS) send(gatt, Signal.Received(value.copyOf()))
        }
    }

    override fun open() {
        if (ready) return
        signals.clear()
        synchronized(lock) { opening = !closed }
        val gatt = try {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
                .also { synchronized(lock) { if (opening) { opening = false; link = it } } }
        } catch (e: SecurityException) { throw RouteFailure(End.DENIED, "no permission for Bluetooth") }
            ?: throw lost("Bluetooth is off")
        if (closed) { release(gatt); throw RouteFailure(End.CANCELLED, "ended") } // close() may have come in between
        val end = now() + CONNECT_MS
        while (true) {
            val signal = signals.await(end - now()) ?: throw lost("no Bluetooth connection within ${CONNECT_MS / 1000} s")
            if (signal !is Signal.Link) continue
            if (signal.status == BluetoothGatt.GATT_SUCCESS && signal.state == BluetoothProfile.STATE_CONNECTED) break
            throw lost("Bluetooth connection failed with ${signal.status}")
        }
        var mtu = 23
        if (gatt.requestMtu(MTU)) {
            val limit = now() + MTU_MS
            while (true) {
                val signal = signals.await(limit - now()) ?: break
                if (signal is Signal.Mtu) { mtu = signal.mtu; break }
                failOnLoss(signal)
            }
        }
        discover(gatt)
        val service = gatt.getService(SERVICE)
        val incoming = service?.getCharacteristic(SERVER_INFO)
        if (incoming == null || service.getCharacteristic(CLIENT_INFO) == null)
            throw RouteFailure(End.INVALID, "no CarLink service behind this Bluetooth name")
        if (!gatt.setCharacteristicNotification(incoming, true)) throw lost("Android refused to listen")
        note("Bluetooth: connected, MTU $mtu")
        ready = true
    }

    private fun discover(gatt: BluetoothGatt) {
        if (!gatt.discoverServices()) throw lost("Android refused to look for services")
        val end = now() + SERVICES_MS
        while (true) {
            val signal = signals.await(end - now()) ?: throw lost("no services within ${SERVICES_MS / 1000} s")
            failOnLoss(signal)
            if (signal !is Signal.Services) continue
            if (signal.status != BluetoothGatt.GATT_SUCCESS) throw lost("the services failed with ${signal.status}")
            return
        }
    }

    override fun introduce(message: ByteArray): Answer {
        val gatt = link ?: throw lost("no Bluetooth connection")
        val target = gatt.getService(SERVICE)?.getCharacteristic(CLIENT_INFO) ?: throw lost("the service is gone")
        answer.reset()
        signals.clear()
        if (gatt.writeCharacteristic(target, message, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) != BluetoothStatusCodes.SUCCESS)
            throw lost("Android refused to send")
        var written = false
        var nudges = 0
        var next = now() + WRITE_MS
        var begun = now()
        while (true) {
            when (val signal = signals.await(next - now())) {
                null -> {
                    if (!written) throw lost("the message was not taken")
                    when (nudges++) {
                        0 -> { subscribe(gatt); next = begun + READ_AFTER_MS }
                        1 -> { gatt.getService(SERVICE)?.getCharacteristic(SERVER_INFO)?.takeIf(::readable)?.let(gatt::readCharacteristic)
                            next = begun + ANSWER_MS }
                        else -> return Answer.Silent
                    }
                }
                is Signal.Written -> {
                    if (signal.status != BluetoothGatt.GATT_SUCCESS) return Answer.Refused(signal.status)
                    if (!written) { written = true; begun = now(); next = begun + SUBSCRIBE_AFTER_MS }
                }
                is Signal.Received -> take(signal.bytes)?.let { return Answer.Server(it) }
                else -> failOnLoss(signal)
            }
        }
    }

    private fun take(part: ByteArray): ServerInfo? = try {
        answer.add(part)?.let { whole -> try { ServerInfo.parse(whole) } finally { whole.fill(0) } }
    } catch (e: ServerInfoException) { throw RouteFailure(End.INVALID, "unusable network data (${e.fault})") } finally { part.fill(0) }

    private fun readable(it: BluetoothGattCharacteristic) = it.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0

    private fun subscribe(gatt: BluetoothGatt) {
        val descriptor = gatt.getService(SERVICE)?.getCharacteristic(SERVER_INFO)?.getDescriptor(SUBSCRIPTION) ?: return
        note("Bluetooth: asking for notifications")
        gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
    }

    private fun failOnLoss(signal: Signal) {
        if (signal is Signal.Link && signal.state != BluetoothProfile.STATE_CONNECTED) {
            ready = false
            throw lost("the head unit ended the Bluetooth connection with ${signal.status}")
        }
    }

    override fun hangUp() {
        ready = false
        val old = synchronized(lock) { opening = false; link.also { link = null } } ?: return
        release(old)
    }

    override fun close() {
        closed = true
        signals.close()
        hangUp()
    }

    private fun release(gatt: BluetoothGatt) {
        runCatching { gatt.disconnect() }
        runCatching { gatt.close() }
    }

    private fun lost(why: String) = RouteFailure(End.LOST, why)
    private fun now() = SystemClock.elapsedRealtime()

    private companion object {
        val SERVICE: UUID = UUID.fromString(AdvertisementEvidence.GATT_SERVICE)
        val CLIENT_INFO: UUID = UUID.fromString(AdvertisementEvidence.CLIENT_INFO)
        val SERVER_INFO: UUID = UUID.fromString(AdvertisementEvidence.SERVER_INFO)
        val SUBSCRIPTION: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val MTU = 512
        const val CONNECT_MS = 12_000L
        const val MTU_MS = 2_000L
        const val SERVICES_MS = 10_000L
        const val WRITE_MS = 10_000L
        const val SUBSCRIBE_AFTER_MS = 4_000L
        const val READ_AFTER_MS = 8_000L
        const val ANSWER_MS = 13_000L
    }
}
