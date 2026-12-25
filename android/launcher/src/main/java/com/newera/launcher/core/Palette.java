package com.newera.launcher.core;

/**
 * Themes: a small fixed set of palettes, no free color choice. DARK matches colors.xml
 * (checked by a test). NIGHT is a dimmer variant for night driving. Every palette keeps text,
 * muted text and accent at WCAG AA (4.5:1) on every surface and glass stop (ContrastTest).
 */
public record Palette(String id, int bg, int surface, int surfaceHigh, int outline,
                      int text, int textMuted, int accent, int accentDim,
                      int[] backdrop, int[] glass, int glassStroke, int[] dock, int dockStroke) {

    public static final Palette DARK = new Palette("dark",
            0xff101720, 0xff19232e, 0xff263443, 0xff394959,
            0xffeceff3, 0xffa9b8c8, 0xffa8c7e8, 0x33a8c7e8,
            new int[]{0xff192630, 0xff121b24, 0xff101720},
            new int[]{0xff263443, 0xff19232f, 0xff151d27}, 0xff394959,
            new int[]{0xff25323d, 0xff1b2732, 0xff18212b}, 0xff35434f);

    public static final Palette NIGHT = new Palette("night",
            0xff080d13, 0xff0f151c, 0xff172029, 0xff243039,
            0xffc4cad1, 0xff8794a3, 0xff86a3c2, 0x3386a3c2,
            new int[]{0xff0f171e, 0xff0a1016, 0xff080d13},
            new int[]{0xff172029, 0xff0f161d, 0xff0c1218}, 0xff243039,
            new int[]{0xff161e25, 0xff10171e, 0xff0e141a}, 0xff212b33);

    public static final Palette[] ALL = {DARK, NIGHT};

    /** Unknown or missing ids fall back to DARK, the default. */
    public static Palette of(String id) {
        for (Palette p : ALL) if (p.id.equals(id)) return p;
        return DARK;
    }

    /** Every surface text may sit on: the three named surfaces plus backdrop, glass and dock stops. */
    public int[] textSurfaces() {
        int[] all = new int[3 + backdrop.length + glass.length + dock.length];
        all[0] = bg; all[1] = surface; all[2] = surfaceHigh;
        int i = 3;
        for (int c : backdrop) all[i++] = c;
        for (int c : glass) all[i++] = c;
        for (int c : dock) all[i++] = c;
        return all;
    }
}
