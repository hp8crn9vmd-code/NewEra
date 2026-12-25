package com.newera.launcher.core;

import static com.newera.launcher.core.WorkspaceRestore.Action.*;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class WorkspaceRestoreTest {
    private static final String NAV = "com.nav/.Main", MUSIC = "com.music/.Player", OTHER = "com.other/.A";

    /** Mutable observed state for the scenarios. */
    private static final class S {
        boolean busy, edgeSupported = true, splitSupported = true, catalogSupported = true;
        int appliedEdge = -1; boolean edgePending; boolean appPlaced; String current; boolean launchPending;
        boolean splitRequested, splitConfirmed; String second; int splitRatio = 500;
        boolean catalogRequested, catalogApplied;
        WorkspaceRestore.Observed o() {
            return new WorkspaceRestore.Observed(busy, edgeSupported, splitSupported, catalogSupported, appliedEdge, edgePending,
                    appPlaced, current, launchPending, splitRequested, splitConfirmed, second, splitRatio, catalogRequested, catalogApplied);
        }
    }

    private static WorkspaceRestore r(int edge, WorkspaceMode mode, String a, String b, int ratio) {
        return new WorkspaceRestore(new SavedWorkspaces.Workspace(edge, mode, a, b, ratio));
    }

    @Test public void appCatalogOnANewEdgeProceedsOneObservedStepAtATime() {
        var restore = r(2, WorkspaceMode.APP_CATALOG, NAV, null, 650);
        S s = new S();
        assertEquals(SET_EDGE, restore.next(s.o()));
        s.edgePending = true;
        assertEquals(WAIT, restore.next(s.o()));
        s.appliedEdge = 2; s.edgePending = false;
        assertEquals(LAUNCH_FIRST, restore.next(s.o()));
        s.launchPending = true;
        assertEquals(WAIT, restore.next(s.o()));
        s.launchPending = false; s.appPlaced = true; s.current = NAV;
        assertEquals(OPEN_CATALOG, restore.next(s.o()));
        s.catalogRequested = true;
        assertEquals(WAIT, restore.next(s.o()));
        s.catalogApplied = true;
        assertEquals(DONE, restore.next(s.o()));
    }

    @Test public void busyStateAlwaysWaits() {
        var restore = r(2, WorkspaceMode.FULL_APP, NAV, null, 0);
        S s = new S(); s.busy = true;
        assertEquals(WAIT, restore.next(s.o()));
    }

    @Test public void aRejectedEdgeFailsInsteadOfRetrying() {
        var restore = r(1, WorkspaceMode.FULL_APP, NAV, null, 0);
        S s = new S();
        assertEquals(SET_EDGE, restore.next(s.o()));
        assertEquals(FAIL, restore.next(s.o()));
        S unsupported = new S(); unsupported.edgeSupported = false;
        assertEquals(FAIL, r(1, WorkspaceMode.FULL_APP, NAV, null, 0).next(unsupported.o()));
    }

    @Test public void dualAppsExitsAnotherPairThenRequestsAndConfirmsOnTheObservedRatio() {
        var restore = r(-1, WorkspaceMode.DUAL_APPS, NAV, MUSIC, 333);
        S s = new S();
        s.splitRequested = true; s.splitConfirmed = true; s.current = NAV; s.second = OTHER; s.appPlaced = true;
        assertEquals(EXIT_SPLIT, restore.next(s.o()));
        s.splitRequested = false; s.splitConfirmed = false; s.second = null;
        assertEquals(REQUEST_SPLIT, restore.next(s.o()));
        s.splitRequested = true;
        assertEquals(WAIT, restore.next(s.o()));
        s.splitConfirmed = true; s.second = MUSIC; s.splitRatio = 500;
        assertEquals(FAIL, restore.next(s.o()));
        var again = r(-1, WorkspaceMode.DUAL_APPS, NAV, MUSIC, 333);
        S t = new S();
        assertEquals(REQUEST_SPLIT, again.next(t.o()));
        t.splitRequested = true; t.splitConfirmed = true; t.current = NAV; t.second = MUSIC; t.splitRatio = 333;
        assertEquals(DONE, again.next(t.o()));
    }

    @Test public void aFailedSplitRequestFails() {
        var restore = r(-1, WorkspaceMode.DUAL_APPS, NAV, MUSIC, 500);
        S s = new S();
        assertEquals(REQUEST_SPLIT, restore.next(s.o()));
        assertEquals(FAIL, restore.next(s.o()));
    }

    @Test public void fullAppClosesTheCatalogAndAvoidsARelaunchWhenAlreadyPlaced() {
        var restore = r(0, WorkspaceMode.FULL_APP, NAV, null, 0);
        S s = new S(); s.appliedEdge = 0; s.appPlaced = true; s.current = NAV; s.catalogRequested = true; s.catalogApplied = true;
        assertEquals(CLOSE_CATALOG, restore.next(s.o()));
        s.catalogRequested = false; s.catalogApplied = false;
        assertEquals(DONE, restore.next(s.o()));
    }

    @Test public void aRejectedLaunchFails() {
        var restore = r(-1, WorkspaceMode.APP_WIDGETS, NAV, null, 0);
        S s = new S();
        assertEquals(LAUNCH_FIRST, restore.next(s.o()));
        assertEquals(FAIL, restore.next(s.o()));
    }

    @Test public void minimalShowsHomeOnce() {
        var restore = r(-1, WorkspaceMode.MINIMAL, null, null, 0);
        S s = new S(); s.appPlaced = true; s.current = NAV;
        assertEquals(SHOW_HOME, restore.next(s.o()));
        s.appPlaced = false;
        assertEquals(DONE, restore.next(s.o()));
        var stuck = r(-1, WorkspaceMode.MINIMAL, null, null, 0);
        S t = new S(); t.appPlaced = true;
        assertEquals(SHOW_HOME, stuck.next(t.o()));
        assertEquals(FAIL, stuck.next(t.o()));
    }

    @Test public void unsupportedHostCapabilitiesFail() {
        S s = new S(); s.splitSupported = false;
        assertEquals(FAIL, r(-1, WorkspaceMode.DUAL_APPS, NAV, MUSIC, 500).next(s.o()));
        S c = new S(); c.catalogSupported = false; c.appPlaced = true; c.current = NAV;
        assertEquals(FAIL, r(-1, WorkspaceMode.APP_CATALOG, NAV, null, 500).next(c.o()));
    }
}
