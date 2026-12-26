package com.headswap.desk.link

import carlife.phone.protocol.Wire
import carlife.phone.video.AnnexB

/**
 * Reads a VIDEO, MEDIA, TTS or VR packet `[length u32][time u32][type u32]` + data where it lies. [Wire.parseData]
 * copies the data out, which is right for a received message but costs a whole picture for every frame that is only
 * counted after it was written.
 */
internal object DataPacket {
    const val HEADER = 12

    fun declaredLength(packet: ByteArray): Int = Wire.u32(packet, 0)

    fun type(packet: ByteArray): Int = Wire.u32(packet, 8)

    /** The data bytes that are really there, as [Wire.parseData] would return them. */
    fun dataSize(packet: ByteArray): Int {
        val present = packet.size - HEADER
        val declared = declaredLength(packet)
        return if (declared < 0) present else minOf(declared, present)
    }

    /**
     * Whether the packet holds a key frame. All slices of a picture have the same type, so the search ends at the first
     * one. The header is skipped, not scanned: a length or a time can look like a start code.
     */
    fun isKeyFrame(packet: ByteArray): Boolean {
        val end = HEADER + dataSize(packet)
        var i = HEADER
        while (i + 3 < end) {
            if (packet[i + 2].toInt() !in 0..1) {
                i += 3
                continue
            }
            if (packet[i].toInt() == 0 && packet[i + 1].toInt() == 0 && packet[i + 2].toInt() == 1) {
                val type = packet[i + 3].toInt() and 0x1F
                if (type in AnnexB.NAL_SLICE..AnnexB.NAL_IDR) return type == AnnexB.NAL_IDR
                i += 3
                continue
            }
            i++
        }
        return false
    }
}
