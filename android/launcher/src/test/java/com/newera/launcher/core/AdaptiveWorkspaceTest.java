package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class AdaptiveWorkspaceTest {
    @Test public void theBarHasTheSizeOfAFinger() {
        assertEquals(72, AdaptiveWorkspace.dockPx(720, 1f, 1f));
        assertEquals("The driver can still hit it", 64, AdaptiveWorkspace.dockPx(360, 1f, 1f));
        assertEquals(144, AdaptiveWorkspace.dockPx(1080, 2f, 2f));
        assertEquals("A fifth of the display", 40, AdaptiveWorkspace.dockPx(200, 2f, 2f));
    }
    @Test public void aLargerInterfaceStaysWithinTheLimitOfTheHost() {
        assertEquals(86, AdaptiveWorkspace.dockPx(1080, 1.2f, 1f));
        assertEquals("96 dp of the display", 96, AdaptiveWorkspace.dockPx(1080, 2f, 1f));
    }
    @Test public void everyViewportKeepsTheHostBounds() {
        for (int h : new int[]{240, 480, 688, 720, 1280, 1920})
            for (float d : new float[]{0.8f, 1f, 1.5f, 2f, 3f}) {
                int dock = AdaptiveWorkspace.dockPx(h, d, d);
                assertTrue(dock > 0 && dock <= h / 5 && dock <= Math.round(96 * d));
            }
    }
    @Test(expected = IllegalArgumentException.class) public void rejectsInvalidDensity() { AdaptiveWorkspace.dockPx(720, 1f, Float.NaN); }
    @Test(expected = IllegalArgumentException.class) public void rejectsAnEmptyDisplay() { AdaptiveWorkspace.dockPx(0, 1f, 1f); }
}
