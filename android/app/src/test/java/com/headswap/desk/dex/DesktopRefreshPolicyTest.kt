package com.headswap.desk.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopRefreshPolicyTest {
    @Test fun transitionalStatesRefreshFast() {
        assertEquals(DesktopRefreshPolicy.TRANSITIONAL_MS, DesktopRefreshPolicy.delayMs(transitional = true))
    }

    @Test fun steadyStatesRefreshSlowerButStillWithinASecond() {
        val steady = DesktopRefreshPolicy.delayMs(transitional = false)
        assertTrue(steady > DesktopRefreshPolicy.TRANSITIONAL_MS)
        assertTrue(steady <= 1_000L)
    }
}
