package com.headswap.desk.reserve

import org.junit.Assert.*
import org.junit.Test

class ReserveConnectionPolicyTest {
    @Test fun standardReleaseDoesNotDependOnTestReserve() {
        assertTrue(ReserveConnectionPolicy.mayStart(false, 0, false))
    }

    @Test fun labBlocksEveryNewConnectionAtZero() {
        assertFalse(ReserveConnectionPolicy.mayStart(true, 0, false))
        assertFalse(ReserveConnectionPolicy.mayStart(true, -1, false))
    }

    @Test fun completedRewardEnablesNewConnection() {
        val reward = ReservePolicy.previewReward(0, 0)!!
        assertEquals(43_200L, reward)
        assertTrue(ReserveConnectionPolicy.mayStart(true, reward, false))
    }

    @Test fun expiringReserveDoesNotEndAnEstablishedSession() {
        assertTrue(ReserveConnectionPolicy.mayStart(true, 0, true))
        assertFalse(ReserveConnectionPolicy.mayStart(true, 0, false))
    }

    @Test fun lowestPositiveBalanceAndExpiredCountdown() {
        assertTrue(ReserveConnectionPolicy.mayStart(true, 1, false))
        val expired = ReservePolicy.offlineRemaining(1, 1_000, 2_000)
        assertFalse(ReserveConnectionPolicy.mayStart(true, expired, false))
    }
}
