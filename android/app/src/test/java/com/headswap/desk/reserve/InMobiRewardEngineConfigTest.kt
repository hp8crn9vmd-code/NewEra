package com.headswap.desk.reserve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InMobiRewardEngineConfigTest {
    @Test fun publisherIdentifiersAreConfigured() {
        // A wrong account ID fails InMobi initialization on every phone; catch typos at build time.
        assertTrue(Regex("^[0-9a-f]{32}$").matches(InMobiRewardEngine.ACCOUNT_ID))
        assertEquals(10000947115L, InMobiRewardEngine.PLACEMENT_ID)
        assertTrue(InMobiRewardEngine.ENABLED)
    }
}
