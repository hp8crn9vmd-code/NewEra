package com.newera.launcher.core;

import static com.newera.launcher.core.WorkspaceMode.Availability.*;
import static com.newera.launcher.core.WorkspaceRenderPlan.Kind.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class WorkspaceModeTest {
    @Test public void observedModesFollowTheRenderedComposition() {
        assertEquals(WorkspaceMode.MINIMAL, WorkspaceMode.observed(false, false, false, MAIN_ONLY));
        assertEquals(WorkspaceMode.MINIMAL, WorkspaceMode.observed(false, false, false, MUSIC_LEFT));
        assertEquals(WorkspaceMode.FULL_APP, WorkspaceMode.observed(true, false, false, MAIN_ONLY));
        assertEquals(WorkspaceMode.APP_WIDGETS, WorkspaceMode.observed(true, false, false, MUSIC_LEFT));
        assertEquals(WorkspaceMode.APP_WIDGETS, WorkspaceMode.observed(true, false, false, MUSIC_RIGHT));
        assertEquals(WorkspaceMode.APP_CATALOG, WorkspaceMode.observed(true, false, false, CATALOG));
        assertEquals(WorkspaceMode.DUAL_APPS, WorkspaceMode.observed(true, true, true, MAIN_ONLY));
    }

    @Test public void unconfirmedTransitionsAreNeverReportedAsAMode() {
        assertNull(WorkspaceMode.observed(true, true, false, MAIN_ONLY));
        assertNull(WorkspaceMode.observed(false, true, false, MAIN_ONLY));
        assertNull(WorkspaceMode.observed(false, false, false, CATALOG));
    }

    @Test public void customIsNeverObservedButIsAvailableToSave() {
        for (boolean app : new boolean[]{false, true})
            for (boolean split : new boolean[]{false, true})
                for (boolean confirmed : new boolean[]{false, true})
                    for (WorkspaceRenderPlan.Kind kind : WorkspaceRenderPlan.Kind.values())
                        if (WorkspaceMode.observed(app, split, confirmed, kind) == WorkspaceMode.CUSTOM)
                            throw new AssertionError("Custom observed");
        assertEquals(AVAILABLE, WorkspaceMode.CUSTOM.availability(false, false, false, false));
    }

    @Test public void availabilityExplainsWhyAModeCannotBeShown() {
        assertEquals(AVAILABLE, WorkspaceMode.MINIMAL.availability(false, false, false, false));
        assertEquals(NEEDS_APP, WorkspaceMode.FULL_APP.availability(false, true, true, true));
        assertEquals(AVAILABLE, WorkspaceMode.FULL_APP.availability(true, false, false, false));
        assertEquals(HOST_UNSUPPORTED, WorkspaceMode.DUAL_APPS.availability(true, false, true, true));
        assertEquals(AVAILABLE, WorkspaceMode.DUAL_APPS.availability(false, true, false, false));
        assertEquals(HOST_UNSUPPORTED, WorkspaceMode.APP_CATALOG.availability(true, true, false, true));
        assertEquals(NEEDS_APP, WorkspaceMode.APP_CATALOG.availability(false, true, true, true));
        assertEquals(AVAILABLE, WorkspaceMode.APP_CATALOG.availability(true, false, true, false));
        assertEquals(VIEWPORT_TOO_SMALL, WorkspaceMode.APP_WIDGETS.availability(true, true, true, false));
        assertEquals(NEEDS_APP, WorkspaceMode.APP_WIDGETS.availability(false, true, true, true));
        assertEquals(AVAILABLE, WorkspaceMode.APP_WIDGETS.availability(true, false, false, true));
    }
}
