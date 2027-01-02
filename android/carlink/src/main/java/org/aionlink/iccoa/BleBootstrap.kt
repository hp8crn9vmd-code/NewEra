package org.aionlink.iccoa

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import org.json.JSONObject

/** How phone and car meet on Wi-Fi: in the car's Wi-Fi Direct group or in the car's own network. */
enum class NetworkMode(val wireValue: Int) { P2P(1001), ACCESS_POINT(1002) }

/** What the phone says about itself. Nothing in it pretends to be the phone of a partner. */
class ClientName(val id: String, val model: String, val manufacturer: String, val app: String = APP_NAME) {
    init {
        require(id.matches(Regex("[A-Za-z0-9]{6}"))) { "Bad phone id" }
        require(model.isNotBlank() && model.toByteArray().size <= 64) { "Bad phone model" }
    }
    companion object { const val APP_NAME = "NewEra" }
}

/**
 * The first message to the car, over Bluetooth. Without a PIN it asks for the quick reconnection of a phone the car
 * already knows. The fields of [NetworkMode.ACCESS_POINT] are those FT uses successfully in cars.
 */
class ClientInfo(private val name: ClientName, private val pin: String?, private val mac: String,
                 private val supports5Ghz: Boolean, private val mode: NetworkMode, private val channel: Int = 1) {
    init {
        require(pin == null || pin.matches(Regex("[0-9]{6}"))) { "The PIN has six digits" }
        require(validUnicastMac(mac) || mac == HIDDEN_MAC) { "Bad phone address" }
    }

    fun encode(): ByteArray {
        val json = JSONObject().put("id", name.id).put("model", name.model).put("name", name.app)
        if (pin != null) json.put("pinCodeOrAuthentication", pin)
        json.put("band", if (supports5Ghz) 1 else 0).put("mac", mac).put("type", mode.wireValue)
        if (mode == NetworkMode.ACCESS_POINT) json.put("manufactures", name.manufacturer).put("channel", channel)
        return json.toString().toByteArray().also { require(it.size <= 512) { "ClientInfo is too long for Bluetooth" } }
    }

    override fun toString() = "ClientInfo(redacted)"

    companion object {
        /** What Android gives an ordinary app instead of the phone's own Wi-Fi Direct address. */
        const val HIDDEN_MAC = "02:00:00:00:00:00"

        /** The Wi-Fi channel for a frequency in MHz. */
        fun channel(frequency: Int): Int = when (frequency) {
            in 2412..2472 -> (frequency - 2412) / 5 + 1
            2484 -> 14
            in 5180..5825 -> (frequency - 5180) / 5 + 36
            else -> 1
        }

        /** An address that belongs to no device, for a car that only wants one to be there. */
        fun inventedMac(random: java.util.Random = java.security.SecureRandom()): String {
            val bytes = ByteArray(6).also(random::nextBytes)
            bytes[0] = ((bytes[0].toInt() and 0xfc) or 2).toByte()
            return bytes.joinToString(":") { "%02x".format(it) }.takeIf(::validUnicastMac) ?: inventedMac(random)
        }
    }
}

fun validUnicastMac(value: String): Boolean {
    if (!value.matches(Regex("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}"))) return false
    if (value.equals(ClientInfo.HIDDEN_MAC, true) || value == "00:00:00:00:00:00") return false
    return value.substring(0, 2).toInt(16) and 1 == 0
}

enum class ServerInfoFault { SIZE, UTF8, JSON, MODE, REQUIRED_FIELDS, SSID, PSK, MAC, FREQUENCY }
class ServerInfoException(val fault: ServerInfoFault) : IllegalArgumentException("Unusable ServerInfo: $fault")

/** The car's answer: how to join its network, for this connection only. Never logged or stored. */
class ServerInfo private constructor(val ssid: String, val passphrase: String,
                                     /** Null when the car doesn't know its own: Android hides it from ordinary apps. */
                                     val mac: String?, val frequency: Int, val mode: NetworkMode) {
    override fun toString() = "ServerInfo(redacted)"

    companion object {
        const val MAX_BYTES = 4096

        fun parse(bytes: ByteArray): ServerInfo {
            check(bytes.isNotEmpty() && bytes.size <= MAX_BYTES, ServerInfoFault.SIZE)
            val text = try {
                Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: Exception) { throw ServerInfoException(ServerInfoFault.UTF8) }
            val json = try { JSONObject(text) } catch (_: Exception) { throw ServerInfoException(ServerInfoFault.JSON) }
            try {
                val mode = NetworkMode.entries.firstOrNull { it.wireValue == json.optInt("type", 1001) }
                    ?: throw ServerInfoException(ServerInfoFault.MODE)
                fun present(name: String) = json.has(name) && !json.isNull(name)
                val needed = if (mode == NetworkMode.P2P) listOf("ssid", "psk", "mac", "freq") else listOf("ssid", "psk")
                check(needed.all(::present), ServerInfoFault.REQUIRED_FIELDS)
                val ssid = json.get("ssid") as? String ?: throw ServerInfoException(ServerInfoFault.SSID)
                val psk = json.get("psk") as? String ?: throw ServerInfoException(ServerInfoFault.PSK)
                val mac = if (present("mac")) json.get("mac") as? String ?: "?" else ""
                val freq = try { if (present("freq")) json.getInt("freq") else 0 }
                    catch (_: Exception) { throw ServerInfoException(ServerInfoFault.FREQUENCY) }
                check(ssid.toByteArray().size in 1..32 && '\u0000' !in ssid, ServerInfoFault.SSID)
                check(psk.length in 8..63 && psk.all { it.code in 32..126 }, ServerInfoFault.PSK)
                if (mode == NetworkMode.P2P) {
                    check(ssid.startsWith("DIRECT-") && ssid.length >= 9, ServerInfoFault.SSID)
                    check(validUnicastMac(mac) || mac == ClientInfo.HIDDEN_MAC, ServerInfoFault.MAC)
                    check(freq in 2412..2484 || freq in 5000..5900, ServerInfoFault.FREQUENCY)
                }
                return ServerInfo(ssid, psk, mac.takeIf(::validUnicastMac), freq, mode)
            } catch (error: ServerInfoException) {
                throw error
            } catch (_: Exception) {
                // Never pass on JSON exceptions: their messages can contain the password.
                throw ServerInfoException(ServerInfoFault.JSON)
            }
        }

        private fun check(condition: Boolean, fault: ServerInfoFault) { if (!condition) throw ServerInfoException(fault) }
    }
}

/** A car may cut its answer into several notifications. Each answer is one JSON object. */
class ServerInfoBuffer {
    private val bytes = ByteArrayOutputStream()

    /** The whole answer once its last part is here, else null. The caller wipes it. */
    fun add(part: ByteArray): ByteArray? {
        if (part.firstOrNull() == '{'.code.toByte()) bytes.reset()
        if (bytes.size() + part.size > ServerInfo.MAX_BYTES) { bytes.reset(); throw ServerInfoException(ServerInfoFault.SIZE) }
        bytes.write(part)
        val whole = bytes.toByteArray()
        if (String(whole, Charsets.UTF_8).trimEnd { it <= ' ' }.lastOrNull() != '}') { whole.fill(0); return null }
        bytes.reset()
        return whole
    }

    fun reset() = bytes.reset()
}
