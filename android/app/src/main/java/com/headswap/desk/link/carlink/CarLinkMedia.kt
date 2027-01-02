package com.headswap.desk.link.carlink

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat

/** Separates SPS/PPS from the picture: the CarLink module takes them on their own and repeats them before every key frame. */
internal object CarLinkH264 {
    class Parts(val config: ByteArray, val frame: ByteArray)

    fun split(annexB: ByteArray): Parts {
        var pos = 0
        while (pos < annexB.size) {
            val header = startCode(annexB, pos)
            // Not at a start code: treat the rest as picture data rather than guess.
            if (header == 0 || pos + header >= annexB.size) break
            val type = annexB[pos + header].toInt() and 0x1F
            if (type != 7 && type != 8) break
            pos = nextStartCode(annexB, pos + header)
        }
        return Parts(annexB.copyOfRange(0, pos), annexB.copyOfRange(pos, annexB.size))
    }

    private fun startCode(b: ByteArray, at: Int): Int = when {
        at + 3 < b.size && b[at] == ZERO && b[at + 1] == ZERO && b[at + 2] == ZERO && b[at + 3] == ONE -> 4
        at + 2 < b.size && b[at] == ZERO && b[at + 1] == ZERO && b[at + 2] == ONE -> 3
        else -> 0
    }

    private fun nextStartCode(b: ByteArray, from: Int): Int {
        for (i in from until b.size) if (startCode(b, i) != 0) return i
        return b.size
    }

    private const val ZERO: Byte = 0
    private const val ONE: Byte = 1
}

/** ADTS header (no CRC) for one AAC-LC packet, 48 kHz stereo. */
internal fun adtsHeader(payloadBytes: Int): ByteArray {
    val length = payloadBytes + 7
    require(length < 8192)
    return byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x4C, (0x80 or (length ushr 11)).toByte(),
        (length ushr 3).toByte(), (((length and 7) shl 5) or 0x1F).toByte(), 0xFC.toByte())
}

/** Desktop PCM (48 kHz stereo PCM16) to AAC-LC with ADTS headers. Used by the writer thread only. */
internal class CarLinkAac(private val emit: (packet: ByteArray, ptsUs: Long) -> Unit) : AutoCloseable {
    private val info = MediaCodec.BufferInfo()
    private val codec = runCatching { encoder(BIT_RATE) }.getOrElse { encoder(SAFE_BIT_RATE) }

    private fun encoder(bitRate: Int): MediaCodec {
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            val limit = codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_AUDIO_AAC).audioCapabilities?.bitrateRange
            codec.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, limit?.clamp(bitRate) ?: bitRate)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            return codec
        } catch (e: Exception) {
            codec.release()
            throw e
        }
    }

    fun write(pcm: ByteArray, ptsUs: Long) {
        var offset = 0
        var misses = 0
        while (offset < pcm.size) {
            drain()
            val slot = codec.dequeueInputBuffer(10_000)
            if (slot < 0) {
                check(++misses < 100) { "AAC encoder accepts no input" }
                continue
            }
            val input = checkNotNull(codec.getInputBuffer(slot)).apply { clear() }
            val count = minOf(input.remaining(), pcm.size - offset) and 3.inv()
            check(count > 0)
            input.put(pcm, offset, count)
            codec.queueInputBuffer(slot, 0, count, ptsUs + offset / 4 * 1_000_000L / RATE, 0)
            offset += count
        }
        drain()
    }

    private fun drain() {
        while (true) {
            val slot = codec.dequeueOutputBuffer(info, 0)
            if (slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
            if (slot < 0) return
            val packet = try {
                ByteArray(info.size).also { bytes ->
                    checkNotNull(codec.getOutputBuffer(slot)).apply { position(info.offset); get(bytes) }
                }
            } finally { codec.releaseOutputBuffer(slot, false) }
            if (packet.isNotEmpty() && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0)
                emit(adtsHeader(packet.size) + packet, info.presentationTimeUs)
        }
    }

    override fun close() { codec.release() }

    private companion object {
        const val RATE = 48_000
        /** Hard to tell from the original, and still a thirtieth of the picture. */
        const val BIT_RATE = 256_000
        const val SAFE_BIT_RATE = 128_000
    }
}
