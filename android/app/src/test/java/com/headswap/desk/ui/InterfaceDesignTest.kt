package com.headswap.desk.ui

import com.newera.launcher.core.Contrast
import org.junit.Assert.*
import org.junit.Test

class InterfaceDesignTest {
    @Test fun buttonsAreReadable() {
        for (fill in listOf(InterfaceDesign.ACCENT, InterfaceDesign.DANGER_FILL, InterfaceDesign.SURFACE_RAISED))
            assertTrue(Integer.toHexString(fill), Contrast.ratio(fill, InterfaceDesign.foreground(fill)) >= Contrast.AA_TEXT)
        assertEquals("White on red", -1, InterfaceDesign.foreground(InterfaceDesign.DANGER_FILL))
    }

    @Test fun statesAreReadableOnEverySurface() {
        for (color in listOf(InterfaceDesign.TEXT, InterfaceDesign.MUTED, InterfaceDesign.ACCENT,
            InterfaceDesign.SUCCESS, InterfaceDesign.WARNING, InterfaceDesign.DANGER))
            for (surface in listOf(InterfaceDesign.BACKGROUND, InterfaceDesign.SURFACE, InterfaceDesign.SURFACE_RAISED))
                assertTrue(Integer.toHexString(color), Contrast.ratio(color, surface) >= Contrast.AA_TEXT)
    }

    /** Glass lets the ground through, so its brightest place counts, with the light that falls on the pane. */
    @Test fun textStaysReadableOnGlass() {
        val pane = over(InterfaceDesign.GLASS_LIT, InterfaceDesign.GROUND_LIGHT)
        for (color in listOf(InterfaceDesign.TEXT, InterfaceDesign.MUTED, InterfaceDesign.ACCENT,
            InterfaceDesign.SUCCESS, InterfaceDesign.WARNING, InterfaceDesign.DANGER))
            assertTrue(Integer.toHexString(color), Contrast.ratio(color, pane) >= Contrast.AA_TEXT)
        val button = over(InterfaceDesign.GLASS_RAISED, pane)
        assertTrue(Contrast.ratio(InterfaceDesign.TEXT, button) >= Contrast.AA_TEXT)
        assertTrue(Contrast.ratio(InterfaceDesign.PLATINUM, InterfaceDesign.foreground(InterfaceDesign.PLATINUM)) >= Contrast.AA_TEXT)
    }

    private fun over(top: Int, ground: Int): Int {
        val a = (top ushr 24) / 255.0
        fun mix(shift: Int) = ((top shr shift and 255) * a + (ground shr shift and 255) * (1 - a)).toInt() shl shift
        return 0xFF000000.toInt() or mix(16) or mix(8) or mix(0)
    }

    @Test fun standardCarRailMeetsTarget() {
        assertEquals(InterfaceDesign.Rail(76, 76), InterfaceDesign.carRail(480, 800, 76))
        assertEquals(InterfaceDesign.Rail(76, 76), InterfaceDesign.carRail(800, 480, 76))
    }

    @Test fun tinyReceiverKeepsWorkspaceAndRailSpace() {
        assertEquals(InterfaceDesign.Rail(50, 30), InterfaceDesign.carRail(150, 120, 76))
        for (height in 4..400) assertTrue("Back, Close, Home and one app at $height",
            4 * InterfaceDesign.carRail(800, height, 76).itemHeight <= height)
        assertEquals(InterfaceDesign.Rail(1, 1), InterfaceDesign.carRail(1, 1, 76))
    }

    @Test fun aClockCostsTheButtonsAtMostATenth() {
        // 480 pixels at 128 dpi: six buttons of 61 would leave no line for the clock.
        val rail = InterfaceDesign.carRail(800, 480, 61, slots = 6, clock = 40)
        assertEquals(InterfaceDesign.Rail(61, 61), rail)
        assertEquals(73, InterfaceDesign.carRail(1280, 480, 76, slots = 6, clock = 40).itemHeight)
        assertEquals("Too low for a clock", 60, InterfaceDesign.carRail(800, 360, 76, slots = 6, clock = 40).itemHeight)
        for (height in 6..900) assertTrue("Six buttons at $height",
            6 * InterfaceDesign.carRail(800, height, 76, slots = 6, clock = 40).itemHeight <= height)
    }

    /** The bell is a button more. It may cost the others some height, but on no screen the last place for an app. */
    @Test fun theBellLeavesRoomForAnAppOnEveryScreen() {
        fun rail(height: Int) = InterfaceDesign.carRail(1280, height, 76, slots = 7, clock = 38, least = 78, few = 6)
        assertEquals("The usual screen loses nothing", 76, rail(700).itemHeight)
        assertEquals("Two places for apps and the clock", 60, rail(460).itemHeight)
        assertEquals("One place, without the clock", 56, rail(340).itemHeight)
        for (height in 300..900) {
            val item = rail(height).itemHeight
            assertTrue("A finger needs 48 dp at $height", item >= 48)
            assertTrue("Back, Close, Home, microphone, bell and an app at $height", 6 * item <= height)
        }
    }

    @Test fun twoOverlaysFitVertically() {
        assertEquals(76, InterfaceDesign.carOverlayDiameter(480, 800, 76, 12, 8))
        val small = InterfaceDesign.carOverlayDiameter(140, 140, 76, 12, 8)
        assertTrue(2 * small + 24 + 8 <= 140)
    }
}
