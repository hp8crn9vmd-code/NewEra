package com.headswap.desk.reserve

import org.junit.Assert.*
import org.junit.Test
import com.headswap.desk.reserve.ReservePresentation.Action

class ReservePresentationTest {
    private val empty = ReserveSnapshot(0L, true, true)
    @Test fun checksExactCapacityBoundary() {
        assertTrue(ReserveSnapshot(172800000L, true, true).canRecharge)
        assertFalse(ReserveSnapshot(172800001L, true, true).canRecharge)
        assertEquals(Action.UNAVAILABLE, ReservePresentation.state(ReserveSnapshot(172800001L, true, true), null, false, "").action)
        assertFalse(ReserveSnapshot(0L, false, true).canRecharge)
        assertFalse(ReserveSnapshot(0L, true, false).canRecharge)
    }
    @Test fun providesOneActionForEveryState() {
        assertEquals(Action.WATCH, ReservePresentation.state(empty, null, false, "Ready").action)
        assertEquals(Action.DISABLE_AUTO, ReservePresentation.state(empty, ReserveBlock.AUTO_CONNECT, false, "").action)
        assertEquals(Action.UNAVAILABLE, ReservePresentation.state(empty, ReserveBlock.SESSION, false, "").action)
        assertEquals(Action.CANCEL, ReservePresentation.state(empty, ReserveBlock.SESSION, true, "Loading").action)
        assertEquals("Loading", ReservePresentation.state(empty, null, true, "Loading").message)
    }

    @Test fun meterFillsOneSegmentPerRewardAndClampsCapacity() {
        val segments = 0 until ReserveMeter.segmentCount
        val reward = ReservePolicy.REWARD_SECONDS

        val emptyMeter = ReserveMeter(-1)
        assertEquals(0, emptyMeter.percentage)
        assertEquals(List(5) { 0f }, segments.map(emptyMeter::fill))

        val threeRewards = ReserveMeter(3 * reward)
        assertEquals(60, threeRewards.percentage)
        assertEquals(listOf(1f, 1f, 1f, 0f, 0f), segments.map(threeRewards::fill))

        val partial = ReserveMeter(3 * reward + reward / 2)
        assertEquals(70, partial.percentage)
        assertEquals(listOf(1f, 1f, 1f, .5f, 0f), segments.map(partial::fill))

        val full = ReserveMeter(ReservePolicy.CAPACITY_SECONDS + reward)
        assertEquals(100, full.percentage)
        assertEquals(List(5) { 1f }, segments.map(full::fill))
    }
}
