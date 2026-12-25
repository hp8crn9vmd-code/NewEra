package com.newera.launcher.core;

/** Pure dock visibility policy; preserve touch cells and favorites before optional decoration. */
public final class DockPresentation {
    private DockPresentation() {}

    public static boolean showClock(boolean requested, boolean vertical, int extentPx, int paddingPx,
                                    int cellPx, int primaryCount, int favoriteCount, int clockPx) {
        if (!requested || vertical || extentPx<=0 || paddingPx<0 || cellPx<=0
                || primaryCount<0 || favoriteCount<0 || clockPx<=0) return false;
        long needed=(long)paddingPx+((long)primaryCount+Math.max(1,favoriteCount))*cellPx+clockPx;
        return extentPx>=needed;
    }
}
