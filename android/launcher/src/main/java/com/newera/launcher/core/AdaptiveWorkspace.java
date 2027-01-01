package com.newera.launcher.core;

/** The height of the bar on every screen, within the bottom-dock contract of the host. */
public final class AdaptiveWorkspace {
    private AdaptiveWorkspace() {}
    /** The size of a control that a driver finds without aiming. */
    public static final int DEFAULT_DOCK_DP = 72;
    public static final int COMPACT_DOCK_DP = 64;

    /**
     * @param density     density the launcher draws with
     * @param hostDensity density of the display, which limits the dock ({@link DashboardGeometry#MAX_DOCK_DP})
     * @param percent     the size of the bar that the person chose
     */
    public static int dockPx(int height, float density, float hostDensity, int percent) {
        if (height <= 0 || !valid(density) || !valid(hostDensity)) throw new IllegalArgumentException("Invalid viewport");
        return DashboardGeometry.clampDock(Math.round(dockDp(height, density) * density * barPercent(percent) / 100f), height, hostDensity);
    }

    /** Within what a hand still hits and the apps can spare. */
    public static int barPercent(int percent) { return percent <= 0 ? 100 : Math.max(75, Math.min(140, percent)); }

    public static int dockDp(int height, float density) { return height / density < 440 ? COMPACT_DOCK_DP : DEFAULT_DOCK_DP; }

    private static boolean valid(float density) { return Float.isFinite(density) && density > 0; }
}
