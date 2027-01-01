package com.headswap.desk.desktop

import com.headswap.desk.desktop.AppPlacement.PATIENCE_MS
import com.headswap.desk.desktop.AppPlacement.Step
import com.headswap.desk.dex.FrontTask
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

    @Test fun `without a launcher in front an unknown state opens the window at once`() {
        for (state in listOf(-1, null)) assertEquals(Step.OPENED, AppPlacement.step(state, 0, lastWay = false, covered = false))
        for (state in listOf(0, 1)) assertEquals(Step.WAIT, AppPlacement.step(state, 0, lastWay = false, covered = false))
        assertEquals(Step.OTHER_WAY, AppPlacement.step(0, PATIENCE_MS, lastWay = false, covered = false))
        assertEquals(Step.FAILED, AppPlacement.step(0, PATIENCE_MS, lastWay = true, covered = false))
    }

    @Test fun `an app that led on to another one is open`() {
        for (state in listOf(0, 1)) for (last in listOf(true, false))
            assertEquals(Step.OPENED, AppPlacement.step(state, 0, last, handedOver = true))
    }

    private val browser = "org.example.browser"
    private val webApp = "org.example.webapp"
    private fun front(id: Int, app: String, page: String = "$app/.Main#1", owner: String = app) = FrontTask(id, owner, app, page)

    @Test fun `a web app is open when the browser came for it`() {
        val handover = AppHandover()
        assertTrue(handover.came(webApp, FrontTask.NOTHING, front(7, browser)))
        assertTrue("The next tap finds the browser in front already", handover.came(webApp, front(7, browser), front(7, browser)))
        assertTrue("Back inside the browser stays there", handover.standsIn(webApp, front(7, browser, "$browser/.Main#2")))
        assertFalse(handover.standsIn(webApp, front(3, "org.example.maps")))
        assertFalse("Another app does not inherit it", handover.standsIn("org.example.radio", front(7, browser)))
    }

    @Test fun `a new page in the task in front came with the tap`() {
        assertTrue(AppHandover().came(webApp, front(7, browser, "$browser/.Main#1"), front(7, browser, "$browser/.Web#2")))
    }

    @Test fun `its own task under a page of another app is the app itself`() {
        val asking = front(9, "org.example.permissions", owner = webApp)
        assertTrue(AppHandover().came(webApp, asking, asking))
        assertTrue(AppHandover().standsIn(webApp, asking))
    }

    @Test fun `the app that was there before proves nothing`() {
        val handover = AppHandover()
        val maps = front(3, "org.example.maps")
        assertFalse(handover.came(webApp, maps, maps))
        assertFalse("Unknown before", handover.came(webApp, null, maps))
        assertFalse("Unknown now", handover.came(webApp, maps, null))
        assertFalse("Empty now", handover.came(webApp, maps, FrontTask.NOTHING))
        assertFalse("Nothing was learned from it", handover.standsIn(webApp, maps))
    }

    @Test fun `only a window that is surely empty counts as an app that ended`() {
        assertTrue(AppPlacement.leftEmpty(0, FrontTask.NOTHING))
        assertFalse(AppPlacement.leftEmpty(0, null))
        assertFalse(AppPlacement.leftEmpty(0, front(7, browser)))
        for (state in listOf(1, 2, -1, null)) assertFalse(AppPlacement.leftEmpty(state, FrontTask.NOTHING))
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

    private val player = FrontTask(7, "app.player", "app.player", "app.player/.Main#1")
    private val map = FrontTask(5, "app.map", "app.map", "app.map/.Map#1")

    @Test fun `back on the first page leads to the pages of the car screen and not to the app below`() {
        assertTrue(PaneBack.left(player, FrontTask.NOTHING, standsIn = false))
        assertTrue(PaneBack.left(player, map, standsIn = false))
    }

    @Test fun `back inside an app stays in it`() {
        assertFalse(PaneBack.left(player, player, standsIn = true))
        assertFalse(PaneBack.left(player.copy(page = "app.player/.Song#2"), player, standsIn = true))
        // The app had opened a browser, and Back returns from there.
        assertFalse(PaneBack.left(FrontTask(9, "app.browser", "app.browser", "app.browser/.Tab#1"), player, standsIn = true))
    }

    @Test fun `what is unknown takes no app away`() {
        assertFalse(PaneBack.left(player, null, standsIn = false))
        assertFalse(PaneBack.left(null, map, standsIn = false))
    }
}
