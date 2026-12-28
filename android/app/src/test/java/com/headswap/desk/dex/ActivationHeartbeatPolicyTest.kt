package com.headswap.desk.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivationHeartbeatPolicyTest {
    @Test fun theFirstSignsComeQuicklyAndThenItGetsQuiet() {
        assertTrue(ActivationHeartbeatPolicy.everyMs(0) <= 500)
        assertTrue(ActivationHeartbeatPolicy.everyMs(14_999) <= 500)
        assertEquals(ActivationHeartbeatPolicy.STEADY_MS, ActivationHeartbeatPolicy.everyMs(15_000))
        assertEquals(12, ActivationHeartbeatPolicy.TURNS_A_MINUTE)
    }
}
