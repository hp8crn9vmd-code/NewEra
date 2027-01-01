package com.newera.launcher.core;

/**
 * Head units with a low density make everything small. The launcher draws itself larger there, so
 * that a control keeps the size of a fingertip. The open app is not affected. How much larger depends
 * only on the pixels of the screen: another size of everything, chosen by the user, changes the
 * launcher and its bar exactly as much as the apps.
 */
public final class InterfaceScale {
    private InterfaceScale() {}

    /** A screen this high in dp needs no change. */
    static final int REFERENCE_HEIGHT_DP = 640;

    /** A page less high than this has no room for its buttons, whatever the size of everything. */
    static final int SMALLEST_HEIGHT_DP = 380;

    public static float factor(int widthDp, int heightDp, int densityDpi) {
        int shorter = Math.min(widthDp, heightDp);
        if (shorter <= 0 || densityDpi <= 0) return 1f;
        float pixels = shorter * densityDpi / 160f;
        float automatic = pixels * 160 / automaticDensity(pixels);
        float larger = automatic <= REFERENCE_HEIGHT_DP ? 1f : (float) Math.pow(automatic / REFERENCE_HEIGHT_DP, .6);
        return Math.max(1f, Math.min(larger, shorter / (float) SMALLEST_HEIGHT_DP));
    }

    /** What NewEra chooses by itself for a car screen of this shorter side. */
    private static float automaticDensity(float shorterPixels) { return Math.max(120f, 160f * shorterPixels / 900f); }
}
