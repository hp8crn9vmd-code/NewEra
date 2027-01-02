package carlinkpro.wireless

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class AddressesTest {
    private fun ip(text: String) = InetAddress.getByName(text) as Inet4Address
    /** As Android's DhcpInfo holds it: the first number lowest. */
    private fun dhcp(text: String) = ip(text).address.foldIndexed(0) { index, sum, byte -> sum or ((byte.toInt() and 255) shl (8 * index)) }

    @Test fun theGatewayOfThisNetworkIsTaken() {
        assertEquals(ip("192.168.43.1"), Addresses.gateway(ip("192.168.43.20"), 24, dhcp("192.168.43.20"), dhcp("192.168.43.1")))
        assertEquals(ip("10.0.0.5"), Addresses.gateway(ip("10.0.0.4"), 31, dhcp("10.0.0.4"), dhcp("10.0.0.5")))
    }
    @Test fun whatBelongsToAnotherNetworkIsNot() {
        val local = ip("192.168.43.20")
        assertNull("another connection", Addresses.gateway(local, 24, dhcp("192.168.1.20"), dhcp("192.168.1.1")))
        for (gateway in listOf("192.168.1.1", "192.168.43.20", "192.168.43.0", "192.168.43.255", "0.0.0.0", "127.0.0.1", "224.0.0.1"))
            assertNull(gateway, Addresses.gateway(local, 24, dhcp("192.168.43.20"), dhcp(gateway)))
        assertNull(Addresses.gateway(local, 32, dhcp("192.168.43.20"), dhcp("192.168.43.1")))
    }
    @Test fun onlyAUniqueAddressInTheGroupIsTheSource() {
        val owner = ip("192.0.2.1")
        assertEquals(ip("192.0.2.4"), Addresses.source(owner, listOf(ip("192.0.2.4") to 24, ip("198.51.100.7") to 24)))
        assertNull(Addresses.source(owner, listOf(ip("198.51.100.7") to 24)))
        assertNull(Addresses.source(owner, listOf(ip("192.0.2.4") to 24, ip("192.0.2.5") to 24)))
        assertNull(Addresses.source(owner, listOf(owner to 24)))
        for (prefix in listOf(0, 8, 32)) assertNull(Addresses.source(owner, listOf(ip("192.0.2.2") to prefix)))
        assertNull(Addresses.source(ip("127.0.0.1"), listOf(ip("127.0.0.2") to 24)))
        assertNull(Addresses.source(InetAddress.getByName("::1"), listOf(ip("192.0.2.2") to 24)))
    }
}
