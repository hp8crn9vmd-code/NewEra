package com.headswap.desk.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FullscreenRoomTest {
    private val room = FullscreenRoom()
    private var now = 10_000L
    private fun look(vararg answers: Boolean?): Boolean {
        for (answer in answers) { now += FullscreenRoom.POLL_MS; room.look(answer, now) }
        return room.full
    }

    @Test fun aFilmThatGoesToTheWholeScreenGetsIt() {
        assertFalse(look(false, false))
        assertFalse("One look may fall between two pages", look(true))
        assertTrue(look(true))
        assertTrue(look(true, true, true, true))
        assertFalse("Back in the list of films", look(false))
    }

    @Test fun anAppThatNeverShowsTheBarsLeavesTheDriverTheWayBack() {
        assertFalse(look(true, true, true, true, true))
        room.choose(true, now)
        assertTrue("By hand it may", look(true, true, true, true, true))
    }

    @Test fun theBarsThatFlashWhileTheAppTakesItsNewSizeAreNotTheEnd() {
        look(false, true, true)
        assertTrue(look(false))
        assertTrue(look(true, true, true))
    }

    @Test fun theBarStaysOnceTheDriverTookItBack() {
        look(false, true, true)
        room.choose(false, now)
        assertFalse(look(true, true, true, true, true, true))
        assertFalse("The film ended", look(false))
        assertTrue("The next film", look(true, true))
    }

    @Test fun whatTheDriverChoseIsNotTakenByALook() {
        look(false, false, false, false)
        room.choose(true, now)
        assertTrue(look(false, false, false, false, false, null, null))
        room.reset()
        assertFalse(room.full)
    }

    @Test fun whereAndroidDoesNotTellTheBarStays() {
        assertFalse(look(null, null, null))
        look(false, true, true)
        now += 5_000
        assertFalse(look(null))
    }

    @Test fun theStepsOfAnAppLeadUpAndDown() {
        assertEquals(AppScale.LARGER, SizeSteps.app(null, larger = true))
        assertEquals(AppScale.LARGEST, SizeSteps.app(AppScale.LARGER, larger = true))
        assertFalse(SizeSteps.canApp(AppScale.LARGEST, larger = true))
        assertNull(SizeSteps.app(AppScale.LARGER, larger = false))
        assertEquals(AppScale.SMALLER, SizeSteps.app(null, larger = false))
        assertEquals(AppScale.SMALL, SizeSteps.app(AppScale.SMALL, larger = false))
        assertEquals("Finer symbols have the size of the screen", AppScale.LARGER, SizeSteps.app(AppScale.FINER, larger = true))
    }

    @Test fun theStepsOfTheBarEndAtItsSmallestAndLargestSize() {
        assertEquals(BarSize.LARGER, SizeSteps.bar(BarSize.NORMAL, larger = true))
        assertEquals(BarSize.LARGEST, SizeSteps.bar(BarSize.LARGEST, larger = true))
        assertFalse(SizeSteps.canBar(BarSize.SMALL, larger = false))
        assertEquals(BarSize.NORMAL, BarSize.of(77))
    }

    @Test fun theStepsOfEverythingMeetTheSameSizesBothWays() {
        assertEquals(136, SizeSteps.dpi(128, larger = true))
        assertEquals(128, SizeSteps.dpi(136, larger = false))
        assertEquals(144, SizeSteps.dpi(139, larger = true))
        assertEquals(136, SizeSteps.dpi(139, larger = false))
        assertEquals(96, SizeSteps.dpi(96, larger = false))
        assertFalse(SizeSteps.canDpi(96, larger = false))
        assertEquals(640, SizeSteps.dpi(640, larger = true))
    }
}
