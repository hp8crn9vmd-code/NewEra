package com.headswap.desk.aa

/**
 * Even presentation times for a relay that draws on a fixed grid ([CarSettings.steadyPace]). They run a third of a
 * period behind the drawing, so that a drawing that comes a little early or late does not move them. A gap of more than
 * a period starts the grid again.
 */
internal class SteadyClock {
    private var last: Long? = null

    fun next(nowNs: Long, periodNs: Long): Long {
        val due = nowNs - periodNs / 3
        val planned = last?.plus(periodNs)
        val time = if (planned == null || planned > nowNs || due - planned > periodNs) maxOf(due, last?.plus(1_000) ?: due) else planned
        return minOf(time, nowNs).also { last = it }
    }
}
