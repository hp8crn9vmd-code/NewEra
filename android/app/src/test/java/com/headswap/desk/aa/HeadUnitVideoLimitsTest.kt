package com.headswap.desk.aa

import org.junit.Assert.*
import org.junit.Test

class HeadUnitVideoLimitsTest {
    private fun of(channel: String) = checkNotNull(HeadUnitVideoLimits.of(channel))

    @Test fun anUnknownHeadUnitHasNoLimits() {
        for (channel in listOf(null, "", "20832125", "20082122")) assertNull(HeadUnitVideoLimits.of(channel))
    }

    @Test fun headUnitsThatJoinPiecesTakeAFrameOfAnySize() {
        for (channel in listOf("20622111", "20362105")) {
            val limits = of(channel)
            assertTrue(limits.joinsPieces)
            assertEquals(15_000, limits.messageBytes)
            assertNull(limits.rejects(400_000, true, limits.ceilingBps))
            assertNull(limits.afterKeyFrame(400_000, limits.ceilingBps))
        }
    }

    @Test fun rangeRoverGetsNoFrameAboveTheMessageLimit() {
        val limits = of("21110001")
        for (key in listOf(true, false)) {
            assertNull(limits.rejects(15_000, key, 500_000))
            assertEquals(350_000, limits.rejects(15_001, key, 500_000))
        }
        assertEquals("not below its floor", 150_000, limits.rejects(20_000, true, 160_000))
        assertEquals(46, limits.keyFrameQpMin)
    }

    @Test fun hondaXrvKeepsKeyFramesAwayFromTheSizeThatResetsItsUsb() {
        val limits = of("20772122")
        assertNull(limits.afterKeyFrame(450_000, 6_000_000))
        assertEquals(4_500_000, limits.afterKeyFrame(450_001, 6_000_000))
        assertNull(limits.rejects(580_000, true, 6_000_000))
        assertEquals(4_500_000, limits.rejects(580_001, true, 6_000_000))
        assertNull("only key frames", limits.rejects(580_001, false, 6_000_000))
        assertEquals("a bitrate that is low already is never raised", 700_000, limits.rejects(580_001, true, 700_000))
    }

    @Test fun theBitratePolicyReachesALimitBelowItsUsualFloor() {
        val limits = of("21110001")
        val policy = DesktopVideoQuality.bitratePolicy(BitrateProfile.USB, 8_000_000)
        policy.lowerFloor(limits.floorBps)
        assertTrue(policy.lowerCeiling(limits.ceilingBps))
        assertEquals(500_000, policy.current)
        assertTrue(policy.lowerCeiling(150_000))
        assertEquals(150_000, policy.current)
        policy.lowerFloor(900_000)
        assertEquals("a floor is only lowered", 150_000, policy.floorBps)
    }

    @Test fun whatAHeadUnitNeededIsKeptForTheNextConnection() {
        val limits = HeadUnitVideoLimits("test", ceilingBps = 6_000_000)
        assertEquals(6_000_000, LearnedCeilings.of(limits))
        LearnedCeilings.remember(limits, 3_000_000)
        LearnedCeilings.remember(limits, 4_000_000)
        assertEquals(3_000_000, LearnedCeilings.of(limits))
    }
}
