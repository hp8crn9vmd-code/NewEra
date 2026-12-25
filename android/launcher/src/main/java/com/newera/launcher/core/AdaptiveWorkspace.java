package com.newera.launcher.core;

/** Pure viewport policy for the existing bottom-dock host contract.
 * Optional decoration never reduces a narrow application viewport. */
public final class AdaptiveWorkspace {
    private AdaptiveWorkspace() {}
    /** The size of a control that a driver finds without aiming. */
    public static final int DEFAULT_DOCK_DP = 72;
    public static final int COMPACT_DOCK_DP = 64;
    public static final int MIN_MUSIC_WIDTH_DP = 240;
    public static final int MIN_APP_WIDTH_DP = 480;

    public record Plan(boolean music, int dockPx) {}

    /**
     * @param density     density the launcher draws with
     * @param hostDensity density of the display, which limits the dock ({@link DashboardGeometry#MAX_DOCK_DP})
     */
    public static Plan measure(int width, int height, float density, float hostDensity, boolean musicRequested) {
        if (width <= 0 || height <= 0 || !valid(density) || !valid(hostDensity))
            throw new IllegalArgumentException("Invalid viewport");
        return new Plan(musicRequested && musicFits(width, height, density),
                DashboardGeometry.clampDock(Math.round(dockDp(height, density) * density), height, hostDensity));
    }

    public static int dockDp(int height, float density) { return height / density < 440 ? COMPACT_DOCK_DP : DEFAULT_DOCK_DP; }

    /** Whether the music column leaves an open app enough room. */
    public static boolean musicFits(int width, int height, float density) {
        int music = (int) ((long) width * DashboardGeometry.MUSIC_NUMERATOR / DashboardGeometry.MUSIC_DENOMINATOR);
        return width > height && music >= Math.round(MIN_MUSIC_WIDTH_DP * density)
                && width - music >= Math.round(MIN_APP_WIDTH_DP * density);
    }

    private static boolean valid(float density) { return Float.isFinite(density) && density > 0; }
}
