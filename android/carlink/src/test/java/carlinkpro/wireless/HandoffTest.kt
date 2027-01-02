package carlinkpro.wireless

import carlinkpro.End
import carlinkpro.Grant
import carlinkpro.Route
import carlinkpro.RouteFailure
import carlinkpro.Step
import java.net.Inet4Address
import java.net.InetAddress
import org.aionlink.iccoa.ClientName
import org.aionlink.iccoa.NetworkMode
import org.aionlink.iccoa.ServerInfo
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HandoffTest {
    private val car = InetAddress.getByName("192.168.43.1") as Inet4Address
    private val events = mutableListOf<String>()
    private val notes = mutableListOf<String>()
    private val answered = mutableListOf<NetworkMode>()
    private val steps = mutableListOf<Step>()
    private val asked = mutableListOf<JSONObject>()
    private var openFailures = 0
    private var direct: String? = "02:11:22:33:44:66"
    private var joinFailure: RouteFailure? = null
    private var reply: (Int) -> Answer = { Answer.Silent }

    private fun info(mode: NetworkMode) = Answer.Server(ServerInfo.parse(JSONObject().put("type", mode.wireValue).put("ssid", "DIRECT-ab-car")
        .put("psk", "secret-password").put("mac", "02:11:22:33:44:77").put("freq", 5180).toString().toByteArray()))

    private val radio = object : CarRadio {
        private var open = false
        override fun open() {
            if (open) return
            events += "open"
            if (openFailures-- > 0) throw RouteFailure(End.LOST, "133")
            open = true
        }
        override fun introduce(message: ByteArray): Answer {
            val json = JSONObject(String(message))
            asked += json
            return reply(json.getInt("type"))
        }
        override fun hangUp() { events += "hang up"; open = false }
        override fun close() = hangUp()
    }
    private val wifi = object : CarWifi {
        override val supports5Ghz = true
        override val channel = 36
        override fun directAddress() = direct
        override fun join(server: ServerInfo): Route {
            events += "join ${server.mode}"
            joinFailure?.let { joinFailure = null; throw it }
            return Route(car)
        }
        override fun close() {}
    }
    private fun handoff(known: NetworkMode? = null, pin: String? = "123456") = Handoff(radio, wifi, ClientName("a1b2c3", "phone", "maker"),
        "02:aa:bb:cc:dd:ee", known, { Grant(pin.orEmpty().toByteArray(), "id".toByteArray(), "phone") }, steps::add, notes::add, answered::add)
    private fun end(handoff: Handoff) = assertThrows(RouteFailure::class.java) { handoff.route() }.end
    private val types get() = asked.map { it.getInt("type") }

    @Test fun wifiDirectComesFirstAsItNeedsNoQuestion() {
        reply = { info(NetworkMode.P2P) }
        assertEquals(car, handoff().route().peer)
        assertEquals(listOf(1001), types)
        assertEquals("123456", asked[0].getString("pinCodeOrAuthentication"))
        assertEquals(listOf("open", "hang up", "join P2P"), events)
        assertEquals(listOf(NetworkMode.P2P), answered)
        assertEquals(listOf(Step.BLUETOOTH, Step.BLUETOOTH, Step.NETWORK), steps)
    }
    @Test fun aSilentCarIsAskedForItsOwnNetwork() {
        reply = { if (it == 1002) info(NetworkMode.ACCESS_POINT) else Answer.Silent }
        handoff().route()
        assertEquals(listOf(1001, 1002), types)
        assertEquals("02:aa:bb:cc:dd:ee", asked[1].getString("mac"))
        assertEquals("Bluetooth stays open beside the car's own network", listOf("open", "join ACCESS_POINT"), events)
    }
    @Test fun whatWorkedLastTimeComesFirst() {
        reply = { if (it == 1002) info(NetworkMode.ACCESS_POINT) else Answer.Silent }
        handoff(NetworkMode.ACCESS_POINT).route()
        assertEquals(listOf(1002), types)
    }
    @Test fun theCarDecidesHowItIsReached() {
        reply = { info(NetworkMode.ACCESS_POINT) }
        handoff().route()
        assertEquals(listOf("open", "join ACCESS_POINT"), events)
        assertEquals(listOf(NetworkMode.ACCESS_POINT), answered)
    }
    @Test fun withoutWifiDirectOnlyTheCarsNetworkIsLeft() {
        direct = null
        reply = { info(NetworkMode.ACCESS_POINT) }
        handoff().route()
        assertEquals(listOf(1002), types)
    }
    @Test fun aNetworkThatFailsLeavesTheOtherWay() {
        joinFailure = RouteFailure(End.TIMEOUT, "no group")
        reply = { type -> info(NetworkMode.entries.first { it.wireValue == type }) }
        handoff().route()
        assertEquals(listOf("open", "hang up", "join P2P", "open", "join ACCESS_POINT"), events)
    }
    @Test fun aNetworkThatFailsIsTheReasonWhenNothingElseWorks() {
        joinFailure = RouteFailure(End.LOST, "no network")
        reply = { if (it == 1001) info(NetworkMode.P2P) else Answer.Silent }
        assertEquals(End.LOST, end(handoff()))
        assertEquals(Step.NETWORK, steps.last { it != Step.BLUETOOTH })
    }
    @Test fun aKnownPhoneAsksOnceAndWithoutAPin() {
        assertEquals(End.PAIR_AGAIN_REQUIRED, end(handoff(NetworkMode.ACCESS_POINT, pin = null)))
        assertEquals(listOf(1002), types)
        assertFalse(asked[0].has("pinCodeOrAuthentication"))
        assertEquals(Step.BLUETOOTH, steps.last())
    }
    @Test fun aRefusedMessageIsNotCalledSilence() {
        reply = { Answer.Refused(3) }
        assertEquals(End.REJECTED, end(handoff()))
        asked.clear()
        reply = { Answer.Silent }
        assertEquals(End.TIMEOUT, end(handoff()))
        assertEquals(listOf(1001, 1002), types)
    }
    @Test fun bluetoothIsTriedTwice() {
        openFailures = 1
        reply = { info(NetworkMode.P2P) }
        handoff().route()
        assertEquals(listOf("open", "hang up", "open"), events.take(3))
        openFailures = 2
        assertEquals(End.LOST, end(handoff()))
    }
    @Test fun withoutAnApprovalNothingIsSent() {
        val none = Handoff(radio, wifi, ClientName("a1b2c3", "phone", "maker"), "02:aa:bb:cc:dd:ee", null, { null })
        assertEquals(End.DENIED, end(none))
        assertTrue(asked.isEmpty())
    }
    @Test fun endingIsNotTriedAgain() {
        joinFailure = RouteFailure(End.CANCELLED, "ended")
        reply = { info(NetworkMode.P2P) }
        assertEquals(End.CANCELLED, end(handoff()))
        assertEquals(listOf(1001), types)
    }
    @Test fun theLogNamesNeitherPinNorPasswordNorNetwork() {
        reply = { if (it == 1002) info(NetworkMode.ACCESS_POINT) else Answer.Refused(3) }
        handoff().route()
        assertTrue(notes.isNotEmpty())
        for (secret in listOf("123456", "secret-password", "DIRECT-ab-car")) assertTrue(notes.none { secret in it })
    }
}
