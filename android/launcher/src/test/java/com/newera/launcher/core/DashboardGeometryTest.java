package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Mirrors NewEra's DashboardViewport so the launcher and host agree on pixels. */
public class DashboardGeometryTest {
    @Test public void musicTakesThreeTenthsRoundedDown() {
        DashboardGeometry g = DashboardGeometry.measure(1281, 720, true, 64, 1f);
        assertEquals(384, g.musicWidth);
        assertEquals(897, g.appWidth);
    }

    @Test public void noMusicGivesFullWidth() {
        DashboardGeometry g = DashboardGeometry.measure(1280, 720, false, 64, 1f);
        assertEquals(0, g.musicWidth);
        assertEquals(1280, g.appWidth);
        assertEquals(656, g.appHeight);
    }

    @Test public void dockIsClampedLikeTheHost() {
        assertEquals(96, DashboardGeometry.clampDock(500, 2000, 1f));      // 96 dp cap
        assertEquals(192, DashboardGeometry.clampDock(500, 2000, 2f));     // cap scales with density
        assertEquals(80, DashboardGeometry.clampDock(128, 400, 2f));       // fifth of height
        assertEquals(0, DashboardGeometry.clampDock(-3, 400, 1f));
    }

    @Test public void columnsStayInRange() {
        assertEquals(1, DashboardGeometry.columns(50, 100, 6));
        assertEquals(6, DashboardGeometry.columns(5000, 100, 6));
        assertEquals(4, DashboardGeometry.columns(450, 100, 6));
        assertEquals(1, DashboardGeometry.columns(0, 100, 6));
    }

    @Test(expected = IllegalArgumentException.class)
    public void emptyDisplayIsRejected() { DashboardGeometry.measure(0, 720, true, 64, 1f); }
}
