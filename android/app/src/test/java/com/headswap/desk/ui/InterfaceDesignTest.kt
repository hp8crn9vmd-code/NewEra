package com.headswap.desk.ui

import org.junit.Assert.*
import org.junit.Test

class InterfaceDesignTest {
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

    @Test fun twoOverlaysFitVertically() {
        assertEquals(76, InterfaceDesign.carOverlayDiameter(480, 800, 76, 12, 8))
        val small = InterfaceDesign.carOverlayDiameter(140, 140, 76, 12, 8)
        assertTrue(2 * small + 24 + 8 <= 140)
    }
}
