package com.newera.launcher.core;

/** The color that a driver remembers an icon by, for the surface of its card. */
public final class IconTint {
    private IconTint() {}

    private static final int HUES = 12;

    /** The strongest color among the pixels, or 0 for an icon without one, such as a black and white one. */
    public static int of(int[] pixels) {
        double[] weight = new double[HUES], red = new double[HUES], green = new double[HUES], blue = new double[HUES];
        int seen = 0;
        for (int pixel : pixels) {
            if (pixel >>> 24 < 128) continue;
            seen++;
            int r = pixel >> 16 & 255, g = pixel >> 8 & 255, b = pixel & 255;
            int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), range = max - min;
            if (range < 40) continue;
            double hue = max == r ? (g - b) / (double) range : max == g ? 2 + (b - r) / (double) range : 4 + (r - g) / (double) range;
            int bin = Math.floorMod((int) Math.round(hue * HUES / 6), HUES);
            double w = range / 255.0;
            weight[bin] += w; red[bin] += w * r; green[bin] += w * g; blue[bin] += w * b;
        }
        int best = 0;
        for (int i = 1; i < HUES; i++) if (weight[i] > weight[best]) best = i;
        if (weight[best] <= seen * .04) return 0;
        double w = weight[best];
        return 0xff000000 | (int) Math.round(red[best] / w) << 16 | (int) Math.round(green[best] / w) << 8 | (int) Math.round(blue[best] / w);
    }

    /** The surface with a share of the color. The text stays readable on it, whatever the icon ({@link Contrast}). */
    public static int over(int surface, int tint, float share, int text) {
        if (tint == 0) return surface;
        // A bright color, such as yellow, becomes darker instead of paler.
        while (Contrast.ratio(text, tint) < 7) tint = mix(tint, 0xff000000, .08f);
        return mix(surface, tint, share);
    }

    static int mix(int from, int to, float share) {
        int color = 0xff;
        for (int shift = 16; shift >= 0; shift -= 8)
            color = color << 8 | Math.round((from >> shift & 255) * (1 - share) + (to >> shift & 255) * share);
        return color;
    }
}
