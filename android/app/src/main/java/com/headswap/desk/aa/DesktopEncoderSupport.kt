package com.headswap.desk.aa

import android.media.MediaCodecInfo
import android.media.MediaCodecList

/** Codec declarations are checked before allocating a desktop producer; no geometry/FPS fallback. */
object DesktopEncoderSupport {
    private const val MIME = "video/avc"

    internal data class Candidate(val name: String, val supports: (Int, Int, Int, Int) -> Boolean)

    internal fun select(candidates: List<Candidate>, width: Int, height: Int, fps: Int, bitrate: Int): String {
        DesktopGeometryPolicy.requireDimensions(width, height)
        require(fps in 1..DesktopVideoQuality.MAX_FPS) { "Desktop frame rate must be between 1 and 60 fps" }
        require(bitrate > 0)
        return candidates.firstOrNull { runCatching { it.supports(width, height, fps, bitrate) }.getOrDefault(false) }?.name
            ?: throw IllegalArgumentException("The phone doesn't support AVC encoding at ${width}×$height and $fps fps. Choose a smaller size or frame rate")
    }

    fun requireSupported(width: Int, height: Int, fps: Int) {
        encoderName(width, height, fps, DesktopVideoQuality.BITRATE_CEILING_BPS)
    }

    /** For the choices of the user. A slow rate is enough to tell whether the phone knows this size at all. */
    fun encodes(width: Int, height: Int): Boolean =
        runCatching { encoderName(width, height, 15, PictureQuality.SMOOTH.mbps * 1_000_000) }.isSuccess

    internal fun encoderName(width: Int, height: Int, fps: Int, bitrate: Int): String = select(
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter {
            it.isEncoder && it.supportedTypes.any { type -> type.equals(MIME, ignoreCase = true) }
        }.map { info -> Candidate(info.name) { w, h, rate, bps -> supports(info, w, h, rate, bps) } },
        width, height, fps, bitrate,
    )

    internal fun requireSupported(info: MediaCodecInfo, width: Int, height: Int, fps: Int, bitrate: Int) {
        select(listOf(Candidate(info.name) { w, h, rate, bps -> supports(info, w, h, rate, bps) }),
            width, height, fps, bitrate)
    }

    private fun supports(info: MediaCodecInfo, width: Int, height: Int, fps: Int, bitrate: Int): Boolean {
        val capabilities = info.getCapabilitiesForType(MIME)
        if (MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface !in capabilities.colorFormats) return false
        val video = capabilities.videoCapabilities ?: return false
        return video.areSizeAndRateSupported(width, height, fps.toDouble()) && video.bitrateRange.contains(bitrate)
    }
}
