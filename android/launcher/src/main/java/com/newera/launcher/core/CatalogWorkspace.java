package com.newera.launcher.core;

import com.headswap.desk.component.api.WorkspaceBounds;

/** Launcher-facing compatibility wrapper over the exact shared SDK geometry. */
public final class CatalogWorkspace {
    private CatalogWorkspace() {}
    public static final int MIN_RATIO = 250, MAX_RATIO = 750;
    public record Plan(WorkspaceBounds.Rect app, WorkspaceBounds.Rect catalog, boolean horizontal, int ratio) {}
    public static Plan measure(WorkspaceBounds.Rect content, int requestedRatio, boolean catalogFirst,
                               int minimumAppPx, int minimumCatalogPx) {
        var p = com.headswap.desk.component.api.CatalogWorkspace.measure(content, requestedRatio, catalogFirst,
                minimumAppPx, minimumCatalogPx);
        return p == null ? null : new Plan(p.app(), p.catalog(), p.horizontal(), p.ratio());
    }
}
