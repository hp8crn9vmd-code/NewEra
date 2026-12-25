package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class AdaptiveWorkspaceTest {
    @Test public void landscapeCanKeepOptionalMusic() {
        assertEquals(new AdaptiveWorkspace.Plan(true,72), AdaptiveWorkspace.measure(1280,720,1f,1f,true));
    }
    @Test public void portraitAndSquareNeverReserveSideColumn() {
        assertFalse(AdaptiveWorkspace.measure(688,1280,1f,1f,true).music());
        assertFalse(AdaptiveWorkspace.measure(800,800,1f,1f,true).music());
    }
    @Test public void narrowLandscapeAndHighDensityProtectAppSpace() {
        assertFalse(AdaptiveWorkspace.measure(640,360,1f,1f,true).music());
        assertFalse(AdaptiveWorkspace.measure(1280,720,2f,2f,true).music());
    }
    @Test public void userCanDisableMusicEvenOnWideScreen() {
        assertFalse(AdaptiveWorkspace.measure(1920,1080,1f,1f,false).music());
    }
    @Test public void dockAdaptsWithoutExceedingHostLimits() {
        assertEquals("The driver can still hit it",64,AdaptiveWorkspace.measure(640,360,1f,1f,true).dockPx());
        assertEquals(40,AdaptiveWorkspace.measure(400,200,2f,2f,true).dockPx());
        assertEquals(144,AdaptiveWorkspace.measure(1920,1080,2f,2f,true).dockPx());
    }
    @Test public void aLargerInterfaceStaysWithinTheLimitOfTheHost() {
        assertEquals(86,AdaptiveWorkspace.measure(1920,1080,1.2f,1f,true).dockPx());
        assertEquals("96 dp of the display",96,AdaptiveWorkspace.measure(1920,1080,2f,1f,true).dockPx());
    }
    @Test public void manyViewportsPreserveContentAndHostBounds() {
        for (int w : new int[]{320,688,800,1168,1280,1920,2160})
            for (int h : new int[]{240,480,688,720,1280,1920})
                for (float d : new float[]{0.8f,1f,1.5f,2f,3f}) {
                    var p = AdaptiveWorkspace.measure(w,h,d,d,true);
                    assertTrue(p.dockPx() >= 0 && p.dockPx() <= h/5);
                    assertTrue(p.dockPx() <= Math.round(96*d));
                    if (p.music()) {
                        var g = DashboardGeometry.measure(w,h,true,p.dockPx(),d);
                        assertTrue(g.appWidth >= Math.round(480*d));
                        assertTrue(g.musicWidth >= Math.round(240*d));
                        assertTrue(w > h);
                    }
                }
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsInvalidDensity() {
        AdaptiveWorkspace.measure(1280,720,1f,Float.NaN,true);
    }
}
