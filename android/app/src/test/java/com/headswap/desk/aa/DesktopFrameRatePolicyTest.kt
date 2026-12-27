package com.headswap.desk.aa

import org.junit.Assert.*
import org.junit.Test

class DesktopFrameRatePolicyTest {
    @Test fun sustainedCongestionReducesRateThenRecoversWithinHuLimit() {
        val policy = DesktopFrameRatePolicy().apply { reset(60) }
        for (now in 0L..7000L step 100) policy.update(now, 250.0, 60)
        assertEquals(10, policy.current)
        for (now in 7100L..100000L step 100) policy.update(now, 0.0, 45)
        assertEquals(45, policy.current)
    }
    @Test fun briefIdrBurstDoesNotOscillate() {
        val policy = DesktopFrameRatePolicy().apply { reset(30) }
        policy.update(0, 500.0, 30)
        policy.update(200, 500.0, 30)
        policy.update(300, 0.0, 30)
        assertEquals(30, policy.current)
    }
    @Test fun thermalOrHuCapIsImmediateAndRecoveryHasHysteresis() {
        val policy = DesktopFrameRatePolicy().apply { reset(60) }
        assertEquals(15, policy.update(0, 0.0, 15))
        assertNull(policy.update(1000, 0.0, 60))
        assertNull(policy.update(2000, 0.0, 60))
        assertEquals(20, policy.update(9000, 0.0, 60))
    }
    @Test fun aSlowEncoderGetsFewerPicturesAndARateThatWasTooMuchIsTriedLaterAndLater() {
        val policy = DesktopFrameRatePolicy().apply { reset(30) }
        // An encoder that manages 24 pictures a second and falls behind with 30.
        val raises = mutableListOf<Long>()
        for (now in 0L..200_000L step 100) policy.update(now, 0.0, 30, pictureAgeMs = if (policy.current > 24) 400 else 90)
            ?.let { if (it == 30) raises += now }
        assertEquals(24, DesktopFrameRatePolicy().apply { reset(30); for (now in 0L..600L step 100) update(now, 0.0, 30, pictureAgeMs = 400) }.current)
        val waits = raises.zipWithNext { a, b -> b - a }
        assertTrue("$raises", waits.size >= 4 && waits.take(3).zipWithNext().all { (a, b) -> b > a * 1.8 })
        assertTrue("and never gives up: $raises", waits.all { it <= 66_000 })
    }
    @Test fun theWaitForTheNextTurnIsNotASlowEncoder() {
        val policy = DesktopFrameRatePolicy().apply { reset(30) }
        for (now in 0L..3_000L step 100) policy.update(now, 500.0, 30)
        assertEquals(15, policy.current)
        // At 15 a second a picture may wait 130 ms for its turn. The rate must come back all the same.
        for (now in 3_100L..60_000L step 100) policy.update(now, 0.0, 30, pictureAgeMs = 2_000L / policy.current + 60)
        assertEquals(30, policy.current)
    }
    @Test fun anEncoderThatAlwaysHoldsFourPicturesDoesNotStayAtTheLowestRate() {
        val policy = DesktopFrameRatePolicy().apply { reset(30) }
        for (now in 0L..9_000L step 100) policy.update(now, 500.0, 30, pictureAgeMs = 4_000L / policy.current)
        assertEquals(10, policy.current)
        for (now in 9_100L..90_000L step 100) policy.update(now, 0.0, 30, pictureAgeMs = 4_000L / policy.current)
        assertEquals(30, policy.current)
    }
    @Test fun overflowReducesProducerRateAndResetForgetsPreviousTransport() {
        val policy = DesktopFrameRatePolicy().apply { reset(30) }
        assertEquals(24, policy.update(0, 0.0, 30, true))
        assertNull(policy.update(100, 0.0, 30, true))
        policy.reset(3)
        for (now in 0L..10000L step 100) policy.update(now, 500.0, 3, true)
        assertEquals(3, policy.current)
    }
}
