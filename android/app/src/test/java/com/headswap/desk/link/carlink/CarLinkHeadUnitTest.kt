package com.headswap.desk.link.carlink

import carlinkpro.sdk.Reason
import com.headswap.desk.aa.AaBridgeCore
import com.headswap.desk.aa.CarlifeAudio
import com.headswap.desk.diag.ConnectionRecord.Stage
import com.newera.emulator.iccoa.HeadUnit
import com.newera.emulator.iccoa.Pairing
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Whole connections: NewEra's own session and its CarLink library, on a cable to the head unit of the emulator. */
class CarLinkHeadUnitTest {
    @get:Rule val folder = TemporaryFolder()

    /** What the driver sees and hears. */
    private class Screen : HeadUnit.Listener {
        val events = CopyOnWriteArrayList<String>()
        val video = CopyOnWriteArrayList<ByteArray>()
        val sound = CopyOnWriteArrayList<ByteArray>()
        override fun waiting(pin: String) { events += "waiting" }
        override fun paired(phone: String) { events += "paired" }
        override fun playing() { events += "playing" }
        override fun picture(width: Int, height: Int, fps: Int) { events += "${width}x$height" }
        override fun video(accessUnit: ByteArray, milliseconds: Long) { video += accessUnit }
        override fun aac(frame: ByteArray, rate: Int, channels: Int) = Unit
        override fun pcm(samples: ByteArray) { sound += samples }
        override fun log(message: String) { events += message }
    }

    private val screen = Screen()
    private val pairing by lazy { Pairing(File(folder.root, "pairing")) }
    private val open = mutableListOf<AutoCloseable>()
    private val closed = LinkedBlockingQueue<String>()

    @After fun release() = open.asReversed().forEach { it.close() }

    private fun plugIn(): CarLinkCable {
        val cable = CarLinkCable()
        // 48 kHz PCM: the AAC encoder belongs to Android.
        val unit = HeadUnit(cable, pairing, HeadUnit.Display(1920, 720, 160, 30, true), screen)
        thread(isDaemon = true, name = "head unit") { runCatching { unit.run() } }
        open += unit
        return cable
    }

    private fun connect(cable: CarLinkCable, pin: String = pairing.pin()): CarLinkSession {
        val session = CarLinkSession(CarLinkKind.USB, "test", cable.endpoint(pin), AaBridgeCore(log = { _, _ -> }), { 160 }, 8_000_000,
            drawPlaceholder = false, clockMs = { System.nanoTime() / 1_000_000 }, onClosed = closed::add)
        open += AutoCloseable { session.close("test finished") }
        session.start()
        return session
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 15_000_000_000
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(5)
        assertTrue("$what; the head unit saw ${screen.events}, NewEra said ${closed.toList()}", condition())
    }

    private fun hex(text: String) = text.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** A real 1280 × 720 parameter set and a picture that must arrive unchanged. */
    private val config = hex("00000001 6742c01fda014016ec0440000003004000000f03c60ca8 00000001 68ce3c80")
    private fun picture(number: Int, size: Int = 3_000) = config + hex("00000001 65") + ByteArray(size) { (number * 31 + it or 1).toByte() }
    private fun pcm(number: Int) = ByteArray(PCM) { (number + 1).toByte() }

    private fun CarLinkSession.play(number: Int) =
        sendAudioAt(CarlifeAudio.CH_MEDIA, CarlifeAudio.MEDIA_DATA, pcm(number), System.nanoTime() / 1_000)

    @Test(timeout = 60_000) fun aConnectionPairsShowsTheDesktopAndPlaysItsSound() {
        val session = connect(plugIn())
        await("the stream") { session.outputConnected }
        assertTrue(session.acceptsAudio)
        val pictures = List(20) { picture(it, 1_000 + it * 977) }
        assertTrue(session.sendVideoTakeover(pictures[0]))
        for (i in 1 until 20) { assertTrue(session.sendVideo(pictures[i])); assertTrue(session.play(i)); Thread.sleep(5) }
        // A frame that exactly fills its last packet only ends when the next one starts.
        await("picture and sound") { screen.video.size >= 19 && screen.sound.size >= 19 }
        for (i in 0 until 19) assertArrayEquals("picture $i", pictures[i], screen.video[i])
        for (i in 0 until 19) assertArrayEquals("sound $i", pcm(i + 1), screen.sound[i])
        assertTrue(session.hasFreshDesktopVideo())
        assertTrue("${screen.events}", screen.events.containsAll(listOf("paired", "playing", "1280x720")))

        // The driver leaves CarLink on the car screen: no loss, and nothing to repeat.
        open.first().close()
        assertEquals(CarLinkText.end(Reason.DISCONNECTED), closed.poll(10, TimeUnit.SECONDS))
        val record = checkNotNull(session.connectionRecord)
        assertEquals(Stage.STREAMING, record.stage)
        assertFalse(record.lost)
        assertEquals(CarLinkRetry.Next.HOLD, CarLinkRetry().next(checkNotNull(session.end)))
    }

