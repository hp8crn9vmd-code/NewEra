package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class AdaptiveWorkspaceTest {
    @Test public void theBarHasTheSizeOfAFinger() {
        assertEquals(72, AdaptiveWorkspace.dockPx(720, 1f, 1f, 100));
        assertEquals("The driver can still hit it", 64, AdaptiveWorkspace.dockPx(360, 1f, 1f, 100));
        assertEquals(144, AdaptiveWorkspace.dockPx(1080, 2f, 2f, 100));
        assertEquals("A fifth of the display", 40, AdaptiveWorkspace.dockPx(200, 2f, 2f, 100));
    }
    @Test public void aLargerInterfaceStaysWithinTheLimitOfTheHost() {
        assertEquals(86, AdaptiveWorkspace.dockPx(1080, 1.2f, 1f, 100));
        assertEquals("128 dp of the display", 128, AdaptiveWorkspace.dockPx(1080, 2f, 1f, 100));
    }
    @Test public void theBarTakesTheSizeThatThePersonChose() {
        assertEquals(58, AdaptiveWorkspace.dockPx(720, 1f, 1f, 80));
        assertEquals(94, AdaptiveWorkspace.dockPx(720, 1f, 1f, 130));
        assertEquals("No choice", 72, AdaptiveWorkspace.dockPx(720, 1f, 1f, 0));
        assertEquals("Never too small for a finger", 54, AdaptiveWorkspace.dockPx(720, 1f, 1f, 10));
        assertEquals("A fifth of the display", 96, AdaptiveWorkspace.dockPx(480, 2f, 2f, 140));
    }
    @Test public void everyViewportKeepsTheHostBounds() {
        for (int h : new int[]{240, 480, 688, 720, 1280, 1920})
            for (float d : new float[]{0.8f, 1f, 1.5f, 2f, 3f}) {
                int dock = AdaptiveWorkspace.dockPx(h, d, d, 100);
                assertTrue(dock > 0 && dock <= h / 5 && dock <= Math.round(128 * d));
            }
    }
    @Test(expected = IllegalArgumentException.class) public void rejectsInvalidDensity() { AdaptiveWorkspace.dockPx(720, 1f, Float.NaN, 100); }
    @Test(expected = IllegalArgumentException.class) public void rejectsAnEmptyDisplay() { AdaptiveWorkspace.dockPx(0, 1f, 1f, 100); }
}
