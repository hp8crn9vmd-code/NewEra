package com.headswap.desk.reserve

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdkLogTailTest {
    @Test fun keepsOnlyInMobiTagsAndRedactsIdentifiers() {
        val lines = sequenceOf(
            "I/DriveReserveAds: InMobi: No video · NO_FILL · trying Start.io",
            "D/InMobi: Fetching an Interstitial ad for placement id: 10000947115",
            "D/InMobi: Publisher device Id is 3f2a9c1e-1b2c-4d5e-8f90-123456789abc",
            "D/InMobi: Publisher device Id is 3f2a9c1e-1b2c-4d5e-8f90-123456789abc",
            "E/InMobiInterstitial: Failed to fetch ad for placement id: 10000947115, reason phrase available in onAdLoadFailed. Ad request successful but no ad served.",
            "D/StartAppSDK: unrelated line",
        )
        val picked = SdkLogTail.select(lines)
        assertEquals(3, picked.size)
        assertEquals("Fetching an Interstitial ad for placement id: [redacted]", picked[0])
        assertEquals("Publisher device Id is [redacted]", picked[1])
        assertTrue(picked[2].endsWith("Ad request successful but no ad served."))
        assertFalse(picked.any { "10000947115" in it || "3f2a9c1e" in it })
    }

    @Test fun keepsOnlyTheLastTenLines() {
        val picked = SdkLogTail.select((1..15).asSequence().map { "D/InMobi: step $it" })
        assertEquals((6..15).map { "step $it" }, picked)
    }
}
