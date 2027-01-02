// SPDX-License-Identifier: GPL-3.0-or-later
package carlinkpro.wireless

import java.net.Inet4Address
import java.net.InetAddress

/** Where the head unit is, and from which address the phone reaches it. Both are only accepted when nothing contradicts them. */
internal object Addresses {
    private fun number(address: Inet4Address) = address.address.fold(0L) { sum, byte -> (sum shl 8) or (byte.toLong() and 255) }
    private fun mask(prefix: Int) = (0xffffffffL shl (32 - prefix)) and 0xffffffffL

    private fun host(address: Inet4Address) =
        !address.isAnyLocalAddress && !address.isLoopbackAddress && (address.address[0].toInt() and 255) in 1..223

    /**
     * The gateway Android got over DHCP when a network without internet has no route to it. [dhcpAddress] and [dhcpGateway]
     * come from `DhcpInfo`, lowest byte first, and may still belong to another network: they count only if they fit [local].
     */
    fun gateway(local: Inet4Address, prefix: Int, dhcpAddress: Int, dhcpGateway: Int): Inet4Address? {
        fun address(value: Int) = ByteArray(4) { (value ushr (it * 8)).toByte() }
        if (prefix !in 1..31 || !local.address.contentEquals(address(dhcpAddress))) return null
        val peer = InetAddress.getByAddress(address(dhcpGateway)) as Inet4Address
        if (!host(peer) || peer == local) return null
        val mask = mask(prefix)
        val gateway = number(peer)
        if (number(local) and mask != gateway and mask) return null
        if (prefix < 31 && (gateway and mask == gateway || gateway or mask == 0xffffffffL)) return null // network or broadcast
        return peer
    }

    /** The phone's own address in the subnet of [owner], if there is exactly one. */
    fun source(owner: InetAddress, candidates: List<Pair<InetAddress, Int>>): Inet4Address? {
        if (owner !is Inet4Address || !host(owner)) return null
        return candidates.mapNotNull { (address, prefix) ->
            (address as? Inet4Address)?.takeIf {
                host(it) && it != owner && prefix in 16..30 && number(it) and mask(prefix) == number(owner) and mask(prefix)
            }
        }.distinct().singleOrNull()
    }
}
