package org.aionlink.iccoa

import java.nio.ByteBuffer
import java.nio.ByteOrder

object UsbAccessoryIdentity {
    fun isObservedIccoa(manufacturer: String?, model: String?, version: String?) =
        manufacturer == "ICCOA" && model == "CarLink" && version == "1.0.0"
}

/** Experimental startup bytes inferred from static client code, not a captured AION exchange. */
object UsbChannelStartup {
    fun request(port: Int): Pair<ByteArray, ByteArray> {
        require(port == 7236 || port == 4321) { "Only observed startup ports are supported" }
        val header = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putInt(1).putInt(10).array()
        val body = ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN).putInt(port).putInt(-1).put(1).put(2).array()
        return header to body
    }
}
