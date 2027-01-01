package com.newera.launcher.core;

/**
 * The layout contract shared with NewEra's dashboard host. The host places the live app window over the
 * area above the dock, so both must agree on its height. Values are in head-unit display pixels.
 */
public final class DashboardGeometry {
    /** The host accepts at most 128 dp of dock and never more than a fifth of the height. */
    public static final int MAX_DOCK_DP = 128, DOCK_HEIGHT_DIVISOR = 5;

    /** The dock height the host will actually honour for this display. */
    public static int clampDock(int desiredPx, int height, float density) {
        int hostMax = Math.round(MAX_DOCK_DP * density);
        return com.headswap.desk.component.api.WorkspaceBounds.clampDockThickness(height, desiredPx, hostMax);
    }

    /** Number of grid columns that fit the app area with cells at least minCellPx wide. */
    public static int columns(int availableWidthPx, int minCellPx, int maxColumns) {
        if (availableWidthPx <= 0 || minCellPx <= 0) return 1;
        return Math.max(1, Math.min(maxColumns, availableWidthPx / minCellPx));
    }
}
