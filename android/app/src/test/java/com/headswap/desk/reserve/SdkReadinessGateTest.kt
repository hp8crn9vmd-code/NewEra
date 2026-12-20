package com.headswap.desk.reserve

import org.junit.Assert.*
import org.junit.Test

class SdkReadinessGateTest {
    @Test fun onlyOneInitializationAndNoRequestBeforeCallback() {
        val gate = SdkReadinessGate()
        assertFalse(gate.canRequest())
        val token = gate.begin()!!
        assertEquals(SdkReadinessGate.State.WAITING, gate.state)
        assertNull(gate.begin())
        assertFalse(gate.canRequest())
        assertFalse(gate.ready(token + 1))
        assertTrue(gate.ready(token))
        assertTrue(gate.canRequest())
        assertFalse(gate.ready(token))
        assertNull(gate.begin())
    }

    @Test fun failedPartialInitializationCannotBeRevivedByLateCallback() {
        val gate = SdkReadinessGate()
        val token = gate.begin()!!
        gate.fail(token)
        assertEquals(SdkReadinessGate.State.FAILED, gate.state)
        assertFalse(gate.ready(token))
        assertNull(gate.begin())
        assertFalse(gate.canRequest())
    }
}
