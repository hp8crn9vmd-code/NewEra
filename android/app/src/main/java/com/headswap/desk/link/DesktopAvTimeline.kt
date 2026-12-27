package com.headswap.desk.link

/** One access unit can span multiple writes. Once it begins, finish every fragment. */
interface VideoWrite {
    fun begin(): Boolean
    fun written()
}

/**
 * One MONOTONIC capture timeline per projection. Learn the actual capture-to-wire time of a
 * whole video frame, not the (second-resolution) CarLife header or the encoder queue size.
 * All callbacks only enqueue into the transport; no I/O or bridge callbacks under this lock.
 */
internal class DesktopAvTimeline(private val nowUs: () -> Long,
                                 private val adjustmentMs: () -> Int = { 0 },
                                 private val emit: (Int, ByteArray, Long) -> Unit) {
    private data class Pcm(val pts: Long, val chan: Int, val bytes: ByteArray)
    private val audio = ArrayDeque<Pcm>()
    private var audioBytes = 0
    private var epoch = 0L
    private var lastPicture: Long? = null
    private var decoding = false
    private var needKey = false
    private var projecting = false
    private var closed = false
    private var period = 33_334L
    private var trim = 0L
    private var lag = 0L
    private var audioLag = 0L
    private var firstWritten: Long? = null
    private val firstLags = ArrayDeque<Long>()
    private var soundReady = false
    private var checkedFrom = 0L
    private val laterLags = ArrayList<Long>()
    private var expiredVideo = 0L
    private var skippedAudio = 0L
    // Allow ordinary codec/transport latency plus jitter. A fixed cutoff measured from
    // capture would repeatedly break a healthy reference chain on slower encoders.
    private val videoBudget get() = (maxOf(AUDIO_SLACK, 2 * period) + lag).coerceAtMost(MAX_FRAME_AGE)
    // A reference frame can establish a new baseline after a mode change or a stall.
    // Comparing it only to the *old* latency can reject every recovery frame forever.
    private fun admissionBudget(key: Boolean) = if (key) MAX_FRAME_AGE else videoBudget

    @Synchronized fun reset(active: Boolean) {
        epoch++; lastPicture = null; decoding = false; needKey = false
        projecting = active; lag = 0; audioLag = 0; clearAudio()
        firstWritten = null; firstLags.clear(); soundReady = false; laterLags.clear()
    }

    /** The camera or the HU's own screen replaces the picture: video starts over, the music keeps its timeline. */
    @Synchronized fun videoActive(active: Boolean) {
        epoch++; decoding = false; needKey = active
        projecting = active
    }
    @Synchronized fun close() { closed = true; reset(false) }
    @Synchronized fun clearAudio() { audio.clear(); audioBytes = 0 }

    val audioPending: Boolean @Synchronized get() = audio.isNotEmpty()

    /** Sound whose time has come goes out even if no further picture or sound block arrives. */
    @Synchronized fun drainDueAudio() { if (audio.isNotEmpty()) flush(nowUs()) }

    @Synchronized fun frame(pts: Long, key: Boolean, fps: Int): VideoWrite? {
        if (closed || !projecting) return null
        period = 1_000_000L / fps.coerceIn(1, 60)
        val age = nowUs() - pts
        if (age > admissionBudget(key) || (needKey && !key)) { needKey = true; expiredVideo++; return null }
        val generation = epoch
        if (key) needKey = false
        return object : VideoWrite {
            private var accepted: Boolean? = null
            override fun begin(): Boolean = synchronized(this@DesktopAvTimeline) {
                accepted?.let { return@synchronized it }
                if (generation != epoch || closed) false else {
                    val valid = nowUs() - pts <= admissionBudget(key) && (key || decoding)
                    if (!valid) { decoding = false; needKey = true; expiredVideo++ }
                    else if (key) { decoding = true; needKey = false }
                    valid
                }.also { accepted = it }
            }
            override fun written() = synchronized(this@DesktopAvTimeline) {
                if (generation == epoch && !closed && accepted == true) {
                    val now = nowUs()
                    // A blocked, already-started write cannot be cancelled. Do not use a multi-
                    // second outlier as a new playback delay; recover at a fresh reference frame.
                    if (now - pts > admissionBudget(key)) { decoding = false; needKey = true; expiredVideo++ }
                    else {
                        val sample = (now - pts).coerceAtLeast(0)
                        lag = if (lastPicture == null || sample > lag) sample else (7 * lag + sample) / 8
                        lastPicture = pts
                        if (!soundReady) {
                            if (firstWritten == null) firstWritten = now
                            if (firstLags.size == SETTLE_PICTURES) firstLags.removeFirst()
                            firstLags.addLast(sample)
                        } else catchUp(now, sample)
                    }
                    flush(now)
                }
            }
        }
    }

    @Synchronized fun pcm(channel: Int, inner: ByteArray, pts: Long): Boolean {
        if (closed) return false
        val now = nowUs()
        val correction = adjustmentMs().coerceIn(0, ReceiverAudioCalibration.MAX_MS) * 1000L
        if (correction != trim) { clearAudio(); trim = correction }
        val budgetBytes = MAX_BYTES + trim * 224 / 1000 // 48 kHz stereo 16-bit, plus packet headers
        val budgetCount = MAX_PACKETS + trim / 500
        if (now - pts >= AUDIO_SLACK + audioLag + trim || inner.size > budgetBytes) { skippedAudio++; return false }
        while (audio.isNotEmpty() && (audioBytes + inner.size > budgetBytes || audio.size >= budgetCount)) drop()
        audio.addLast(Pcm(pts, channel, inner)); audioBytes += inner.size
        flush(now)
        return true
    }

    /**
     * The first pictures set the sound delay for the whole projection. Holding the sound to follow every slow picture
     * would insert silence into continuous playback. The very first ones are late, because the encoder has just started:
     * taken alone, they kept the sound behind the picture until the end. So the last pictures of the first second count.
     */
    private fun soundMayStart(now: Long): Boolean {
        if (!projecting || soundReady) return true
        val first = firstWritten ?: return false
        if (now - first < SETTLE) return false
        audioLag = firstLags.sorted()[firstLags.size / 2]
        firstLags.clear()
        soundReady = true
        return true
    }

    /**
     * A phone that was busy in the first second learned too long a delay, and the sound stayed behind the picture for the
     * whole drive. When the pictures are faster for [CHECK], the sound catches up in one step. It never waits longer later:
     * that would put silence into the music. So it can only happen a few times, not back and forth.
     */
    private fun catchUp(now: Long, sample: Long) {
        if (laterLags.isEmpty()) checkedFrom = now
        laterLags.add(sample)
        if (now - checkedFrom < CHECK || laterLags.size < CHECK_PICTURES) return
        val usual = laterLags.sorted()[laterLags.size / 2]
        laterLags.clear()
        if (audioLag - usual <= maxOf(CATCH_UP, period)) return
        audioLag = usual
        // Sent all at once, this sound would only fill the buffer of the head unit and stay late there.
        while (audio.isNotEmpty() && audio.first().pts + audioLag + trim < now - period) drop()
    }

    private fun drop() { audioBytes -= audio.removeFirst().bytes.size; skippedAudio++ }
    private fun flush(now: Long) {
        val mayStart = soundMayStart(now)
        while (audio.isNotEmpty()) {
            val first = audio.first()
            val remaining = first.pts + audioLag + trim + AUDIO_SLACK - now
            if (remaining <= 0) { drop(); continue }
            // The sound waits for the first pictures. After that it follows the capture clock, also while a large
            // frame or a replacement key frame is pending.
            if (!mayStart) break
            if (first.pts + audioLag + trim > now) break
            audio.removeFirst(); audioBytes -= first.bytes.size
            emit(first.chan, first.bytes, (remaining + 999) / 1000)
        }
    }
    @Synchronized fun diagnostics() = "captureToWireMs=${lag / 1000} audioTargetMs=${audioLag / 1000} receiverTrimMs=${trim / 1000} staleVideo=$expiredVideo stalePcm=$skippedAudio pendingPcmBytes=$audioBytes"
    companion object {
        private const val MAX_FRAME_AGE = 500_000L
        private const val AUDIO_SLACK = 150_000L
        private const val SETTLE = 1_000_000L
        private const val SETTLE_PICTURES = 5
        private const val CHECK = 3_000_000L
        private const val CHECK_PICTURES = 15
        private const val CATCH_UP = 40_000L
        private const val MAX_BYTES = 128 * 1024
        private const val MAX_PACKETS = 96
    }
}
