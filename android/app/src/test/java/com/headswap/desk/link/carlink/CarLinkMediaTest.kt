package com.headswap.desk.link.carlink

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CarLinkMediaTest {
    private fun nal(type: Int, size: Int, long: Boolean = true) =
        (if (long) byteArrayOf(0, 0, 0, 1) else byteArrayOf(0, 0, 1)) + byteArrayOf(type.toByte()) + ByteArray(size) { 9 }

    @Test fun configurationIsSeparatedFromAGluedKeyFrame() {
        val config = nal(0x67, 12) + nal(0x68, 3)
        val picture = nal(0x65, 40)
        val parts = CarLinkH264.split(config + picture)
        assertArrayEquals(config, parts.config)
        assertArrayEquals(picture, parts.frame)
    }

    @Test fun shortStartCodesAndMultipleSlicesStayTogether() {
        val config = nal(0x27, 5, long = false) + nal(0x28, 2, long = false)
        val picture = nal(0x65, 10, long = false) + nal(0x65, 10)
        val parts = CarLinkH264.split(config + picture)
        assertArrayEquals(config, parts.config)
        assertArrayEquals(picture, parts.frame)
    }

    @Test fun ordinaryFramesAndBareConfigurationAreNotChanged() {
        val frame = nal(0x41, 30)
        assertEquals(0, CarLinkH264.split(frame).config.size)
        assertArrayEquals(frame, CarLinkH264.split(frame).frame)
        val config = nal(0x67, 12) + nal(0x68, 3)
        assertArrayEquals(config, CarLinkH264.split(config).config)
        assertEquals(0, CarLinkH264.split(config).frame.size)
    }

    @Test fun malformedDataIsNeverDropped() {
        for (data in listOf(ByteArray(0), byteArrayOf(0, 0, 0, 1), byteArrayOf(1, 2, 3))) {
            val parts = CarLinkH264.split(data)
            assertArrayEquals(data, parts.config + parts.frame)
        }
    }

    @Test fun adtsHeaderDescribes48kStereoAacAndItsLength() {
        val header = adtsHeader(384).map { it.toInt() and 0xFF }
        assertEquals(0xFFF, (header[0] shl 4) or (header[1] shr 4))
        assertEquals("no CRC", 1, header[1] and 1)
        assertEquals("AAC-LC", 1, header[2] shr 6)
        assertEquals("48 kHz", 3, (header[2] shr 2) and 0xF)
        assertEquals("stereo", 2, ((header[2] and 1) shl 2) or (header[3] shr 6))
        assertEquals(384 + 7, ((header[3] and 3) shl 11) or (header[4] shl 3) or (header[5] shr 5))
        assertThrows(IllegalArgumentException::class.java) { adtsHeader(8190) }
    }
}
