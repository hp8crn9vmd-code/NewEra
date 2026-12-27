package com.headswap.desk.link

import org.junit.Assert.*
import org.junit.Test

class DesktopAvTimelineTest {
    /** The pictures of the first moment, after which the sound delay is known. Returns the time after them. */
    private fun DesktopAvTimeline.settle(from: Long, clock: (Long) -> Unit, age: Long = 0): Long {
        var at = from
        repeat(26) {
            clock(at)
            frame(at - age, true, 30)!!.apply { assertTrue(begin()); written() }
            at += 40_000
        }
        clock(at)
        drainDueAudio()
        return at
    }
    @Test fun theLateFirstPictureDoesNotKeepTheSoundBehind() {
        var now = 1_000_000L
        val heard = mutableListOf<Long>()
        val t = DesktopAvTimeline({ now }) { _, bytes, _ -> heard += now - java.nio.ByteBuffer.wrap(bytes).long }
        t.reset(true)
        var picture = 0
        repeat(230) { tick ->
            if (tick % 2 == 0) {
                // On a busy phone it takes more than half a second until the encoder runs freely.
                val age = (400_000L - 20_000L * picture++).coerceAtLeast(100_000L)
                t.frame(now - age, true, 25)!!.apply { assertTrue(begin()); written() }
            }
            t.pcm(3, java.nio.ByteBuffer.allocate(8).putLong(now).array(), now)
            now += 20_000
        }
        assertTrue(t.diagnostics(), t.diagnostics().contains("audioTargetMs=100 "))
        assertTrue("$heard", heard.size > 170 && heard.drop(5).all { it == 100_000L })
    }
    @Test fun aBusyFirstSecondDoesNotKeepTheSoundBehindForTheWholeDrive() {
        var now = 1_000_000L
        val heard = mutableListOf<Pair<Long, Long>>() // when, how old
        val t = DesktopAvTimeline({ now }) { _, bytes, _ -> heard += now to now - java.nio.ByteBuffer.wrap(bytes).long }
        t.reset(true)
        var age = 400_000L
        fun run(ms: Int) = repeat(ms / 20) { tick ->
            if (tick % 2 == 0) t.frame(now - age, true, 25)!!.apply { assertTrue(begin()); written() }
            t.pcm(3, java.nio.ByteBuffer.allocate(8).putLong(now).array(), now)
            now += 20_000
        }
        run(2_000)
        assertTrue(t.diagnostics(), t.diagnostics().contains("audioTargetMs=400 "))
        age = 100_000L
        run(5_000)
        assertTrue(t.diagnostics(), t.diagnostics().contains("audioTargetMs=100 "))
        heard.clear(); run(2_000)
        assertTrue("$heard", heard.size == 100 && heard.all { it.second == 100_000L })
        assertEquals("nothing is sent in a heap", 100, heard.map { it.first }.distinct().size)
        // A little faster or slower is no reason to cut the music.
        for (next in listOf(70_000L, 180_000L, 70_000L)) { age = next; heard.clear(); run(8_000); assertEquals(400, heard.size) }
        assertTrue(t.diagnostics(), t.diagnostics().contains("audioTargetMs=100 "))
    }
    @Test fun aSinglePictureIsEnoughForTheSound() {
        var now = 1_000_000L
        val heard = mutableListOf<Int>()
        val t = DesktopAvTimeline({ now }) { _, bytes, _ -> heard += bytes[0].toInt() }
        t.reset(true)
        t.frame(now - 60_000, true, 30)!!.apply { assertTrue(begin()); written() }
        repeat(80) { t.pcm(3, byteArrayOf(it.toByte()), now); now += 20_000 }
        assertTrue(t.diagnostics().contains("audioTargetMs=60 "))
        assertEquals((heard.first()..76).toList(), heard)
        assertTrue(heard.first() <= 50)
    }
    @Test fun slowerEncoderCanStartAndReestablishItsBaselineWithoutReplayingStaleFrames() {
        var now = 1_000_000L
        val t = DesktopAvTimeline({ now }) { _, _, _ -> }
        t.reset(true)
        fun written(age: Long, key: Boolean) {
            t.frame(now - age, key, 30)!!.apply { assertTrue(begin()); written() }
        }
        written(210_000, true)
        now += 50_000; written(225_000, false)
        now += 400_000
        assertNull(t.frame(now - 390_000, false, 30))
        assertNull(t.frame(now - 501_000, true, 30))
        written(400_000, true)
        now += 40_000; written(405_000, false)
    }
    @Test fun tenMinutesOfVideoJitterAndCameraTransitionsDoNotInsertAudioGapsOrDrift() {
        var now = 1_000_000L
        val times = mutableListOf<Long>()
        val samples = mutableListOf<Int>()
        val t = DesktopAvTimeline({ now }) { _, bytes, _ ->
            times += now
            samples += java.nio.ByteBuffer.wrap(bytes).int
        }
        t.reset(true)
        t.settle(now, { now = it }, age = 20_000)
        repeat(60_000) { tick ->
            now += 10_000
            val camera = tick % 1000 in 700..799
            if (tick % 1000 == 700) t.videoActive(false)
            if (tick % 1000 == 800) t.videoActive(true)
            if (!camera && tick % 4 == 0) {
                val delay = if (tick % 30 < 10) 100_000L else 20_000L
                t.frame(now - delay, true, 25)!!.apply { assertTrue(begin()); written() }
            }
            assertTrue(t.pcm(3, java.nio.ByteBuffer.allocate(4).putInt(tick).array(), now))
            t.drainDueAudio()
        }
        repeat(2) { now += 10_000; t.drainDueAudio() }
        assertEquals((0 until 60_000).toList(), samples)
        assertTrue(times.zipWithNext().all { (a, b) -> b - a == 10_000L })
        assertTrue(t.diagnostics().contains("audioTargetMs=20"))
        assertTrue(t.diagnostics().contains("stalePcm=0"))
    }
    @Test fun pictureNeedsANewKeyFrameAfterTheCamera() {
        var now = 1_000_000L
        val t = DesktopAvTimeline({ now }) { _, _, _ -> }
        t.reset(true)
        t.frame(now, true, 30)!!.apply { assertTrue(begin()); written() }
        val old = t.frame(now, false, 30)!!
        t.videoActive(false)
        assertFalse(old.begin())
        assertNull(t.frame(now, true, 30))
        t.videoActive(true)
        assertNull(t.frame(now, false, 30))
        assertTrue(t.frame(now, true, 30)!!.begin())
    }
    @Test fun audioDeadlineFiresWithNoFurtherPictureOrCaptureBlock() {
        var now = 1_000_000L
        val sent = mutableListOf<Int>()
        val t = DesktopAvTimeline({ now }, { 100 }) { _, bytes, _ -> sent += bytes[0].toInt() }
        t.reset(true)
        t.settle(now, { now = it })
        t.pcm(3, byteArrayOf(7), now)
        now += 99_000
        t.drainDueAudio()
        assertTrue(sent.isEmpty())
        now += 1_000
        repeat(2) { t.drainDueAudio() }
        assertEquals(listOf(7), sent)
    }
    @Test fun aStalledVideoWriterCannotReplayAnOldGopOrMuteLiveAudio() {
        var now = 1_000_000L
        val heard = mutableListOf<Int>()
        val t = DesktopAvTimeline({ now }) { _, bytes, ttl -> assertTrue(ttl > 0); heard += bytes[0].toInt() }
        t.reset(true)
        t.settle(now, { now = it })
        val blocked = t.frame(now, false, 30)!!
        assertTrue(blocked.begin())
        val waiting = t.frame(now, false, 30)!!
        repeat(60) { now += 20_000; t.pcm(3, byteArrayOf(it.toByte()), now) }
        assertEquals((0 until 60).toList(), heard)
        blocked.written()
        assertFalse(waiting.begin())
        assertNull(t.frame(now, false, 30))
        val idr = t.frame(now, true, 30)!!
        assertTrue(idr.begin())
        now += 10_000
        assertTrue(idr.begin()) // even a fragmented access unit makes one admission decision
        idr.written()
        assertEquals((0 until 60).toList(), heard)
        assertTrue(t.frame(now, false, 30)!!.begin())
    }
    @Test fun steadyStreamUsesMeasuredVideoLatencyAndStaticPictureDoesNotMuteMusic() {
        var now = 1_000_000L
        val sent = mutableListOf<Long>()
        val t = DesktopAvTimeline({ now }) { _, _, _ -> sent += now }
        t.reset(true)
        t.settle(now, { now = it }, age = 90_000)
        t.pcm(3, byteArrayOf(1), now)
        now += 80_000; t.drainDueAudio(); assertTrue(sent.isEmpty())
        now += 10_000; t.drainDueAudio(); assertEquals(listOf(now), sent)
        repeat(40) { now += 20_000; t.pcm(3, byteArrayOf(1), now) }
        assertTrue(sent.size in 34..38)
    }
    @Test fun startupDoesNotPlayASecondOfUnmatchedSoundBeforeFirstPicture() {
        var now = 2_000_000L; val heard = mutableListOf<Int>()
        val t = DesktopAvTimeline({ now }) { _, b, _ -> heard += b[0].toInt() }
        t.reset(true)
        repeat(70) { now += 20_000; t.pcm(3, byteArrayOf(it.toByte()), now) }
        assertTrue(heard.isEmpty())
        repeat(55) {
            t.frame(now, true, 30)!!.apply { assertTrue(begin()); written() }
            now += 20_000; t.pcm(3, byteArrayOf((70 + it).toByte()), now)
        }
        assertTrue("$heard", heard.isNotEmpty() && heard.all { it >= 110 })
    }
    @Test fun receiverTrimIsOptionalBoundedAndDoesNotReplayOldAudioOnChange() {
        var now = 2_000_000L; var trim = 1500; val heard = mutableListOf<Int>()
        val t = DesktopAvTimeline({ now }, { trim }) { _, b, _ -> heard += b[0].toInt() }
        t.reset(true); t.settle(now, { now = it })
        repeat(75) { t.pcm(3, byteArrayOf(it.toByte()), now); now += 20_000 }
        assertTrue(heard.isEmpty()); t.pcm(3, byteArrayOf(75), now); assertEquals(listOf(0), heard)
        trim = 0; now += 20_000
        t.pcm(3, byteArrayOf(76), now); assertEquals(listOf(0, 76), heard)
    }
    @Test fun pauseAndReplacementCancelOldFragmentsAndPcm() {
        var now = 1_000_000L; val sent = mutableListOf<Int>()
        val t = DesktopAvTimeline({ now }) { _, b, _ -> sent += b[0].toInt() }
        t.reset(true)
        val old = t.frame(now, true, 30)!!
        t.pcm(3, byteArrayOf(1), now)
        t.reset(false)
        assertFalse(old.begin()); old.written()
        t.pcm(3, byteArrayOf(2), now); assertEquals(listOf(2), sent)
        t.close(); now += 10_000; assertFalse(t.pcm(3, byteArrayOf(3), now))
    }
}
