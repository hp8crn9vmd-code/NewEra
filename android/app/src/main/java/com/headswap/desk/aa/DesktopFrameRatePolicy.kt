package com.headswap.desk.aa

/**
 * Input-side rate control. Encoded reference frames are never discarded to lower FPS. It answers to a head unit that
 * reads too slowly and to a phone that encodes too slowly (HSD): then fewer pictures come sooner. A rate that was too
 * much right after a raise is tried again later and later, not every eight seconds.
 */
internal class DesktopFrameRatePolicy {
    private var congestedSince: Long? = null
    private var clearSince: Long? = null
    private var lastChange: Long? = null
    private var raisedAt: Long? = null
    private var calm = CALM_MS
    @Volatile var current = 30
        private set

    @Synchronized fun reset(maximum: Int) {
        current = maximum.coerceIn(1, 60)
        congestedSince = null
        clearSince = null
        lastChange = null
        raisedAt = null
        calm = CALM_MS
    }

    @Synchronized fun update(nowMs: Long, backlogMs: Double, maximum: Int, overflow: Boolean = false, pictureAgeMs: Long = 0): Int? {
        val limit = maximum.coerceIn(1, 60)
        if (current > limit) return change(limit, nowMs)
        if (!backlogMs.isFinite() || backlogMs < 0) return null
        // A part of the age is the wait for the next turn at this rate, and an encoder may always hold a few pictures: both
        // grow as the rate falls. So the age counts only while fewer pictures can help, and does not hold a low rate down.
        val behind = current > SLOW_ENOUGH && pictureAgeMs - 2_000 / current >= 150
        if (overflow || backlogMs >= 150 || behind) {
            clearSince = null
            val since = congestedSince ?: nowMs.also { congestedSince = it }
            if ((overflow || nowMs - since >= 500) && (lastChange == null || nowMs - lastChange!! >= 1000)) {
                val lower = STEPS.lastOrNull { it < current } ?: minOf(10, limit)
                if (lower < current) {
                    calm = if (raisedAt?.let { nowMs - it < TRIED_MS } == true) minOf(calm * 2, CALM_LONGEST_MS) else CALM_MS
                    raisedAt = null
                    return change(lower, nowMs)
                }
            }
        } else {
            congestedSince = null
            if (backlogMs <= 50 && pictureAgeMs - 4_000 / current <= 100) {
                val since = clearSince ?: nowMs.also { clearSince = it }
                if (nowMs - since >= calm && (lastChange == null || nowMs - lastChange!! >= calm)) {
                    val higher = minOf(limit, STEPS.firstOrNull { it > current } ?: limit)
                    if (higher > current) {
                        raisedAt = nowMs
                        return change(higher, nowMs)
                    }
                }
            } else clearSince = null
        }
        return null
    }

    private fun change(value: Int, nowMs: Long): Int {
        current = value
        lastChange = nowMs
        congestedSince = null
        clearSince = null
        return value
    }

    companion object {
        private val STEPS = intArrayOf(10, 15, 20, 24, 30, 45, 60)
        private const val SLOW_ENOUGH = 15
        private const val CALM_MS = 8_000L
        private const val CALM_LONGEST_MS = 64_000L
        private const val TRIED_MS = 10_000L
    }
}
