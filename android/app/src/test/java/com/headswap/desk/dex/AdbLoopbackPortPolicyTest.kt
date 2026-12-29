package com.headswap.desk.dex

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test(timeout = 3_000) fun returnsTheFirstAnswerWhileOtherPortsAreStillWaiting() {
        val otherPorts = CountDownLatch(1)
        try {
            val found = AdbLoopbackPortScan.findPort(30_000..30_031, 2_000, { true }) { port ->
                if (port == 30_002) true else {
                    otherPorts.await()
                    false
                }
            }
            assertEquals(30_002, found)
        } finally {
            otherPorts.countDown()
        }
    }

    @Test(timeout = 3_000) fun scanDeadlineBoundsAListenerThatDoesNotAnswer() {
        val unanswered = CountDownLatch(1)
        try {
            assertNull(AdbLoopbackPortScan.findPort(30_000..30_000, 100, { true }) {
                unanswered.await()
                true
            })
        } finally {
            unanswered.countDown()
        }
    }

    @Test fun cancelledScanOpensNoSockets() {
        assertNull(AdbLoopbackPortScan.findPort(30_000..30_010, 100, { false }) {
            error("A cancelled scan must not probe")
        })
    }
}
