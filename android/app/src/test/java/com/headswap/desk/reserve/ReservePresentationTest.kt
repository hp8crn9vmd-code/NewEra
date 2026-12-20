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
}
