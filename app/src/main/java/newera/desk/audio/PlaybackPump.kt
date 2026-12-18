package newera.desk.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.util.Log
import carlife.phone.sdk.Audio
import carlife.phone.sdk.Output
import kotlin.concurrent.thread

/**
 * Desktop sound: records what media and game apps play (Android playback capture, after the user's screen-capture
 * consent) and sends it to the head unit as stereo PCM16 in 10 ms packets. One pump per SDK [Output].
 * Apps that opt out of capture stay silent on the car.
 */
class PlaybackPump private constructor(private val record: AudioRecord, private val output: Output) : AutoCloseable {
    @Volatile private var running = true
    private val worker = thread(name = "newera-audio", isDaemon = true) { pump() }

    private fun pump() {
        val rate = output.format.sampleRate
        val packet = ByteArray(rate / 100 * BYTES_PER_FRAME)
        val start = System.nanoTime()
        try {
            record.startRecording()
            while (running && output.active) {
                var filled = 0
                while (filled < packet.size && running) {
                    val n = record.read(packet, filled, packet.size - filled)
                    if (n <= 0) return
                    filled += n
                }
                if (!running) break
                output.audio(packet.copyOf(), (System.nanoTime() - start) / 1000)
            }
        } catch (e: Exception) {
            if (running) Log.w(TAG, "playback capture stopped", e)
        }
    }

    override fun close() {
        running = false
        runCatching { record.stop() }
        runCatching { worker.join(300) }
        record.release()
    }

    companion object {
        private const val TAG = "NewEraAudio"
        private const val BYTES_PER_FRAME = 4 // stereo, 16 bit

        /** Null when the head unit takes no PCM or the platform refuses the recorder. */
        @SuppressLint("MissingPermission") // the caller checks RECORD_AUDIO
        fun start(projection: MediaProjection, output: Output): PlaybackPump? {
            if (output.format.audio != Audio.PCM16_LE) return null
            val rate = output.format.sampleRate
            val channels = AudioFormat.CHANNEL_IN_STEREO
            val encoding = AudioFormat.ENCODING_PCM_16BIT
            val minimum = AudioRecord.getMinBufferSize(rate, channels, encoding)
            if (minimum <= 0) return null
            return runCatching {
                val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                val record = AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(config)
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(channels).setEncoding(encoding).build())
                    .setBufferSizeInBytes(maxOf(minimum * 2, rate / 5 * BYTES_PER_FRAME))
                    .build()
                if (record.state != AudioRecord.STATE_INITIALIZED) { record.release(); null }
                else PlaybackPump(record, output)
            }.onFailure { Log.w(TAG, "no playback capture", it) }.getOrNull()
        }
    }
}
