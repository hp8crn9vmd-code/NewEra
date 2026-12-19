package com.headswap.desk.dex

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbLoopbackPortPolicyTest {
    private fun header(command: Int, magic: Int = command.inv()) = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        .apply { putInt(0, command); putInt(20, magic) }.array()

    @Test fun acceptsAdbdReplies() {
        assertTrue(AdbLoopbackPortScan.AdbLoopbackPortPolicy.isAdbReply(header(0x534c5453))) // STLS
        assertTrue(AdbLoopbackPortScan.AdbLoopbackPortPolicy.isAdbReply(header(0x48545541))) // AUTH
    }

    @Test fun rejectsOtherServices() {
        assertFalse(AdbLoopbackPortScan.AdbLoopbackPortPolicy.isAdbReply("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray().copyOf(24)))
        assertFalse(AdbLoopbackPortScan.AdbLoopbackPortPolicy.isAdbReply(header(0x534c5453, magic = 0)))
        assertFalse(AdbLoopbackPortScan.AdbLoopbackPortPolicy.isAdbReply(ByteArray(10)))
    }
}
