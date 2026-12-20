package com.headswap.desk.reserve

import org.junit.Assert.*
import org.junit.Test

class RewardReceiptTest {
    @Test fun completionBeforeShowCannotCredit() {
        val receipt = RewardReceipt()
        assertFalse(receipt.complete { error("unexpected write") })
    }
    @Test fun completedVideoCreditsOnce() {
        val receipt = RewardReceipt()
        var writes = 0
        assertTrue(receipt.beginShow())
        assertFalse(receipt.beginShow())
        assertTrue(receipt.complete { writes++; true })
        assertFalse(receipt.complete { writes++; true })
        assertEquals(1, writes)
        assertTrue(receipt.credited)
    }
    @Test fun cancelledOrClosedEarlyNeverCredits() {
        val receipt = RewardReceipt()
        assertTrue(receipt.beginShow())
        receipt.cancel()
        assertFalse(receipt.complete { error("unexpected write") })
        assertFalse(receipt.credited)
    }
    @Test fun storageFailureCannotBecomeSuccessFromDuplicateCallback() {
        val receipt = RewardReceipt()
        assertTrue(receipt.beginShow())
        assertFalse(receipt.complete { false })
        assertTrue(receipt.attempted)
        assertFalse(receipt.complete { true })
        assertFalse(receipt.credited)
    }
    @Test fun leaseRejectsConcurrentAttemptsAndStaleRelease() {
        assertTrue(ReserveAdLease.acquire("first"))
        try {
            assertFalse(ReserveAdLease.acquire("second"))
            ReserveAdLease.release("second")
            assertTrue(ReserveAdLease.inUse())
        } finally { ReserveAdLease.release("first") }
        assertFalse(ReserveAdLease.inUse())
        assertTrue(ReserveAdLease.acquire("second"))
        ReserveAdLease.release("second")
    }
}
