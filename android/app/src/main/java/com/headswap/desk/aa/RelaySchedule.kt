package com.headswap.desk.aa

/**
 * When the picture has to be looked at again although no new one came. A picture that moves needs nobody to look, and a
 * still one is repeated every [idleNs]; a fixed clock of 20 ms woke the processor 50 times a second for both.
 */
internal class RelaySchedule(private val idleNs: Long) {
    enum class Due { TRANSITION, HELD, IDLE }

    /** What is due at [now], or null if nothing is. [held]: the gate kept the last picture back. */
    fun due(now: Long, transition: Boolean, held: Boolean, lastDraw: Long, lastFresh: Long, period: Long): Due? = when {
        transition -> Due.TRANSITION
        now - lastDraw >= idleNs -> Due.IDLE
        held && now - lastFresh >= period -> Due.HELD
        else -> null
    }

    /** Milliseconds until the next look, never 0. */
    fun waitMs(now: Long, transition: Boolean, held: Boolean, lastDraw: Long, lastFresh: Long, period: Long): Long {
        if (transition) return TRANSITION_MS
        var at = lastDraw + idleNs
        if (held) at = minOf(at, lastFresh + period)
        // Due, but the gate said no: it opens soon.
        return if (at <= now) RETRY_MS else (at - now + 999_999) / 1_000_000
    }

    private companion object {
        const val TRANSITION_MS = 20L
        const val RETRY_MS = 20L
    }
}
