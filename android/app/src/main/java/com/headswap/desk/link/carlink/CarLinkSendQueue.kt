package com.headswap.desk.link.carlink

import com.headswap.desk.aa.DrainMeter
import com.headswap.desk.aa.LinkVideoStats
import com.headswap.desk.aa.VideoQueueLimit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal class CarLinkPacket(val video: Boolean, val bytes: ByteArray, val ptsUs: Long, val key: Boolean,
    val queuedAtMs: Long, val placeholder: Boolean = false)

/**
 * Frames and PCM waiting for the single writer thread. CarLinkPro writes block while the head unit is busy, and the
 * desktop hands frames over under its own lock, so nothing but the writer may touch the transport.
 *
 * Video past the limit is refused, and the caller then waits for a new key frame: a dependent frame must never follow
 * a dropped one. Old audio is discarded to stay within its byte and time limits. Timestamps increase per medium.
 */
internal class CarLinkSendQueue(private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val lock = ReentrantLock()
    private val ready = lock.newCondition()
    private val waiting = ArrayDeque<CarLinkPacket>()
    private val drain = DrainMeter()
    private var closed = false
    private var lastVideoPts = -1L
    private var lastAudioPts = -1L
    private var writeStartedMs: Long? = null
    private var writingAudioBytes = 0

    /** Both include the packet being written. */
    var videoFrames = 0
        private set
    var videoBytes = 0L
        private set
    private var audioBytes = 0

    var overflows = 0L
        private set
    var audioDropped = 0L
        private set
    @Volatile var lastOverflowMs: Long? = null
        private set
    val drainBytesPerSec: Double get() = drain.bytesPerSec

    fun offerVideo(bytes: ByteArray, ptsUs: Long, key: Boolean, placeholder: Boolean = false): Boolean = lock.withLock {
        if (closed) return false
        if (VideoQueueLimit.overflow(videoFrames, videoBytes, drain.bytesPerSec)) {
            overflows++
            lastOverflowMs = clockMs()
            return false
        }
        lastVideoPts = maxOf(ptsUs, lastVideoPts + 1)
        videoFrames++
        videoBytes += bytes.size
        put(CarLinkPacket(true, bytes, lastVideoPts, key, clockMs(), placeholder))
        true
    }

    fun offerAudio(pcm: ByteArray, ptsUs: Long): Boolean = lock.withLock {
        if (closed || pcm.isEmpty()) return false
        // An in-flight write cannot be evicted. Keep the waiting audio if even evicting all of it would not make room.
        if (pcm.size > MAX_AUDIO_BYTES - writingAudioBytes) {
            audioDropped++
            return false
        }
        while (audioBytes + pcm.size > MAX_AUDIO_BYTES) {
            audioBytes -= waiting.removeAt(waiting.indexOfFirst { !it.video }).bytes.size
            audioDropped++
        }
        lastAudioPts = maxOf(ptsUs, lastAudioPts + 1)
        audioBytes += pcm.size
        put(CarLinkPacket(false, pcm, lastAudioPts, false, clockMs()))
        true
    }

    /** Discard pending PCM at a call boundary. An in-flight write still belongs to the writer. */
    fun dropQueuedAudio(): Int = lock.withLock {
        val packets = waiting.iterator()
        var dropped = 0
        while (packets.hasNext()) {
            val packet = packets.next()
            if (!packet.video) {
                packets.remove()
                audioBytes -= packet.bytes.size
                dropped++
            }
        }
        audioDropped += dropped
        dropped
    }

    private fun put(packet: CarLinkPacket) {
        waiting.addLast(packet)
        ready.signal()
    }

    /** Waits for the next packet; null once the queue is closed. Every packet taken must be passed to [written]. */
    fun take(): CarLinkPacket? = lock.withLock {
        while (!closed) {
            val packet = waiting.removeFirstOrNull()
            if (packet == null) {
                ready.await()
                continue
            }
            val now = clockMs()
            if (!packet.video && now - packet.queuedAtMs >= MAX_AUDIO_AGE_MS) {
                audioBytes -= packet.bytes.size
                audioDropped++
                continue
            }
            writeStartedMs = now
            writingAudioBytes = if (packet.video) 0 else packet.bytes.size
            return packet
        }
        null
    }

    fun written(packet: CarLinkPacket, durationNs: Long, videoBytesSent: Int): Unit = lock.withLock {
        writeStartedMs = null
        writingAudioBytes = 0
        if (packet.video) {
            videoFrames--
            videoBytes -= packet.bytes.size
        } else audioBytes -= packet.bytes.size
        drain.onWrite(clockMs(), packet.video, videoBytesSent, durationNs)
    }

    /** How far the head unit is behind, in milliseconds. A single stuck write counts as well. */
    fun backlogMs(): Long = lock.withLock { measureBacklogMs() }

    private fun measureBacklogMs(): Long =
        maxOf(writeStartedMs?.let { clockMs() - it } ?: 0L, VideoQueueLimit.backlogMs(videoBytes, drain.bytesPerSec))

    fun videoStats(): LinkVideoStats = lock.withLock {
        LinkVideoStats(drain.bytesPerSec, measureBacklogMs(), videoFrames, videoBytes)
    }

    fun close(): Unit = lock.withLock {
        closed = true
        waiting.clear()
        ready.signalAll()
    }

    companion object {
        /** Half a second of 48 kHz stereo PCM16: later audio is worse than a gap. */
        const val MAX_AUDIO_BYTES = 48_000 * 4 / 2
        const val MAX_AUDIO_AGE_MS = 500L
    }
}
