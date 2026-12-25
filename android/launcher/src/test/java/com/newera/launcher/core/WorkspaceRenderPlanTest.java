package com.newera.launcher.core;

import static org.junit.Assert.*;
import org.junit.Test;

public class WorkspaceRenderPlanTest {
    @Test public void onlyAConfirmedCatalogDividesTheScreen() {
        assertEquals(WorkspaceRenderPlan.Kind.MAIN_ONLY, WorkspaceRenderPlan.measure(null).kind());
        var bounds = new CatalogConfirmation.Applied(640, 0, 640, 720);
        var plan = WorkspaceRenderPlan.measure(bounds);
        assertEquals(WorkspaceRenderPlan.Kind.CATALOG, plan.kind());
        assertEquals(bounds, plan.catalog());
    }

    @Test public void unchangedGeometryReusesPlanButResizeRequiresRecompose() {
        var one = WorkspaceRenderPlan.measure(new CatalogConfirmation.Applied(600, 0, 680, 720));
        var same = WorkspaceRenderPlan.measure(new CatalogConfirmation.Applied(600, 0, 680, 720));
        var resized = WorkspaceRenderPlan.measure(new CatalogConfirmation.Applied(650, 0, 630, 720));
        assertEquals(one, same);
        assertNotEquals(one, resized);
        assertNotEquals(one, WorkspaceRenderPlan.measure(null));
    }

    @Test public void rejectsMalformedCatalogGeometry() {
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceRenderPlan(
                WorkspaceRenderPlan.Kind.CATALOG, null));
        assertThrows(IllegalArgumentException.class, () -> WorkspaceRenderPlan.measure(new CatalogConfirmation.Applied(0, 0, 0, 720)));
    }
}
