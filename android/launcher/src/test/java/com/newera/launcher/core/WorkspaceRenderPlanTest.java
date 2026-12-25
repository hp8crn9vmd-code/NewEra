package com.newera.launcher.core;

import static org.junit.Assert.*;
import org.junit.Test;

public class WorkspaceRenderPlanTest {
    @Test public void musicIsOptionalAndSuppressedDuringSplit() {
        var main = WorkspaceRenderPlan.measure(false, false, true, null);
        assertEquals(WorkspaceRenderPlan.Kind.MAIN_ONLY, main.kind());
        assertFalse(main.music());
        assertEquals(main, WorkspaceRenderPlan.measure(true, true, false, null));
        assertEquals(WorkspaceRenderPlan.Kind.MUSIC_LEFT,
                WorkspaceRenderPlan.measure(true, false, false, null).kind());
        assertEquals(WorkspaceRenderPlan.Kind.MUSIC_RIGHT,
                WorkspaceRenderPlan.measure(true, false, true, null).kind());
    }

    @Test public void confirmedCatalogTakesPrecedenceAndSuppressesMusic() {
        var bounds = new CatalogConfirmation.Applied(640, 0, 640, 720);
        var plan = WorkspaceRenderPlan.measure(true, false, true, bounds);
        assertEquals(WorkspaceRenderPlan.Kind.CATALOG, plan.kind());
        assertEquals(bounds, plan.catalog());
        assertFalse(plan.music());
        assertEquals(plan, WorkspaceRenderPlan.measure(false, false, false, bounds));
    }

    @Test public void unchangedGeometryReusesPlanButResizeRequiresRecompose() {
        var one = WorkspaceRenderPlan.measure(false, false, false,
                new CatalogConfirmation.Applied(600, 0, 680, 720));
        var same = WorkspaceRenderPlan.measure(true, false, true,
                new CatalogConfirmation.Applied(600, 0, 680, 720));
        var resized = WorkspaceRenderPlan.measure(false, false, false,
                new CatalogConfirmation.Applied(650, 0, 630, 720));
        assertEquals(one, same);
        assertNotEquals(one, resized);
        assertNotEquals(one, WorkspaceRenderPlan.measure(false, false, false, null));
    }

    @Test public void rejectsMalformedCatalogGeometry() {
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceRenderPlan(
                WorkspaceRenderPlan.Kind.CATALOG, null));
        assertThrows(IllegalArgumentException.class, () -> WorkspaceRenderPlan.measure(false, false, false,
                new CatalogConfirmation.Applied(0, 0, 0, 720)));
    }
}
