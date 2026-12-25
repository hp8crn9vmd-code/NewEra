package com.newera.launcher.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SavedWorkspacesTest {
    private static final String NAV = "com.nav/.Main", MUSIC = "com.music/.Player";

    private static SavedWorkspaces.Workspace w(int edge, WorkspaceMode mode, String a, String b, int ratio) {
        return new SavedWorkspaces.Workspace(edge, mode, a, b, ratio);
    }

    @Test public void everySavableModeRoundTrips() {
        SavedWorkspaces saved = new SavedWorkspaces();
        saved.save(w(-1, WorkspaceMode.MINIMAL, null, null, 0));
        saved.save(w(0, WorkspaceMode.FULL_APP, NAV, null, 0));
        saved.save(w(2, WorkspaceMode.APP_WIDGETS, NAV, null, 0));
        saved.save(w(3, WorkspaceMode.APP_CATALOG, NAV, null, 650));
        saved.save(w(1, WorkspaceMode.DUAL_APPS, NAV, MUSIC, 333));
        SavedWorkspaces decoded = SavedWorkspaces.decode(saved.encode());
        assertEquals(saved.items(), decoded.items());
        assertEquals(WorkspaceMode.DUAL_APPS, decoded.items().get(0).mode());
    }

    @Test public void validationFollowsTheMode() {
        assertFalse(SavedWorkspaces.valid(0, WorkspaceMode.CUSTOM, null, null, 0));
        assertFalse(SavedWorkspaces.valid(4, WorkspaceMode.MINIMAL, null, null, 0));
        assertFalse(SavedWorkspaces.valid(-2, WorkspaceMode.MINIMAL, null, null, 0));
        assertFalse(SavedWorkspaces.valid(0, WorkspaceMode.MINIMAL, NAV, null, 0));
        assertFalse(SavedWorkspaces.valid(0, WorkspaceMode.FULL_APP, null, null, 0));
        assertFalse(SavedWorkspaces.valid(0, WorkspaceMode.FULL_APP, NAV, MUSIC, 0));
        assertFalse(SavedWorkspaces.valid(0, WorkspaceMode.APP_CATALOG, NAV, null, 0));
        assertFalse(SavedWorkspaces.valid(0, WorkspaceMode.APP_CATALOG, NAV, null, 751));
        assertFalse(SavedWorkspaces.valid(0, WorkspaceMode.DUAL_APPS, NAV, "com.nav/.Other", 500));
        assertFalse(SavedWorkspaces.valid(0, WorkspaceMode.DUAL_APPS, NAV, null, 500));
        assertFalse(SavedWorkspaces.valid(0, null, null, null, 0));
        assertTrue(SavedWorkspaces.valid(-1, WorkspaceMode.APP_CATALOG, NAV, null, 250));
    }

    @Test public void sameLayoutIsReplacedAndTheListIsBounded() {
        SavedWorkspaces saved = new SavedWorkspaces();
        saved.save(w(0, WorkspaceMode.APP_CATALOG, NAV, null, 500));
        saved.save(w(0, WorkspaceMode.FULL_APP, NAV, null, 0));
        saved.save(w(0, WorkspaceMode.APP_CATALOG, NAV, null, 700));
        assertEquals(2, saved.size());
        assertEquals(700, saved.items().get(0).ratio());
        for (int i = 0; i < 10; i++) saved.save(w(0, WorkspaceMode.FULL_APP, "com.app" + i + "/.A", null, 0));
        assertEquals(SavedWorkspaces.MAX, saved.size());
        assertTrue(saved.remove(saved.items().get(0)));
        assertEquals(SavedWorkspaces.MAX - 1, saved.size());
    }

    @Test public void corruptStorageDecodesToTheValidSubset() {
        assertEquals(0, SavedWorkspaces.decode(null).size());
        assertEquals(0, SavedWorkspaces.decode("v9\n0\tFULL_APP\t" + NAV + "\t-\t0").size());
        String stored = "v1\n0\tFULL_APP\t" + NAV + "\t-\t0\n0\tUNKNOWN\t" + NAV + "\t-\t0\nx\tFULL_APP\t" + NAV
                + "\t-\t0\n0\tCUSTOM\t-\t-\t0\n0\tFULL_APP\t" + NAV + "\t-\t0\n1\tMINIMAL\t-\t-\t0\textra\n";
        SavedWorkspaces decoded = SavedWorkspaces.decode(stored);
        assertEquals(1, decoded.size());
        StringBuilder many = new StringBuilder("v1");
        for (int i = 0; i < 50; i++) many.append("\n0\tFULL_APP\tcom.a").append(i).append("/.A\t-\t0");
        assertEquals(SavedWorkspaces.MAX, SavedWorkspaces.decode(many.toString()).size());
    }
}
