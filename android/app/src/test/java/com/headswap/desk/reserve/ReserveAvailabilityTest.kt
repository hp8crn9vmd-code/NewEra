package com.headswap.desk.reserve

import org.junit.Assert.*
import org.junit.Test

class ReserveAvailabilityTest {
    private fun reason(home: Boolean = true, setup: Boolean = false, phone: Boolean = true,
        active: Boolean = false, disconnected: Boolean = true, auto: Boolean = false) =
        ReserveBlock.reason(home, setup, phone, active, disconnected, auto)

    @Test fun readyOnlyWhenAllSafetyConditionsAreSatisfied() {
        assertNull(reason())
        assertEquals(ReserveBlock.PHONE_HOME, reason(home = false))
        assertEquals(ReserveBlock.SETUP, reason(setup = true))
        assertEquals(ReserveBlock.PHONE_ONLY, reason(phone = false))
        assertEquals(ReserveBlock.SESSION, reason(active = true))
        assertEquals(ReserveBlock.CABLE, reason(disconnected = false))
        assertEquals(ReserveBlock.AUTO_CONNECT, reason(auto = true))
    }

    @Test fun sessionAndCableRestrictionsPrecedeAutoConnectRemediation() {
        assertEquals(ReserveBlock.SESSION, reason(active = true, disconnected = false, auto = true))
        assertEquals(ReserveBlock.CABLE, reason(disconnected = false, auto = true))
    }

    @Test fun partiallyFilledReserveIsNotFalselyLabeledFull() {
        assertEquals("Reserve full", ReserveBlock.noSpaceMessage(ReservePolicy.CAPACITY_SECONDS))
        assertEquals("Recharge available at 48 hours or less",
            ReserveBlock.noSpaceMessage(ReservePolicy.CAPACITY_SECONDS - 1))
    }
}
