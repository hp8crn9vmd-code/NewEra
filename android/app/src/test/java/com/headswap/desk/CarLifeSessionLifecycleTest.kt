package com.headswap.desk

import carlife.phone.protocol.Wire
import com.headswap.desk.aa.AaBridgeCore
import com.headswap.desk.aa.DesktopResolution
import com.headswap.desk.aa.DesktopVideoSelection
import com.headswap.desk.link.CarTransport
import com.headswap.desk.link.TransportCaps
import com.headswap.desk.link.VideoWrite
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

/** Starting and ending a CarLife session against a head unit that misbehaves. */
class CarLifeSessionLifecycleTest {
    private open class Peer : CarTransport {
        override val caps = TransportCaps.USB_AOA
        override val label = "test head unit"
        override val rxBytes = 0L
        override val queuedVideoBytes = 0L
        override val queuedVideoFrames = 0
        override val drainBytesPerSec = 0.0
        override fun queueSize(chan: Int) = 0
        val closed = AtomicBoolean()
        override fun close() { closed.set(true) }
        lateinit var sink: (Int, ByteArray) -> Unit
        override fun start(sink: (Int, ByteArray) -> Unit, onWritten: (Int, ByteArray) -> Unit, onClosed: (String) -> Unit) {
            this.sink = sink
        }
        val video = java.util.Collections.synchronizedList(ArrayList<ByteArray>())
        override fun send(chan: Int, inner: ByteArray) { if (chan == Ch.VIDEO) video += inner }
        override fun sendVideoFragment(inner: ByteArray, frame: VideoWrite, last: Boolean) {}
    }

    private fun session(peer: CarTransport, config: SessionConfig = SessionConfig(), onClosed: (String) -> Unit) =
        CarLifeSession(peer, config, AaBridgeCore(log = { _, _ -> }), onClosed = onClosed)

    @Test fun aCableThatFailsDuringStartEndsTheSessionInsteadOfCrashing() {
        val peer = object : Peer() {
            override fun start(sink: (Int, ByteArray) -> Unit, onWritten: (Int, ByteArray) -> Unit, onClosed: (String) -> Unit) =
                onClosed("read EOF (the HU disconnected)")
        }
        val reason = AtomicReference<String>()
        session(peer) { reason.set(it) }.start()   // used to throw RejectedExecutionException from the timers
        assertEquals("read EOF (the HU disconnected)", reason.get())
        assertTrue(peer.closed.get())
    }

    @Test fun closingWhileMessagesArriveAlwaysReleasesTheTransport() {
        repeat(20) {
            val peer = Peer()
            val ended = CountDownLatch(1)
            val session = session(peer) { ended.countDown() }
            session.start()
            val reading = AtomicBoolean(true)
            val running = CountDownLatch(1)
            val reader = Thread {
                var type = 0x00078000
                while (reading.get()) {
                    peer.sink(Ch.CMD, Wire.cmdInner(type++, null))   // each one is a type not seen before
                    running.countDown()
                }
            }.apply { isDaemon = true; start() }
            try {
                assertTrue(running.await(3, TimeUnit.SECONDS))
                session.close("test")
                assertTrue(peer.closed.get())
                assertEquals(0L, ended.count)
            } finally { reading.set(false); reader.join(3_000) }
        }
    }

    @Test fun aRefusedDesktopKeyFrameLeavesThePlaceholderOnTheScreen() {
        val peer = Peer()
        val session = session(peer, SessionConfig(desktopVideo = DesktopVideoSelection(DesktopResolution.DEFAULT, 0))) {}
        val key = byteArrayOf(0, 0, 0, 1, 0x65, 1, 2, 3)
        try {
            session.start()
            // The projection has not started, so the timeline refuses the desktop's frame.
            assertFalse(session.sendVideoTakeoverAt(key, System.nanoTime() / 1000))
            assertTrue(peer.video.isEmpty())
            session.onFrame(key, true)
            assertEquals("the placeholder must keep going", 1, peer.video.size)
        } finally { session.close("test finished") }
    }
}
