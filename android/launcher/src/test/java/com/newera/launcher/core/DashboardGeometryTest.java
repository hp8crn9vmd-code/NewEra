package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The launcher and the host must agree on the height of the dock. */
public class DashboardGeometryTest {
    @Test public void dockIsClampedLikeTheHost() {
        assertEquals(128, DashboardGeometry.clampDock(500, 2000, 1f));     // 128 dp cap
        assertEquals(256, DashboardGeometry.clampDock(500, 2000, 2f));     // cap scales with density
        assertEquals(80, DashboardGeometry.clampDock(128, 400, 2f));       // fifth of height
        assertEquals(0, DashboardGeometry.clampDock(-3, 400, 1f));
    }

    @Test public void columnsStayInRange() {
        assertEquals(1, DashboardGeometry.columns(50, 100, 6));
        assertEquals(6, DashboardGeometry.columns(5000, 100, 6));
        assertEquals(4, DashboardGeometry.columns(450, 100, 6));
        assertEquals(1, DashboardGeometry.columns(0, 100, 6));
    }
}
