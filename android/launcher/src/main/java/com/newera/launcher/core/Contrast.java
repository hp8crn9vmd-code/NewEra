package com.newera.launcher.core;

/** WCAG 2 contrast ratio between two opaque sRGB colors (0xAARRGGBB; alpha ignored). */
public final class Contrast {
    /** WCAG 2 AA minimum for normal-size text. */
    public static final double AA_TEXT = 4.5;

    private Contrast() {}

    public static double ratio(int first, int second) {
        double a = luminance(first), b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    static double luminance(int color) {
        return 0.2126 * channel(color >> 16) + 0.7152 * channel(color >> 8) + 0.0722 * channel(color);
    }

    private static double channel(int value) {
        double c = (value & 0xff) / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
