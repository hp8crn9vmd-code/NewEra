package com.headswap.desk.dex

/** Playback only. The microphone and call recording sources are never selectable. */
object DesktopAudioPolicy {
    const val PERMISSION = "android.permission.CAPTURE_AUDIO_OUTPUT"
    const val ROUTING_PERMISSION = "android.permission.MODIFY_AUDIO_ROUTING"
    const val ACTIVATION_ARGUMENT = "headswap_audio"
    const val SAMPLE_RATE = 48000
    const val CHANNELS = 2
    const val BYTES_PER_FRAME = 4 // stereo PCM16 LE
    const val READ_BYTES = 3840 // 20 ms; no unbounded PCM queue in the app
    const val MEDIA_CHANNEL = 6 // existing AA sink -> CarLife MEDIA channel 3

    fun requestFromArgument(value: String?): Boolean = value == "true"

    fun mayCapture(enabled: Boolean, delegated: Boolean, accessReady: Boolean, permission: Boolean,
        usb: Boolean, carlifeStarted: Boolean, routeAllowed: Boolean): Boolean =
        enabled && delegated && accessReady && permission && usb && carlifeStarted && routeAllowed
}

/**
 * How long to sleep when Android has no sound to read. While something plays it is asked every 5 ms. After a second of
 * nothing, or while a call holds the sound, every 20 ms: a quarter of the wake-ups, and the buffer still never fills.
 */
internal class DesktopAudioPause {
    private var emptySince = -1L

    fun nothing(now: Long, blocked: Boolean): Long {
        if (emptySince < 0) emptySince = now
        return if (blocked || now - emptySince >= QUIET_AFTER_MS) QUIET_MS else BUSY_MS
    }
    fun sound() { emptySince = -1L }

    private companion object {
        const val QUIET_AFTER_MS = 1_000L
        const val BUSY_MS = 5L
        const val QUIET_MS = 20L
    }
}

/** After a fault the sound comes back by itself: soon at first, then once a minute, for as long as the car is connected. */
internal class DesktopAudioRetry {
    private var faults = 0
    private var next = 0L
    /** Several faults in a row: waiting alone will hardly help. */
    val stubborn: Boolean get() = faults >= 4

    fun due(now: Long): Boolean = now >= next
    /** [ranMs]: how long the sound had worked before the fault. */
    fun failed(now: Long, ranMs: Long) {
        if (ranMs >= STEADY_MS) faults = 0
        next = now + PAUSES_MS[minOf(faults, PAUSES_MS.lastIndex)]
        faults++
    }
    fun reset() { faults = 0; next = 0 }

    private companion object {
        const val STEADY_MS = 60_000L
        val PAUSES_MS = longArrayOf(1_000, 3_000, 10_000, 30_000, 60_000)
    }
}

/** Preserve incomplete PCM frames instead of truncating/offsetting stereo on a short read. */
internal class DesktopPcmFrames {
    companion object {
        private val EMPTY = ByteArray(0)

        /** Sample magnitude in signed little-endian PCM16; no sample data is retained in logs. */
        fun peak(pcm: ByteArray): Int {
            var max = 0
            for (i in 0 until pcm.size - 1 step 2) {
                val sample = (pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)
                max = maxOf(max, kotlin.math.abs(sample))
            }
            return max
        }
    }

    private val tail = ByteArray(DesktopAudioPolicy.BYTES_PER_FRAME)
    private var tailBytes = 0

    fun discard() { tailBytes = 0 }

    fun append(input: ByteArray, length: Int): ByteArray {
        require(length in 0..input.size)
        val total = tailBytes + length
        val complete = total - total % DesktopAudioPolicy.BYTES_PER_FRAME
        if (complete == 0) {
            input.copyInto(tail, destinationOffset = tailBytes, endIndex = length)
            tailBytes = total
            return EMPTY
        }
        val packet = ByteArray(complete)
        tail.copyInto(packet, endIndex = tailBytes)
        val fromRead = complete - tailBytes
        input.copyInto(packet, destinationOffset = tailBytes, endIndex = fromRead)
        tailBytes = length - fromRead
        input.copyInto(tail, startIndex = fromRead, endIndex = length)
        return packet
    }
}

/** Serializes a transport replacement with the last PCM/STOP of its previous capture. */
internal class DesktopAudioSessionGate {
    private var generation = 0L
    @Synchronized fun next(): Long = ++generation
    @Synchronized fun runIfCurrent(token: Long, action: () -> Unit): Boolean {
        if (token != generation) return false
        action()
        return true
    }
}
