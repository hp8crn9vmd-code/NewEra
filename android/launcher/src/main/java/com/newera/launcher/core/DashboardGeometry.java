package com.newera.launcher.core;

/**
 * The layout contract shared with NewEra's dashboard host. The host places the
 * live app window over the area that is not taken by the music panel or the dock, so this
 * launcher must split its own screen the same way. Values are in head-unit display pixels.
 */
public final class DashboardGeometry {
    /** The host reserves 3/10 of the width for the music panel. */
    public static final int MUSIC_NUMERATOR = 3, MUSIC_DENOMINATOR = 10;
    /** The host accepts at most 96 dp of dock and never more than a fifth of the height. */
    public static final int MAX_DOCK_DP = 96, DOCK_HEIGHT_DIVISOR = 5;

    public final int width, height, musicWidth, dockHeight, appWidth, appHeight;

    private DashboardGeometry(int width, int height, int musicWidth, int dockHeight) {
        this.width = width;
        this.height = height;
        this.musicWidth = musicWidth;
        this.dockHeight = dockHeight;
        this.appWidth = width - musicWidth;
        this.appHeight = height - dockHeight;
    }

    public static DashboardGeometry measure(int width, int height, boolean musicVisible, int desiredDockPx, float density) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Empty display");
        int music = musicVisible ? width * MUSIC_NUMERATOR / MUSIC_DENOMINATOR : 0;
        return new DashboardGeometry(width, height, music, clampDock(desiredDockPx, height, density));
    }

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
