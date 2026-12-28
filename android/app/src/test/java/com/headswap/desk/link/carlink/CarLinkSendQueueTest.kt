package com.headswap.desk.link.carlink

import com.headswap.desk.aa.VideoQueueLimit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

class CarLinkSendQueueTest {
    private var now = 1_000L
    private val queue = CarLinkSendQueue { now }

    private fun send(durationMs: Long = 1): CarLinkPacket = checkNotNull(queue.take()).also {
        now += durationMs
        queue.written(it, durationMs * 1_000_000, if (it.video) it.bytes.size else 0)
    }

    @Test fun orderIsKeptAndTimestampsStrictlyIncreasePerMedium() {
        assertTrue(queue.offerVideo(ByteArray(10), 500, key = true))
        assertTrue(queue.offerAudio(ByteArray(4), 100))
        assertTrue(queue.offerVideo(ByteArray(10), 400, key = false))
        assertTrue(queue.offerAudio(ByteArray(4), 100))
        assertEquals(listOf(true to 500L, false to 100L, true to 501L, false to 101L), List(4) { send().let { it.video to it.ptsUs } })
        assertEquals(0, queue.videoFrames)
        assertEquals(0L, queue.videoBytes)
    }

    @Test fun aStalledHeadUnitRefusesVideoUntilTheBacklogIsWritten() {
        var accepted = 0
        while (queue.offerVideo(ByteArray(100), accepted.toLong(), accepted == 0)) accepted++
        assertEquals(VideoQueueLimit.MAX_FRAMES + 1, accepted)
        assertEquals(1L, queue.overflows)
        assertEquals(now, queue.lastOverflowMs)
        send()
        assertTrue("room again after one write", queue.offerVideo(ByteArray(100), 99, key = true))
    }

    @Test fun oneLargeKeyFrameIsAcceptedByAnEmptyQueue() {
        assertTrue(queue.offerVideo(ByteArray(2_000_000), 0, key = true))
        assertFalse(queue.offerVideo(ByteArray(10), 1, key = false))
    }

    @Test fun lateAudioIsReplacedByNewAudioWithoutTouchingVideo() {
        assertTrue(queue.offerVideo(ByteArray(10), 0, key = true))
        val chunk = CarLinkSendQueue.MAX_AUDIO_BYTES / 4
        for (i in 1..6) assertTrue(queue.offerAudio(ByteArray(chunk), i * 1000L))
        assertEquals(2L, queue.audioDropped)
        assertTrue(send().video)
        assertEquals(listOf(3000L, 4000L, 5000L, 6000L), List(4) { send().ptsUs })
        assertFalse(queue.offerAudio(ByteArray(CarLinkSendQueue.MAX_AUDIO_BYTES + 4), 9))
    }

    @Test fun aCallDropsOnlyWaitingAudioAndTheNextStreamKeepsIncreasingTimestamps() {
        assertTrue(queue.offerAudio(ByteArray(4), 100))
        val writing = checkNotNull(queue.take())
        assertTrue(queue.offerVideo(ByteArray(10), 200, key = true))
        assertTrue(queue.offerAudio(ByteArray(4), 300))
        assertTrue(queue.offerAudio(ByteArray(4), 400))
        assertEquals(2, queue.dropQueuedAudio())
        assertEquals(2L, queue.audioDropped)
        queue.written(writing, 1_000_000L, 0)
        assertTrue(queue.offerAudio(ByteArray(CarLinkSendQueue.MAX_AUDIO_BYTES), 250))
        assertTrue(send().video)
        assertEquals(401L, send().ptsUs)
    }

    @Test fun aStuckWriteCountsAsBacklog() {
        queue.offerVideo(ByteArray(10), 0, key = true)
        val packet = checkNotNull(queue.take())
        now += 700
        assertEquals(700L, queue.backlogMs())
        assertEquals(700L, queue.videoStats().backlogMs)
        queue.written(packet, 700_000_000, packet.bytes.size)
        assertEquals(0L, queue.backlogMs())
    }

    @Test fun closeReleasesAWaitingWriterAndRefusesEverything() {
        var result: CarLinkPacket? = CarLinkPacket(true, ByteArray(0), 0, false, now)
        val writer = thread { result = queue.take() }
        queue.close()
        writer.join(5_000)
        assertFalse(writer.isAlive)
        assertNull(result)
        assertFalse(queue.offerVideo(ByteArray(1), 0, key = true))
        assertFalse(queue.offerAudio(ByteArray(4), 0))
    }

    @Test fun theAudioLimitIncludesTheBlockedWrite() {
        val capacity = CarLinkSendQueue.MAX_AUDIO_BYTES
        assertTrue(queue.offerAudio(ByteArray(capacity - 4), 0))
        val writing = checkNotNull(queue.take())
        assertTrue(queue.offerAudio(ByteArray(4), 1))
        assertFalse(queue.offerAudio(ByteArray(8), 2))
        assertEquals(1L, queue.audioDropped)
        queue.written(writing, 1_000_000L, 0)
        assertEquals(1L, send().ptsUs)
        assertTrue(queue.offerAudio(ByteArray(capacity), 3))
    }

    @Test fun aStallExpiresOldAudioWithoutDroppingVideoOrRecentAudio() {
        assertTrue(queue.offerVideo(ByteArray(4), 0, key = true))
        val writing = checkNotNull(queue.take())
        assertTrue(queue.offerAudio(ByteArray(4), 1))
        now += CarLinkSendQueue.MAX_AUDIO_AGE_MS
        assertTrue(queue.offerVideo(ByteArray(4), 2, key = false))
        assertTrue(queue.offerAudio(ByteArray(4), 3))
        queue.written(writing, 1_000_000L, writing.bytes.size)
        assertTrue(send().video)
        assertEquals(3L, send().ptsUs)
        assertEquals(1L, queue.audioDropped)
    }

    @Test fun rejectedVideoDoesNotCountAsThroughput() {
        repeat(2) {
            assertTrue(queue.offerVideo(ByteArray(1024), it.toLong(), key = true))
            val packet = checkNotNull(queue.take())
            now += 1_000
            queue.written(packet, 1_000_000_000, 0)
        }
        assertEquals(0.0, queue.videoStats().drainBytesPerSec, 0.0)
    }
}
