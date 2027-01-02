// SPDX-License-Identifier: GPL-3.0-or-later
package carlinkpro.wireless

import carlinkpro.End
import carlinkpro.Grant
import carlinkpro.Route
import carlinkpro.RouteFailure
import carlinkpro.Step
import org.aionlink.iccoa.ClientInfo
import org.aionlink.iccoa.ClientName
import org.aionlink.iccoa.NetworkMode
import org.aionlink.iccoa.ServerInfo

/** What came back after the phone introduced itself. */
internal sealed interface Answer {
    class Server(val info: ServerInfo) : Answer
    data object Silent : Answer
    /** The head unit refused the message itself. */
    data class Refused(val status: Int) : Answer
}

/** The Bluetooth connection to one head unit. Every call may take a while; closing ends it. */
internal interface CarRadio : AutoCloseable {
    /** Does nothing while connected. Throws [RouteFailure] when the head unit can't be reached. */
    fun open()
    fun introduce(message: ByteArray): Answer
    /** Hangs up; [open] may follow. */
    fun hangUp()
}

/** The phone's Wi-Fi, as far as a hand-over needs it. */
internal interface CarWifi : AutoCloseable {
    val supports5Ghz: Boolean
    /** The channel the phone is on now, which a car's network may then use too. */
    val channel: Int
    /** The address to name for Wi-Fi Direct, or null when the phone can't use it now. */
    fun directAddress(): String?
    /** Throws [RouteFailure] when the network can't be joined. */
    fun join(server: ServerInfo): Route
}

/**
 * From Bluetooth to Wi-Fi. Nobody can know beforehand whether a head unit wants its Wi-Fi Direct group or its own network,
 * so both are offered one after the other, the one that worked last time first. Without a PIN only that one is tried:
 * a head unit that stays silent then no longer knows the phone.
 */
internal class Handoff(
    private val radio: CarRadio,
    private val wifi: CarWifi,
    private val name: ClientName,
    /** The address for the head unit's own network: [ClientInfo.inventedMac], the same one each time. */
    private val inventedMac: String,
    private val known: NetworkMode?,
    /** May wait for the driver, who reads the PIN from the car screen. */
    private val grant: () -> Grant?,
    private val step: (Step) -> Unit = {},
    private val note: (String) -> Unit = {},
    private val answered: (NetworkMode) -> Unit = {},
) {
    fun route(): Route {
        step(Step.BLUETOOTH)
        try { radio.open() } catch (first: RouteFailure) {
            if (first.end == End.CANCELLED) throw first
            note("Bluetooth: second try")
            radio.hangUp()
            radio.open()
        }
        val approved = grant() ?: throw RouteFailure(End.DENIED, "no PIN")
        return approved.use(::meet)
    }

    private fun meet(approved: Grant): Route {
        val pin = approved.pin.takeIf { it.isNotEmpty() }?.let { String(it, Charsets.US_ASCII) }
        val quick = pin == null
        val order = (listOfNotNull(known) + NetworkMode.entries).distinct().let { if (quick && known != null) it.take(1) else it }
        var refused = false
        var failure: RouteFailure? = null
        for (mode in order) {
            val message = message(mode, pin) ?: continue
            step(Step.BLUETOOTH)
            val answer = try { radio.open(); radio.introduce(message) } finally { message.fill(0) }
            when (answer) {
                is Answer.Silent -> note("$mode: no answer")
                is Answer.Refused -> { refused = true; note("$mode: refused with ${answer.status}") }
                is Answer.Server -> {
                    val offered = answer.info.mode
                    note("$mode: the head unit offers $offered")
                    answered(offered)
                    step(Step.NETWORK)
                    // Android's Wi-Fi Direct and a second connection share the radio; the head unit no longer needs it then.
                    if (offered == NetworkMode.P2P) radio.hangUp()
                    try { return wifi.join(answer.info) } catch (e: RouteFailure) {
                        if (e.end == End.CANCELLED) throw e
                        note("$offered: ${e.message}")
                        failure = e
                    }
                }
            }
        }
        failure?.let { throw it }
        step(Step.BLUETOOTH)
        throw when {
            quick -> RouteFailure(End.PAIR_AGAIN_REQUIRED, "the head unit doesn't know the phone")
            refused -> RouteFailure(End.REJECTED, "the head unit refused the message")
            else -> RouteFailure(End.TIMEOUT, "the head unit didn't answer")
        }
    }

    private fun message(mode: NetworkMode, pin: String?): ByteArray? {
        val mac = when (mode) {
            NetworkMode.P2P -> wifi.directAddress() ?: run { note("$mode: not available on the phone"); return null }
            NetworkMode.ACCESS_POINT -> inventedMac
        }
        return ClientInfo(name, pin, mac, wifi.supports5Ghz, mode, wifi.channel).encode()
    }
}
