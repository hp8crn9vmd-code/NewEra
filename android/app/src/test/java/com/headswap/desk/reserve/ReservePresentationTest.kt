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
    @Test fun explainsWhenBothNetworksHaveNoVideo() {
        assertEquals("No video available now · 12 free hours added", ReservePresentation.noVideoMessage(true, null))
        assertEquals("No video available · next free 12 hours in 24 h", ReservePresentation.noVideoMessage(false, 86_400_000L))
        assertEquals("No video available · next free 12 hours in 1 h", ReservePresentation.noVideoMessage(false, 1L))
        assertNull(ReservePresentation.noVideoMessage(false, null))
        assertNull(ReservePresentation.noVideoMessage(false, 0L))
    }
}
