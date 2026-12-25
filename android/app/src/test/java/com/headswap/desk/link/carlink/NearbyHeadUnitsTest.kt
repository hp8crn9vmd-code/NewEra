package com.headswap.desk.link.carlink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyHeadUnitsTest {
    @Test fun aUnitIsListedOnceAndLeavesWhenItIsNoLongerHeard() {
        val list = NearbyList<String>(keepMs = 45_000)
        list.found("a", "Car", 0)
        list.found("b", "Other", 1_000)
        list.found("a", "Car again", 40_000)
        assertEquals(listOf("Car again", "Other"), list.units)
        assertFalse(list.expire(46_000))
        assertTrue(list.expire(46_001))
        assertEquals(listOf("Car again"), list.units)
        list.clear()
        assertTrue(list.units.isEmpty())
    }

    @Test fun aUnitWithoutANameIsShownInEnglish() {
        assertEquals("Head unit", NearbyHeadUnits.shownName("Sin nombre"))
        assertEquals("Head unit", NearbyHeadUnits.shownName("  "))
        assertEquals("BYD-1234", NearbyHeadUnits.shownName(" BYD-1234 "))
    }
}
