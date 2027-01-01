package com.newera.launcher.core;

/** The color that a driver remembers an icon by, for the surface of its card. */
public final class IconTint {
    private IconTint() {}

    private static final int HUES = 12;

    /** The two colors of an icon that its card reflects. 0 stands for none. */
    public record Pair(int first, int second) {
        public static final Pair NONE = new Pair(0, 0);
        public static Pair of(int color) { return color == 0 ? NONE : new Pair(color, 0); }
    }

    /** The strongest color among the pixels, or 0 for an icon without one, such as a black and white one. */
    public static int of(int[] pixels) { return pair(pixels).first(); }

    /** The strongest color, and another that is clearly different from it and not much weaker. */
    public static Pair pair(int[] pixels) {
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
        int best = 0, next = -1;
        for (int i = 1; i < HUES; i++) if (weight[i] > weight[best]) best = i;
        if (weight[best] <= seen * .04) return Pair.NONE;
        for (int i = 0; i < HUES; i++) {
            int apart = Math.floorMod(i - best, HUES);
            if (apart >= 2 && apart <= HUES - 2 && (next < 0 || weight[i] > weight[next])) next = i;
        }
        if (weight[next] < weight[best] * .3) next = -1;
        return new Pair(mean(best, weight, red, green, blue), next < 0 ? 0 : mean(next, weight, red, green, blue));
    }

    private static int mean(int bin, double[] weight, double[] red, double[] green, double[] blue) {
        double w = weight[bin];
        return 0xff000000 | (int) Math.round(red[bin] / w) << 16 | (int) Math.round(green[bin] / w) << 8 | (int) Math.round(blue[bin] / w);
    }

    /**
     * The icon's color as light. A dark blue icon and a bright green one light their cards equally, so that no card
     * outshines its neighbor. Yellow stays lighter and turns to gold, because a darker one is olive.
     */
    public static int glow(int tint) {
        if (tint == 0) return 0;
        double[] color = lab(tint);
        double chroma = Math.hypot(color[1], color[2]);
        if (chroma < .02) return 0;
        double hue = Math.toDegrees(Math.atan2(color[2], color[1]));
        double light = hue > 60 && hue < 125 ? .80 : hue > 38 && hue <= 60 ? .72 : .64;
        if (hue > 84 && hue < 125) hue = 84; // Gold.
        double a = Math.cos(Math.toRadians(hue)), b = Math.sin(Math.toRadians(hue));
        for (double c = Math.max(.13, Math.min(.2, chroma)); c > .01; c *= .95) {
            int glow = rgb(light, a * c, b * c);
            if (glow != 0) return glow;
        }
        return tint;
    }

    /**
     * The surface in the color of the icon. It keeps the lightness of the surface, so that all cards weigh the same
     * whatever the color, and text is as readable on each as on the plain one. A strength that the screen cannot show
     * at this lightness is reduced. No card is brown: see below.
     *
     * @param tint 0 for an icon without a color, which gets the plain surface
     */
    public static int tone(int surface, int tint, double strength) {
        if (tint == 0) return surface;
        double light = lab(surface)[0];
        double[] color = lab(tint);
        double chroma = Math.hypot(color[1], color[2]);
        if (chroma < .01) return surface;
        double hue = Math.toDegrees(Math.atan2(color[2], color[1]));
        // At this lightness orange and yellow are brown, so such an icon stands on the plain surface.
        if (hue > 38 && hue < 112) return surface;
        // Red and olive turn brown as well: they become wine and a clear green.
        if (hue > 0 && hue <= 38) hue *= .2; else if (hue >= 112 && hue < 152) hue = 152;
        double a = Math.cos(Math.toRadians(hue)), b = Math.sin(Math.toRadians(hue));
        for (double c = strength; c > .004; c *= .92) {
            int tone = rgb(light, a * c, b * c);
            if (tone != 0) return tone;
        }
        return surface;
    }

    /** OKLab: equal steps look equal, unlike in RGB, where yellow is far lighter than blue. */
    static double[] lab(int color) {
        double r = linear(color >> 16 & 255), g = linear(color >> 8 & 255), b = linear(color & 255);
        double l = Math.cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b);
        double m = Math.cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b);
        double s = Math.cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b);
        return new double[]{.2104542553 * l + .7936177850 * m - .0040720468 * s,
                1.9779984951 * l - 2.4285922050 * m + .4505937099 * s,
                .0259040371 * l + .7827717662 * m - .8086757660 * s};
    }

    /** @return the color, or 0 if no screen can show it */
    private static int rgb(double light, double a, double b) {
        double l = Math.pow(light + .3963377774 * a + .2158037573 * b, 3);
        double m = Math.pow(light - .1055613458 * a - .0638541728 * b, 3);
        double s = Math.pow(light - .0894841775 * a - 1.2914855480 * b, 3);
        double[] parts = {4.0767416621 * l - 3.3077115913 * m + .2309699292 * s,
                -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s,
                -.0041960863 * l - .7034186147 * m + 1.7076147010 * s};
        int color = 0xff;
        for (double part : parts) {
            if (part < -.0005 || part > 1.0005) return 0;
            double v = Math.max(0, Math.min(1, part));
            color = color << 8 | (int) Math.round(255 * (v <= .0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - .055));
        }
        return color;
    }

    private static double linear(int channel) {
        double c = channel / 255.0;
        return c <= .04045 ? c / 12.92 : Math.pow((c + .055) / 1.055, 2.4);
    }
}
