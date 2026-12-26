package com.headswap.desk.aa

/**
 * Experimental "Music packet size" setting (developer section): into what chunks the bridge cuts music PCM before
 * CarLife MEDIA_DATA. Auto = as Android Auto delivers it (up to CarlifeAudio.MAX_CHUNK). Sizes are multiples of 4 (a
 * stereo PCM16 frame). The bridge reads the value on every music buffer, a change takes effect immediately.
 */
enum class MediaChunk(val bytes: Int?) {
    AUTO(null),
    B4096(4096),
    B2560(2560),
    B2048(2048),
    B1024(1024);

    companion object {
        val DEFAULT = AUTO

        /** By name from prefs; unknown/empty = default. */
        fun parse(key: String?): MediaChunk = values().firstOrNull { it.name == key } ?: DEFAULT
    }
}
