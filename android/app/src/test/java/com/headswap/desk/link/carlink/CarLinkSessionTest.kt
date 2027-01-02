package com.headswap.desk.link.carlink

import carlinkpro.sdk.Audio
import carlinkpro.sdk.Event
import carlinkpro.sdk.Mode
import carlinkpro.sdk.Phase
import carlinkpro.sdk.Reason
import carlinkpro.sdk.Routes
import com.headswap.desk.aa.AaBridgeCore
import com.headswap.desk.aa.CarlifeAudio
import com.headswap.desk.diag.ConnectionRecord
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarLinkSessionTest {
    private sealed class Sent {
        class Config(val bytes: ByteArray) : Sent()
        class Video(val bytes: ByteArray, val key: Boolean) : Sent()
        class Sound(val bytes: ByteArray) : Sent()
    }

    private class Port(override val width: Int = 1280, override val height: Int = 720,
        override val audio: Audio = Audio.PCM16_LE) : CarLinkPort {
        override val fps = 30
        override val bitrate = 5_000_000
        @Volatile override var active = true
        val sent = LinkedBlockingQueue<Sent>()
        override fun configure(annexB: ByteArray) = sent.add(Sent.Config(annexB))
        override fun video(annexB: ByteArray, ptsUs: Long, key: Boolean) = sent.add(Sent.Video(annexB, key))
        override fun audio(packet: ByteArray, ptsUs: Long) = sent.add(Sent.Sound(packet))
        fun next(): Sent = checkNotNull(sent.poll(5, TimeUnit.SECONDS)) { "nothing was sent" }
    }

    /**
     * The library's own side of a test session: connected, but still waiting for the pairing decision. It publishes no
     * stream and doesn't end the session until the test is over.
     */
    private val undecided = CountDownLatch(1)
    private val silent = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    private val core = AaBridgeCore(log = { _, _ -> })
    private val closed = LinkedBlockingQueue<String>()
    private val lost = LinkedBlockingQueue<Boolean>()
    private val picture = CountDownLatch(1)

    private fun session(port: Int = silent.localPort, clock: () -> Long = { System.nanoTime() / 1_000_000 }) =
        CarLinkSession(CarLinkKind.USB, "test",
        Routes({ undecided.await(30, TimeUnit.SECONDS); null }).endpoint(Mode.USB_ONLY) {
            java.net.Socket(InetAddress.getLoopbackAddress(), port).use { }
            carlinkpro.Route(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)) as java.net.Inet4Address)
        }, core, { 160 }, 8_000_000,
        onPicture = picture::countDown, drawPlaceholder = false,
        onDesktopOutputLost = { _, hadPicture -> lost.add(hadPicture) }, clockMs = clock, onClosed = closed::add)

    @After fun release() {
        undecided.countDown()
        silent.close()
    }

    @Test fun aRefusedPairingEndsTheSessionWithoutBeingALoss() {
        undecided.countDown()
        val session = session()
        session.start()
        assertEquals(CarLinkText.end(Reason.DENIED), closed.poll(10, TimeUnit.SECONDS))
        assertEquals(CarLinkEnd(Reason.DENIED, CarLinkText.end(Reason.DENIED), steady = false), session.end)
        assertEquals("DENIED", session.connectionRecord?.endReason)
        assertEquals(false, session.connectionRecord?.lost)
        assertNull(lost.poll())
    }

    private fun nal(type: Int, size: Int) = byteArrayOf(0, 0, 0, 1, type.toByte()) + ByteArray(size) { 7 }
    private val config = nal(0x67, 8) + nal(0x68, 4)
    private val key = nal(0x65, 50)
    private val delta = nal(0x41, 20)

    @Test fun desktopFramesReachTheHeadUnitWithTheirConfigurationOnce() {
        val session = session()
        val port = Port()
        try {
            session.start()
            assertFalse("nothing is accepted before the head unit agreed to a stream", session.sendVideo(config + key))
            session.begin(port)
            assertTrue(session.outputConnected)
            assertTrue(session.sendVideoTakeoverAt(config + key, 1_000))
            assertTrue(session.sendVideoAt(delta, 2_000))
            assertTrue(session.sendVideoAt(config + key, 3_000))
            assertArrayEquals(config, (port.next() as Sent.Config).bytes)
            (port.next() as Sent.Video).let { assertTrue(it.key); assertArrayEquals(key, it.bytes) }
            (port.next() as Sent.Video).let { assertFalse(it.key); assertArrayEquals(delta, it.bytes) }
            (port.next() as Sent.Video).let { assertTrue(it.key); assertArrayEquals(key, it.bytes) }
            assertTrue(picture.await(5, TimeUnit.SECONDS))
        } finally { session.close("test finished") }
        assertEquals("test finished", closed.poll(5, TimeUnit.SECONDS))
        assertFalse(session.outputConnected)
        assertFalse(session.sendVideo(key))
        assertNull("the user's own stop is not a loss", lost.poll())
        assertNull("and nothing to answer with a new attempt", session.end)
    }

    @Test fun placeholderFramesStopOnceTheDesktopTookOver() {
        val session = session()
        val port = Port()
        try {
            session.start()
            session.begin(port)
            session.onConfig(config)
            session.onFrame(delta, key = false)
            session.onFrame(key, key = true)
            assertArrayEquals(config, (port.next() as Sent.Config).bytes)
            assertTrue("a key frame starts the placeholder", (port.next() as Sent.Video).key)
            assertTrue(session.sendVideoTakeover(config + key))
            assertTrue((port.next() as Sent.Video).key)
            session.onFrame(key, key = true)
            assertTrue(session.sendVideo(delta))
            assertFalse("no late placeholder frame in between", (port.next() as Sent.Video).key)
        } finally { session.close("test finished") }
    }

    @Test fun thePlaceholderIsRecordedAsWaitingForTheDesktop() {
        val session = session()
        try {
            session.start()
            session.begin(Port())
            session.onConfig(config)
            session.onFrame(key, key = true)
            assertTrue(picture.await(5, TimeUnit.SECONDS))
            assertFalse(session.hasFreshDesktopVideo())
            session.onEvent(Event(Phase.CLOSED, 1, 0L, Reason.LOST))
            val record = checkNotNull(session.connectionRecord)
            assertEquals(ConnectionRecord.Protocol.CARLINK, record.protocol)
            assertEquals(ConnectionRecord.Stage.WAITING_FOR_DESKTOP, record.stage)
            assertEquals("LOST", record.endReason)
            assertFalse(record.picture)
            assertEquals(false, session.end?.steady)
        } finally { session.close("test finished") }
    }

    @Test fun aLateFirstDesktopFrameDoesNotRenewRetries() {
        val now = AtomicLong(100)
        val session = session(clock = now::get)
        try {
            session.start()
            session.begin(Port())
            now.addAndGet(31_000)
            assertTrue(session.sendVideoTakeover(config + key))
            assertTrue(picture.await(5, TimeUnit.SECONDS))
            assertTrue(session.hasFreshDesktopVideo())
            session.onEvent(Event(Phase.CLOSED, 1, 31_000L, Reason.TIMEOUT))
            assertEquals(false, session.end?.steady)
            assertEquals(ConnectionRecord.Stage.STREAMING, session.connectionRecord?.stage)
            assertEquals(true, session.connectionRecord?.picture)
        } finally { session.close("test finished") }
    }

    @Test fun onlyMediaSoundIsSentAndOnlyWhenTheHeadUnitTakesSound() {
        val pcm = ByteArray(1920)
        val session = session()
        val port = Port()
        try {
            session.start()
            session.begin(port)
            assertTrue(session.acceptsAudio)
            assertTrue(session.sendAudioAt(CarlifeAudio.CH_MEDIA, CarlifeAudio.MEDIA_DATA, pcm, 10))
            assertEquals(1920, (port.next() as Sent.Sound).bytes.size)
            assertFalse(session.sendAudioAt(CarlifeAudio.CH_TTS, CarlifeAudio.TTS_DATA, pcm, 20))
        } finally { session.close("test finished") }

        val mute = session()
        try {
            mute.start()
            mute.begin(Port(audio = Audio.NONE))
            assertFalse(mute.acceptsAudio)
            assertFalse(mute.canCaptureDesktopAudio())
            assertFalse(mute.sendAudioAt(CarlifeAudio.CH_MEDIA, CarlifeAudio.MEDIA_DATA, pcm, 10))
        } finally { mute.close("test finished") }
    }

    @Test fun aPictureSizeTheDesktopCannotShowEndsTheConnection() {
        val session = session()
        session.start()
        session.begin(Port(width = 100, height = 60))
        val reason = closed.poll(5, TimeUnit.SECONDS)
        assertNotNull(reason)
        assertTrue(reason!!, reason.contains("100 × 60"))
        assertEquals("trying again would only repeat it", Reason.INVALID, session.end?.reason)
        assertFalse(session.outputConnected)
    }

    @Test fun anUnreachableHeadUnitIsReportedAsALossExactlyOnce() {
        val port = silent.localPort
        silent.close()
        val session = session(port)
        session.start()
        assertEquals(CarLinkText.end(Reason.LOST), closed.poll(10, TimeUnit.SECONDS))
        assertEquals(Reason.LOST, session.end?.reason)
        assertEquals(false, lost.poll(5, TimeUnit.SECONDS))
        assertNull(closed.poll(200, TimeUnit.MILLISECONDS))
    }
}
