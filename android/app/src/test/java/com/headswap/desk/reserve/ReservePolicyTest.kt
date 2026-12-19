package com.headswap.desk.reserve

import org.junit.Assert.*
import org.junit.Test

class ReservePolicyTest {
    @Test fun emptyReward() {
        assertEquals(43_200L, ReservePolicy.previewReward(100L, 100L)!!)
    }
    @Test fun fiveRewardsReachCapacity() {
        var balance = 0L
        repeat(5) { balance = ReservePolicy.previewReward(100L + balance, 100L)!! }
        assertEquals(216_000L, balance)
        assertNull(ReservePolicy.previewReward(100L + balance, 100L))
    }
    @Test fun partialCapacityRejected() {
        assertNull(ReservePolicy.previewReward(172_901L, 100L))
        assertEquals(216_000L, ReservePolicy.previewReward(172_900L, 100L)!!)
    }
    @Test fun expiredAndOversizedBalances() {
        assertEquals(0L, ReservePolicy.remaining(99L, 100L))
        assertEquals(216_000L, ReservePolicy.remaining(Long.MAX_VALUE, 100L))
    }
    @Test fun offlineCountdown() {
        assertEquals(43_199L, ReservePolicy.offlineRemaining(43_200L, 1000L, 2000L))
        assertEquals(43_199L, ReservePolicy.offlineRemaining(43_200L, 1000L, 1001L))
        assertEquals(0L, ReservePolicy.offlineRemaining(43_200L, 1000L, 999L))
        assertEquals(0L, ReservePolicy.offlineRemaining(1L, 1000L, 3000L))
    }
}
