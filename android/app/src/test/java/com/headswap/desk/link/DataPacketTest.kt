package com.headswap.desk.link

import carlife.phone.protocol.Wire
import carlife.phone.video.AnnexB
import com.headswap.desk.Msg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Counting a written packet in place has to give what the copying parser gives. */
class DataPacketTest {
    private fun nal(type: Int, size: Int, random: Random, long: Boolean): ByteArray {
        val start = if (long) byteArrayOf(0, 0, 0, 1) else byteArrayOf(0, 0, 1)
        // An encoder never leaves a start code inside a unit; zeros and ones alone may be anywhere
        val body = ByteArray(size) { i -> if (i % 3 == 2) (2 + random.nextInt(250)).toByte() else random.nextInt(3).toByte() }
        return start + byteArrayOf((0x60 or type).toByte()) + body
    }

    @Test
    fun headerAndKeyFrameMatchTheParserForRandomPictures() {
        val random = Random(7)
        repeat(2_000) { n ->
            val units = buildList {
                if (random.nextInt(3) == 0) { add(7); add(8) }
                if (random.nextInt(3) == 0) add(6)
                val slice = if (random.nextInt(4) == 0) 5 else 1
                repeat(1 + random.nextInt(3)) { add(slice) }
            }
            val data = units.map { nal(it, random.nextInt(400), random, random.nextBoolean()) }.fold(ByteArray(0), ByteArray::plus)
            val packet = Wire.dataInner(Msg.VIDEO_DATA, random.nextInt(), data)
            val parsed = Wire.parseData(packet)!!
            assertEquals(parsed.type, DataPacket.type(packet))
            assertEquals(parsed.declaredLength, DataPacket.declaredLength(packet))
            assertEquals(parsed.data.size, DataPacket.dataSize(packet))
            assertEquals("picture $n of $units", 5 in AnnexB.nalTypes(parsed.data), DataPacket.isKeyFrame(packet))
            assertEquals("picture $n of $units", 5 in AnnexB.nalTypes(data), AnnexB.isKeyFrame(data))
        }
    }

    /** `00 00 01 65` is the length 357 and also the start of a key frame. */
    @Test
    fun aHeaderThatLooksLikeAStartCodeIsNotAPicture() {
        val packet = Wire.dataInner(Msg.VIDEO_DATA, 0x00000165, ByteArray(357) { if (it < 4) byteArrayOf(0, 0, 1, 0x41)[it] else 9 })
        assertEquals(357, DataPacket.dataSize(packet))
        assertFalse(DataPacket.isKeyFrame(packet))
        assertTrue("scanned whole, it would be one", AnnexB.isKeyFrame(packet))
    }

    @Test
    fun emptyCutAndWronglyDeclaredPackets() {
        val beat = Wire.dataInner(Msg.VIDEO_HEARTBEAT, 1, null)
        assertEquals(0, DataPacket.dataSize(beat))
        assertFalse(DataPacket.isKeyFrame(beat))
        val key = Wire.dataInner(Msg.VIDEO_DATA, 1, byteArrayOf(0, 0, 0, 1, 0x65, 1, 2, 3))
        for (length in intArrayOf(-1, 0, 3, 5, 8, 900)) {
            val packet = key.copyOf().also { Wire.putU32(it, 0, length) }
            val parsed = Wire.parseData(packet)!!
            assertEquals("declared $length", parsed.data.size, DataPacket.dataSize(packet))
            assertEquals("declared $length", 5 in AnnexB.nalTypes(parsed.data), DataPacket.isKeyFrame(packet))
        }
    }
}
