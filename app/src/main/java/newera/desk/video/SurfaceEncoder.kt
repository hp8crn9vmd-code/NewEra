package newera.desk.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.util.Log
import android.view.Surface
import carlife.phone.sdk.Output
import kotlin.concurrent.thread

/**
 * An AVC encoder whose input is a Surface (the head-unit display renders into it) and whose output goes to one
 * SDK [Output]. A new Output (format change, reconnect) gets a new encoder; the display just moves to its surface.
 */
class SurfaceEncoder(private val output: Output, private val maxBitrate: Int) : AutoCloseable {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    val surface: Surface
    @Volatile private var running = true
    private var bitrate = currentBitrate()
    private val drain: Thread

    init {
        val f = output.format
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, f.width, f.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, f.fps.coerceIn(1, 60))
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
            setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel31)
            // A still desktop produces no new frames; repeat the last one so the head unit keeps a live stream.
            setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000L)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
        }
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (e: Exception) {
            // Some encoders refuse an explicit level; let them choose.
            format.removeKey(MediaFormat.KEY_LEVEL)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
        surface = codec.createInputSurface()
        codec.start()
        drain = thread(name = "newera-encoder", isDaemon = true) { drainLoop() }
    }

    fun requestKeyFrame() {
        if (running) runCatching {
            codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        }
    }

    private fun currentBitrate() = minOf(output.targetBitrate, maxBitrate).coerceAtLeast(500_000)

    private fun drainLoop() {
        val info = MediaCodec.BufferInfo()
        try {
            while (running && output.active) {
                followBitrate()
                val index = codec.dequeueOutputBuffer(info, 50_000)
                if (index < 0) continue
                val buffer = codec.getOutputBuffer(index)
                if (buffer != null && info.size > 0) {
                    val data = ByteArray(info.size)
                    buffer.position(info.offset)
                    buffer.get(data)
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) output.configure(data)
                    else output.video(data, info.presentationTimeUs.coerceAtLeast(0),
                        info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0)
                }
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        } catch (e: IllegalStateException) {
            if (running) Log.w(TAG, "encoder stopped", e)
        }
    }

    /** Bandwidth-adaptive bitrate: the SDK lowers targetBitrate when the link slows down. */
    private fun followBitrate() {
        val wanted = currentBitrate()
        if (wanted == bitrate) return
        bitrate = wanted
        runCatching { codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, wanted) }) }
    }

    override fun close() {
        if (!running) return
        running = false
        runCatching { drain.join(500) }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        surface.release()
    }

    companion object { private const val TAG = "NewEraEncoder" }
}
