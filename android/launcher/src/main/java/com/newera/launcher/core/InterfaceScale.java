package com.newera.launcher.core;

/**
 * Head units with a low density make everything small. The launcher draws itself larger there, so
 * that a control keeps the size of a fingertip. The open app is not affected, and a density chosen
 * by the user still makes the launcher smaller or larger.
 */
public final class InterfaceScale {
    private InterfaceScale() {}

    /** A screen this high in dp needs no change. */
    static final int REFERENCE_HEIGHT_DP = 640;

    public static float factor(int widthDp, int heightDp) {
        int shorter = Math.min(widthDp, heightDp);
        return shorter <= REFERENCE_HEIGHT_DP ? 1f : (float) Math.pow(shorter / (double) REFERENCE_HEIGHT_DP, .6);
    }
}
