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
 * Android hands over sound without a break, also while nothing plays. Silence is not sent: the first packet opens the
 * music channel of the head unit, and some cars leave the radio for it as soon as the phone is connected. The channel
 * opens with the first sound and closes after [holdMs] of silence; the gap between two tracks is shorter.
 * From HeadSwap (GPL-3.0), dex/DesktopSilenceGate.kt.
 */
internal class DesktopSilenceGate(private val holdMs: Long = 5_000) {
    enum class Step { DROP, SEND, STOP }

    var open = false
        private set
    private var lastSoundMs = 0L

    /** [peak]: the loudest sample of the block, 0 if there is no block. */
    fun step(peak: Int, nowMs: Long): Step {
        if (peak > INAUDIBLE) {
            lastSoundMs = nowMs
            open = true
            return Step.SEND
        }
        if (!open) return Step.DROP
        if (nowMs - lastSoundMs < holdMs) return Step.SEND
        open = false
        return Step.STOP
    }

    fun reset() { open = false }

    private companion object {
        /** About -66 dB: zeros and dither are silence. */
        const val INAUDIBLE = 16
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
