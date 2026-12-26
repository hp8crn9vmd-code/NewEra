package com.headswap.desk.aa

/**
 * Experimental "Touch decimation" setting (developer section): how many single MOVEs of one finger the bridge skips
 * before sending to AA. ×2 = every second one goes out (see [TouchDecimator]). An explicit value applies to any HU, off
 * by default. The bridge reads the value on every event.
 */
enum class TouchDecimation(val every: Int) {
    OFF(1),
    X2(2);

    companion object {
        val DEFAULT = OFF

        /** By name from prefs; unknown/empty = default. */
        fun parse(key: String?): TouchDecimation = values().firstOrNull { it.name == key } ?: DEFAULT
    }
}
