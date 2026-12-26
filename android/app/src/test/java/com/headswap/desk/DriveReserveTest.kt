package com.headswap.desk

import org.junit.Assert.*
import org.junit.Test

class DriveReserveTest {
    @Test fun fiveVideosAndCapacity() {
        var left = 0L
        repeat(5) { left = ReservePolicy.credit(left) }
        assertEquals(108000000L, left)
        assertFalse(ReservePolicy.room(left))
        assertEquals(left, ReservePolicy.credit(left))
        assertFalse(ReservePolicy.room(left - ReservePolicy.STEP + 1))
        assertTrue(ReservePolicy.room(left - ReservePolicy.STEP))
    }

    @Test fun expiryAndContinuation() {
        assertEquals(0L, ReservePolicy.balance(800L, 900L))
        assertEquals(100L, ReservePolicy.balance(1000L, 900L))
        assertFalse(ReservePolicy.canStart(false, false, false, 0))
        assertTrue(ReservePolicy.canStart(false, true, false, 0))
        assertFalse(ReservePolicy.canStart(false, false, true, 900))
        assertTrue(ReservePolicy.canStart(false, false, false, 900))
    }

    @Test fun oneGrantPerAdEvenAfterClose() {
        val first = VideoReceipt()
        val second = VideoReceipt()
        assertTrue(first.claim())
        assertFalse(first.claim())
        assertTrue(second.claim())
    }
}
