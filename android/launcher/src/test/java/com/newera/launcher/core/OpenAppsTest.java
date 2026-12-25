package com.newera.launcher.core;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class OpenAppsTest {
    @Test public void appsStandInTheOrderInWhichTheyWereOpened() {
        OpenApps open = new OpenApps();
        for (String app : new String[]{"phone/P", "music/M", "phone/P", "bad"}) open.opened(app);
        assertEquals("Going back to an app does not move it", List.of("phone/P", "music/M"), open.items());
    }

    @Test public void aClosedAppLeaves() {
        OpenApps open = new OpenApps();
        open.opened("a/A");
        open.opened("b/B");
        assertTrue(open.closed("a/A"));
        assertFalse(open.closed("a/A"));
        assertTrue("Not installed any more", open.removeIf("b/B"::equals));
        assertEquals(List.of(), open.items());
    }

    @Test public void theAppNotUsedForTheLongestTimeMakesRoom() {
        OpenApps open = new OpenApps();
        for (int i = 0; i < OpenApps.MAX; i++) open.opened("p" + i + "/C");
        open.opened("p0/C");
        open.opened("new/C");
        assertEquals(OpenApps.MAX, open.items().size());
        assertTrue("Used again a moment ago", open.items().contains("p0/C"));
        assertFalse(open.items().contains("p1/C"));
        assertEquals("new/C", open.items().get(OpenApps.MAX - 1));
    }

    @Test public void aNewConnectionStartsEmpty() {
        OpenApps open = new OpenApps();
        open.opened("a/A");
        open.clear();
        assertEquals(List.of(), open.items());
    }
}
