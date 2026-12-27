package com.headswap.desk.aa

import org.junit.Assert.*
import org.junit.Test

class SteadyClockTest {
    private val period = 1_000_000_000L / 30

    @Test fun drawingAFewMillisecondsEarlyOrLateGivesEvenTimes() {
        val clock = SteadyClock()
        var before: Long? = null
        for (i in 0 until 300) {
            val now = 5_000_000_000L + i * period + longArrayOf(0, 6_000_000, -7_000_000, 2_000_000)[i % 4]
            val time = clock.next(now, period)
            assertTrue("never from the future", time <= now)
            before?.let { assertEquals("frame $i", period, time - it) }
            before = time
        }
    }

    @Test fun aGapOrAnotherRateStartsTheGridAgainAndNeverGoesBack() {
        val clock = SteadyClock()
        var last = clock.next(5_000_000_000L, period)
        val afterGap = 5_500_000_000L
        val resumed = clock.next(afterGap, period)
        assertTrue(resumed in afterGap - period..afterGap)
        last = resumed
        for (i in 1..50) {
            val slow = period * 2
            val time = clock.next(afterGap + i * slow, slow)
            assertTrue(time > last)
            assertTrue(afterGap + i * slow - time < slow * 2)
            last = time
        }
    }
}
