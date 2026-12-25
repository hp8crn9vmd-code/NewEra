package com.newera.launcher.core;

/** Pure viewport policy for the existing bottom-dock host contract.
 * Optional decoration never reduces a narrow application viewport. */
public final class AdaptiveWorkspace {
    private AdaptiveWorkspace() {}
    public static final int DEFAULT_DOCK_DP = 56;
    public static final int COMPACT_DOCK_DP = 48;
    public static final int MIN_MUSIC_WIDTH_DP = 240;
    public static final int MIN_APP_WIDTH_DP = 480;

    public record Plan(boolean music, int dockPx) {}

    public static Plan measure(int width, int height, float density, boolean musicRequested) {
        if (width <= 0 || height <= 0 || !Float.isFinite(density) || density <= 0)
            throw new IllegalArgumentException("Invalid viewport");
        int musicWidth = (int)((long)width * DashboardGeometry.MUSIC_NUMERATOR / DashboardGeometry.MUSIC_DENOMINATOR);
        boolean music = musicRequested && width > height
                && musicWidth >= Math.round(MIN_MUSIC_WIDTH_DP * density)
                && width - musicWidth >= Math.round(MIN_APP_WIDTH_DP * density);
        int desiredDp = height / density < 480 ? COMPACT_DOCK_DP : DEFAULT_DOCK_DP;
        return new Plan(music, DashboardGeometry.clampDock(Math.round(desiredDp * density), height, density));
    }
}
