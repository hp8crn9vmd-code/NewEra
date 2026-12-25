package com.headswap.desk.reserve

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalReserveClockTest {
    private fun remaining(boot: Int, elapsed: Long, wall: Long) =
        LocalReserveClock.remaining(43200000L, 5, 10000L, 100000L, boot, elapsed, wall)

    @Test fun sameBootUsesElapsedTime() {
        assertEquals(43199000L, remaining(5, 11000L, 100000L))
        assertEquals(43199000L, remaining(5, 11000L, 1L))
        assertEquals(43199000L, remaining(5, 11000L, Long.MAX_VALUE))
    }
    @Test fun rebootUsesConservativeElapsedEstimate() {
        assertEquals(43190000L, remaining(6, 1000L, 110000L))
        assertEquals(43180000L, remaining(6, 20000L, 110000L))
    }
    @Test fun rollbackRejected() {
        assertEquals(0L, remaining(4, 11000L, 110000L))
        assertEquals(0L, remaining(5, 9999L, 110000L))
        assertEquals(0L, remaining(6, 1000L, 99999L))
    }
    @Test fun freeGrantOncePerDay() {
        val day = LocalReserveClock.FREE_INTERVAL_MS
        fun wait(boot: Int, elapsed: Long, wall: Long) =
            LocalReserveClock.freeWait(5, 10000L, 100000L, boot, elapsed, wall)
        assertEquals(day, wait(5, 10000L, 100000L))
        assertEquals(1L, wait(5, 10000L + day - 1, 100000L))
        assertEquals(0L, wait(5, 10000L + day, 100000L))
        // Moving the date forward without a reboot gives nothing.
        assertEquals(day - 1000L, wait(5, 11000L, 100000L + 10 * day))
        assertEquals(day - 1000L, wait(6, 1000L, 101000L))
        assertEquals(0L, wait(6, 1000L, 100000L + day))
        // Clock set back or restored state: wait, never grant.
        assertEquals(day, wait(6, 1000L, 99999L))
        assertEquals(day, wait(5, 9999L, 100000L + day))
        assertEquals(day, wait(4, 10000L + day, 100000L + day))
    }
    @Test fun expiryAndInvalidInput() {
        assertEquals(0L, remaining(5, 43210000L, 100000L))
        assertEquals(0L, remaining(-1, 1000L, 110000L))
        assertEquals(0L, LocalReserveClock.remaining(216000001L, 5, 0, 0, 5, 0, 0))
    }
}
