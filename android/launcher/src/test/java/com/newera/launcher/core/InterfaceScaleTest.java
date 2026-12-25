package com.newera.launcher.core;

import static org.junit.Assert.*;

import org.junit.Test;

public class InterfaceScaleTest {
    @Test public void anOrdinaryScreenIsNotChanged() {
        assertEquals(1f, InterfaceScale.factor(800, 480), 0);
        assertEquals(1f, InterfaceScale.factor(1024, 640), 0);
        assertEquals(1f, InterfaceScale.factor(0, 0), 0);
    }

    @Test public void aLowDensityScreenIsDrawnLarger() {
        assertEquals(1.23f, InterfaceScale.factor(1600, 900), .01f);
        assertEquals("Portrait counts like landscape", InterfaceScale.factor(1600, 900), InterfaceScale.factor(900, 1600), 0);
    }

    /** 1280x720 at 128 DPI, the default interface size of NewEra: 72 dp must not become 57 pixels. */
    @Test public void theDockKeepsItsSizeOnTheMostCommonHeadUnit() {
        float density = 128 / 160f, own = density * InterfaceScale.factor(1600, 900);
        int dock = AdaptiveWorkspace.measure(1280, 720, own, density, false).dockPx();
        assertTrue("" + dock, dock >= 68 && dock <= Math.round(96 * density));
    }

    @Test public void aLargerScreenNeverGetsLessRoomInDp() {
        float room = 0;
        for (int height = 320; height <= 2160; height += 10) {
            float next = height / InterfaceScale.factor(height * 2, height);
            assertTrue(next >= room);
            room = next;
        }
    }
}
