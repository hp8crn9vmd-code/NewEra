package com.headswap.desk.desktop

import com.headswap.desk.desktop.AppPlacement.PATIENCE_MS
import com.headswap.desk.desktop.AppPlacement.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppPlacementTest {
    @Test fun `an app in front of the car screen is open at once`() {
        assertEquals(Step.OPENED, AppPlacement.step(2, 0, lastWay = false))
        assertEquals(Step.OPENED, AppPlacement.step(2, PATIENCE_MS * 2, lastWay = true))
    }

    @Test fun `a slow app gets time`() {
        for (state in listOf(0, 1, -1, null)) {
            assertEquals(Step.WAIT, AppPlacement.step(state, 0, lastWay = false))
            assertEquals(Step.WAIT, AppPlacement.step(state, PATIENCE_MS - 1, lastWay = true))
        }
    }

    @Test fun `an app that did not come is started the other way, then reported`() {
        assertEquals(Step.OTHER_WAY, AppPlacement.step(0, PATIENCE_MS, lastWay = false))
        assertEquals(Step.FAILED, AppPlacement.step(0, PATIENCE_MS, lastWay = true))
    }

    @Test fun `an app that may be there is never hidden`() {
        for (state in listOf(1, -1, null)) for (last in listOf(true, false))
            assertEquals(Step.OPENED, AppPlacement.step(state, PATIENCE_MS, last))
    }

    @Test fun `a launcher with its own pages stays in front until the app has come`() {
        assertFalse(DashboardTarget.visible(wanted = true, appOpen = false, ownPages = true, openingBehind = false))
        assertFalse(DashboardTarget.visible(wanted = true, appOpen = true, ownPages = true, openingBehind = true))
        assertTrue(DashboardTarget.visible(wanted = true, appOpen = true, ownPages = true, openingBehind = false))
        assertFalse(DashboardTarget.visible(wanted = false, appOpen = true, ownPages = true, openingBehind = false))
    }

    @Test fun `another launcher still gets the app list of the host`() {
        assertTrue(DashboardTarget.visible(wanted = true, appOpen = false, ownPages = false, openingBehind = false))
    }
}
