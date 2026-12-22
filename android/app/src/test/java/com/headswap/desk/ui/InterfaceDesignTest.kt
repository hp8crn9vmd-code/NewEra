package com.headswap.desk.ui

import org.junit.Assert.*
import org.junit.Test

class InterfaceDesignTest {
    @Test fun allPrimaryActionFillsUseReadableText() {
        for (fill in listOf(InterfaceDesign.ACCENT, InterfaceDesign.POSITIVE_FILL, InterfaceDesign.DANGER_FILL)) {
            assertTrue("Insufficient action contrast", InterfaceDesign.contrast(fill, InterfaceDesign.foreground(fill)) >= 4.5)
        }
        assertEquals(InterfaceDesign.DARK_INK, InterfaceDesign.foreground(InterfaceDesign.ACCENT))
        assertEquals(InterfaceDesign.WHITE, InterfaceDesign.foreground(InterfaceDesign.DANGER_FILL))
    }

    @Test fun semanticLabelsRemainReadableOnSurfaces() {
        for (foreground in listOf(InterfaceDesign.TEXT, InterfaceDesign.MUTED, InterfaceDesign.ACCENT,
            InterfaceDesign.SUCCESS, InterfaceDesign.WARNING, InterfaceDesign.DANGER, InterfaceDesign.NEUTRAL)) {
            for (surface in listOf(InterfaceDesign.BACKGROUND, InterfaceDesign.SURFACE, InterfaceDesign.SURFACE_RAISED))
                assertTrue(InterfaceDesign.contrast(foreground, surface) >= 4.5)
        }
    }

    @Test fun standardCarRailMeetsTarget() {
        assertEquals(InterfaceDesign.Rail(76, 76), InterfaceDesign.carRail(480, 800, 76))
        assertEquals(InterfaceDesign.Rail(76, 76), InterfaceDesign.carRail(800, 480, 76))
    }

    @Test fun tinyReceiverKeepsWorkspaceAndRailSpace() {
        assertEquals(InterfaceDesign.Rail(50, 40), InterfaceDesign.carRail(150, 120, 76))
        assertEquals(InterfaceDesign.Rail(1, 1), InterfaceDesign.carRail(1, 1, 76))
    }

    @Test fun closeActionLeavesRoomForFavoritesOnShortReceivers() {
        assertEquals(InterfaceDesign.Rail(76, 76), InterfaceDesign.carRail(800, 480, 76, actions = 3))
        val rail = InterfaceDesign.carRail(240, 180, 76, actions = 3)
        assertEquals(45, rail.itemHeight)
        assertTrue(3 * rail.itemHeight + rail.itemHeight <= 180)
    }

    @Test fun aShortWideReceiverCanFitAllThreeActionsAcrossTheBottom() {
        assertTrue(InterfaceDesign.useBottomCarControls(240, 180, 76))
        assertTrue(InterfaceDesign.useBottomCarControls(480, 270, 76))
        assertFalse(InterfaceDesign.useBottomCarControls(200, 180, 76))
        assertFalse(InterfaceDesign.useBottomCarControls(240, 140, 76))
        assertFalse(InterfaceDesign.useBottomCarControls(480, 320, 76))
    }

    @Test fun twoOverlaysFitVertically() {
        assertEquals(76, InterfaceDesign.carOverlayDiameter(480, 800, 76, 12, 8))
        val small = InterfaceDesign.carOverlayDiameter(140, 140, 76, 12, 8)
        assertTrue(2 * small + 24 + 8 <= 140)
    }

    @Test fun compactAndLargeFontReserveUseNativeText() {
        assertFalse(InterfaceDesign.accessibleReserveLayout(1f, 360))
        assertFalse(InterfaceDesign.accessibleReserveLayout(1f, 288))
        assertTrue(InterfaceDesign.accessibleReserveLayout(1.3f, 360))
        assertTrue(InterfaceDesign.accessibleReserveLayout(1f, 264))
    }
}