    @Test(timeout = 60_000) fun aLostCableIsALossAndTheNextConnectionWorks() {
        val cable = plugIn()
        val first = connect(cable)
        await("the stream") { first.outputConnected }
        assertTrue(first.sendVideoTakeover(picture(1)))
        await("the desktop") { first.hasFreshDesktopVideo() }
        cable.unplug()
        assertEquals(CarLinkText.end(Reason.LOST), closed.poll(10, TimeUnit.SECONDS))
        val record = checkNotNull(first.connectionRecord)
        assertTrue(record.lost && record.picture && record.heard)
        assertEquals("LOST", record.endReason)
        assertEquals(CarLinkRetry.Next.AGAIN, CarLinkRetry().next(checkNotNull(first.end)))

        screen.video.clear()
        val second = connect(plugIn())
        await("the second stream") { second.outputConnected }
        assertTrue(second.sendVideoTakeover(picture(2)))
        assertTrue(second.sendVideo(picture(3)))
        await("the desktop again") { screen.video.isNotEmpty() }
        assertArrayEquals(picture(2), screen.video[0])
    }

    @Test(timeout = 60_000) fun aWrongPinAsksAgainAndTheRightOneConnectsOnTheSameCable() {
        val cable = plugIn()
        val wrong = connect(cable, if (pairing.pin().startsWith("0")) "99999999" else "00000000")
        assertEquals(CarLinkText.end(Reason.REJECTED), closed.poll(15, TimeUnit.SECONDS))
        assertEquals("REJECTED", wrong.connectionRecord?.endReason)
        assertFalse(wrong.connectionRecord!!.lost)
        assertEquals(CarLinkRetry.Next.PIN, CarLinkRetry().next(checkNotNull(wrong.end)))
        val right = connect(cable)
        await("the stream") { right.outputConnected }
    }

    /** Seen with the emulator: a touch for the connection before. The library then speaks of an unknown head unit. */
    @Test(timeout = 60_000) fun whatIsLeftOfAnEarlierConnectionDoesNotEndTheNewOne() {
        val cable = plugIn()
        repeat(3) { cable.leftovers += "the end of an old picture".toByteArray() }
        val session = connect(cable)
        await("the stream") { session.outputConnected }
        assertEquals(4, cable.opened)
        assertTrue(session.sendVideoTakeover(picture(1)))
        await("the desktop") { session.hasFreshDesktopVideo() }
        assertEquals(null, closed.poll())
    }

    @Test(timeout = 60_000) fun aHeadUnitThatIsReallyUnknownIsNotTriedForever() {
        val cable = plugIn()
        repeat(9) { cable.leftovers += "something else entirely".toByteArray() }
        val session = connect(cable)
        assertEquals(CarLinkText.end(Reason.INVALID), closed.poll(20, TimeUnit.SECONDS))
        assertEquals(4, cable.opened)
        assertEquals(CarLinkRetry.Next.HOLD, CarLinkRetry().next(checkNotNull(session.end)))
    }

    @Test(timeout = 60_000) fun afterAStallTheSoundIsRecentAndThePictureGoesOn() {
        val cable = plugIn()
        val session = connect(cable)
        await("the stream") { session.outputConnected }
        assertTrue(session.sendVideoTakeover(picture(0)))
        await("the desktop") { session.hasFreshDesktopVideo() }
        cable.busy = true
        // Fills the buffers on the way until the writer really waits for the head unit.
        var accepted = 1
        await("the writer to wait") {
            if (session.sendVideo(picture(accepted, 60_000))) accepted++
            session.videoStats().backlogMs >= 100
        }
        for (i in 0 until 40) session.play(1)
        val stalled = System.nanoTime()
        await("the sound to grow old") { System.nanoTime() - stalled >= (CarLinkSendQueue.MAX_AUDIO_AGE_MS + 100) * 1_000_000 }
        for (i in 0 until 5) assertTrue(session.play(2))
        cable.busy = false
        await("the new sound") { screen.sound.count { it[0] == 3.toByte() } == 5 }
        assertEquals("sound from before the stall", 0, screen.sound.count { it[0] == 2.toByte() })
        await("the picture") { screen.video.size >= accepted - 1 }
        assertTrue(session.outputConnected)
    }

    private companion object {
        /** 10 ms, the piece in which the head unit gets it. */
        const val PCM = 1_920
    }
}
