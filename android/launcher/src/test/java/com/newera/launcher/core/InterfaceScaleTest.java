package com.newera.launcher.core;

import static org.junit.Assert.*;

import org.junit.Test;

public class InterfaceScaleTest {
    /** The scale on a screen of these pixels, with a size of everything in DPI. */
    private static float factor(int width, int height, int dpi) { return InterfaceScale.factor(width * 160 / dpi, height * 160 / dpi, dpi); }

    @Test public void aSmallScreenIsNotChanged() {
        assertEquals(1f, factor(800, 480, 120), .01f);
        assertEquals("Nothing is known yet", 1f, InterfaceScale.factor(0, 0, 0), 0);
    }

    @Test public void anOrdinaryHeadUnitIsDrawnLarger() {
        assertEquals(1.23f, factor(1280, 720, 128), .01f);
        assertEquals(1.23f, factor(1920, 1080, 192), .01f);
        assertEquals("Upright counts like wide", factor(1280, 720, 128), factor(720, 1280, 128), 0);
    }

    /** 1280x720 at 128 DPI, the default interface size of NewEra: 72 dp must not become 57 pixels. */
    @Test public void theDockKeepsItsSizeOnTheMostCommonHeadUnit() {
        assertEquals(71, dock(128), 1);
    }

    /** Whoever makes everything larger or smaller sees it at the bar too, not only in the apps. */
    @Test public void theBarFollowsTheSizeOfEverythingAsMuchAsTheApps() {
        for (int dpi : new int[]{104, 112, 144, 160, 184})
            assertEquals("At " + dpi, dock(128) * dpi / 128f, dock(dpi), 1.5f);
    }

    /** Very large, and still a page with room for its buttons. */
    @Test public void nothingIsDrawnLargerThanThePageCanHold() {
        for (int dpi = 96; dpi <= 640; dpi += 8) {
            int height = 720 * 160 / dpi;
            float factor = factor(1280, 720, dpi);
            assertTrue("At " + dpi, factor == 1f || height / factor >= InterfaceScale.SMALLEST_HEIGHT_DP - 1);
        }
    }

    private static int dock(int dpi) { return AdaptiveWorkspace.dockPx(720, dpi / 160f * factor(1280, 720, dpi), dpi / 160f, 100); }
}
