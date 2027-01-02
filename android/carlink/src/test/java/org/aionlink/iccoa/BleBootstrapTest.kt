package org.aionlink.iccoa

import java.util.Random
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BleBootstrapTest {
    private val name = ClientName("A1B2C3", "Test \"model\"", "Maker")
    private val mac = "02:11:22:33:44:66"
    private fun direct() = JSONObject().put("ssid", "DIRECT-ab-test").put("psk", "test-private-marker")
        .put("mac", mac).put("freq", 5180).put("port", "57209").put("type", 1001)
    private fun own() = JSONObject().put("ssid", "test-car").put("psk", "test-private-marker").put("mac", "").put("type", 1002)
    private fun parse(json: JSONObject) = ServerInfo.parse(json.toString().toByteArray())
    private fun fault(bytes: ByteArray): ServerInfoFault {
        val error = assertThrows(ServerInfoException::class.java) { ServerInfo.parse(bytes) }
        assertFalse(error.message!!.contains("test-private-marker"))
        return error.fault
    }
    private fun keys(json: JSONObject) = json.keys().asSequence().toSet()

    @Test fun thePhoneIntroducesItselfUnderItsOwnName() {
        val client = ClientInfo(name, "123456", mac, true, NetworkMode.P2P)
        val json = JSONObject(String(client.encode()))
        assertEquals(setOf("id", "model", "name", "pinCodeOrAuthentication", "band", "mac", "type"), keys(json))
        assertEquals("NewEra", json.getString("name"))
        assertEquals("Test \"model\"", json.getString("model"))
        assertEquals("123456", json.getString("pinCodeOrAuthentication"))
        assertEquals(1, json.getInt("band")); assertEquals(1001, json.getInt("type"))
        assertFalse(client.toString().contains("123456"))
    }
    @Test fun theCarsOwnNetworkIsAskedForWithTheFieldsSeenInCars() {
        val json = JSONObject(String(ClientInfo(name, "123456", mac, false, NetworkMode.ACCESS_POINT, 36).encode()))
        assertEquals(setOf("id", "model", "name", "pinCodeOrAuthentication", "band", "mac", "type", "manufactures", "channel"), keys(json))
        assertEquals("Maker", json.getString("manufactures"))
        assertEquals(36, json.getInt("channel")); assertEquals(1002, json.getInt("type")); assertEquals(0, json.getInt("band"))
    }
    @Test fun aKnownPhoneSendsNoPin() {
        val json = JSONObject(String(ClientInfo(name, null, mac, true, NetworkMode.ACCESS_POINT).encode()))
        assertFalse(json.has("pinCodeOrAuthentication"))
    }
    @Test fun badInputNeverReachesTheCar() {
        for (bad in listOf<() -> Any>({ ClientName("short", "phone", "") }, { ClientName("A1B2C3", " ", "") },
            { ClientInfo(name, "12345", mac, true, NetworkMode.P2P) }, { ClientInfo(name, "123456", "ff:ff:ff:ff:ff:ff", true, NetworkMode.P2P) }))
            assertThrows(IllegalArgumentException::class.java) { bad() }
    }
    @Test fun androidsPlaceholderIsNoAddressButMayBeNamed() {
        listOf(ClientInfo.HIDDEN_MAC, "00:00:00:00:00:00", "ff:ff:ff:ff:ff:ff", "invalid").forEach { assertFalse(validUnicastMac(it)) }
        assertEquals(ClientInfo.HIDDEN_MAC, JSONObject(String(ClientInfo(name, null, ClientInfo.HIDDEN_MAC, true, NetworkMode.P2P).encode())).getString("mac"))
    }
    @Test fun anInventedAddressBelongsToNoDevice() {
        val random = Random(1)
        repeat(200) {
            val address = ClientInfo.inventedMac(random)
            assertTrue(address, validUnicastMac(address))
            assertEquals(address, 2, address.substring(0, 2).toInt(16) and 3)
        }
    }
    @Test fun channelsFollowTheFrequency() {
        val known = mapOf(2412 to 1, 2437 to 6, 2472 to 13, 2484 to 14, 5180 to 36, 5745 to 149, 5825 to 165, 0 to 1, 5955 to 1)
        known.forEach { (frequency, channel) -> assertEquals("$frequency", channel, ClientInfo.channel(frequency)) }
    }

    @Test fun aWifiDirectAnswerIsReadButNeverPrinted() {
        val info = parse(direct())
        assertEquals(NetworkMode.P2P, info.mode); assertEquals(5180, info.frequency); assertEquals(mac, info.mac)
        assertEquals("DIRECT-ab-test", info.ssid)
        assertFalse(info.toString().contains("test-private-marker"))
        assertEquals("without a type", NetworkMode.P2P, parse(direct().apply { remove("type") }).mode)
        assertNull("the car's Android hides its address too", parse(direct().put("mac", ClientInfo.HIDDEN_MAC)).mac)
    }
    @Test fun theCarsOwnNetworkNeedsNeitherAddressNorFrequency() {
        val info = parse(own())
        assertEquals(NetworkMode.ACCESS_POINT, info.mode); assertNull(info.mac)
        assertEquals(mac, parse(own().put("mac", mac).put("freq", 0)).mac)
        assertNull(parse(own().put("mac", "unknown")).mac)
    }
    @Test fun thePortInTheAnswerDoesNotMatter() {
        listOf("", "0", "65536", "57209,57219", true, 57209.5).forEach { assertNotNull(parse(direct().put("port", it))) }
        assertNotNull(parse(direct().apply { remove("port") }))
    }
    @Test fun eachFaultHasANameAndNoneShowsThePassword() {
        listOf(Triple("ssid", "", ServerInfoFault.SSID), Triple("ssid", "unrelated", ServerInfoFault.SSID),
            Triple("psk", "short", ServerInfoFault.PSK), Triple("mac", "01:11:22:33:44:55", ServerInfoFault.MAC),
            Triple("freq", -1, ServerInfoFault.FREQUENCY), Triple("freq", 0, ServerInfoFault.FREQUENCY),
            Triple("type", 9999, ServerInfoFault.MODE)).forEach { (key, value, expected) ->
            assertEquals(key, expected, fault(direct().put(key, value).toString().toByteArray()))
        }
        assertEquals(ServerInfoFault.REQUIRED_FIELDS, fault(direct().apply { remove("psk") }.toString().toByteArray()))
        assertEquals(ServerInfoFault.SIZE, fault(ByteArray(4097)))
        assertEquals(ServerInfoFault.UTF8, fault(byteArrayOf(0xc3.toByte(), 0x28)))
        assertEquals(ServerInfoFault.JSON, fault("not JSON".toByteArray()))
    }

    @Test fun anAnswerInPartsIsPutTogether() {
        val buffer = ServerInfoBuffer()
        val whole = own().toString().toByteArray()
        whole.toList().chunked(20).dropLast(1).forEach { assertNull(buffer.add(it.toByteArray())) }
        assertArrayEquals(whole, buffer.add(whole.toList().chunked(20).last().toByteArray()))
        assertArrayEquals("nothing is left of the first", whole, buffer.add(whole))
    }
    @Test fun aNewAnswerReplacesAnUnfinishedOne() {
        val buffer = ServerInfoBuffer()
        assertNull(buffer.add("{\"ssid\":\"lost".toByteArray()))
        val whole = own().toString().toByteArray()
        assertNull(buffer.add(whole.copyOf(30)))
        assertArrayEquals(whole, buffer.add(whole.copyOfRange(30, whole.size)))
    }
    @Test fun anEndlessAnswerIsRefused() {
        val buffer = ServerInfoBuffer()
        assertThrows(ServerInfoException::class.java) { repeat(300) { buffer.add(ByteArray(20) { 'a'.code.toByte() }) } }
    }
    @Test fun aHeadUnitIsKnownByItsServicesOrItsName() {
        assertTrue(AdvertisementEvidence.matches(null, listOf(AdvertisementEvidence.ADVERTISED_SERVICE.uppercase())))
        assertTrue(AdvertisementEvidence.matches(null, listOf(AdvertisementEvidence.GATT_SERVICE)))
        assertTrue(AdvertisementEvidence.matches("My CarLink 12", emptyList()))
        assertFalse(AdvertisementEvidence.matches("Headphones", listOf("0000110b-0000-1000-8000-00805f9b34fb")))
        assertNull(AdvertisementEvidence.token(ByteArray(16))); assertNull(AdvertisementEvidence.token(ByteArray(15) { 1 }))
        assertEquals("01".repeat(16), AdvertisementEvidence.token(ByteArray(16) { 1 }))
    }
}
