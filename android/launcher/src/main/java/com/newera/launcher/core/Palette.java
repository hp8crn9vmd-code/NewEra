package com.newera.launcher.core;

/**
 * The colors of everything that NewEra shows, on the phone and in the car: a deep blue ground, surfaces that rise from
 * it in two steps, and one light blue for what is active. NIGHT is a dimmer variant for driving at night. There is no
 * free color choice. DARK matches colors.xml (checked by a test). Text, muted text and the accent keep WCAG AA (4.5:1)
 * on every surface, also on the cards in the colors of the apps ({@link IconTint}).
 */
public record Palette(String id, int bg, int surface, int surfaceHigh, int outline,
                      int text, int textMuted, int accent, int onAccent) {

    public static final Palette DARK = new Palette("dark",
            0xff0e141b, 0xff19222c, 0xff273440, 0xff3b4b59,
            0xffeef2f7, 0xffabb9c8, 0xffa9cdf2, 0xff0c1a28);

    public static final Palette NIGHT = new Palette("night",
            0xff070b10, 0xff10161d, 0xff1a232c, 0xff2a3641,
            0xffc6ccd3, 0xff8c99a7, 0xff88a7c6, 0xff0a141e);

    public static final Palette[] ALL = {DARK, NIGHT};

    /** Unknown, missing and retired ids ("light") fall back to DARK, the default. */
    public static Palette of(String id) {
        for (Palette p : ALL) if (p.id.equals(id)) return p;
        return DARK;
    }

    /** The answer to a touch: the accent, seen through. */
    public int accentDim() { return accent & 0x00ffffff | 0x33000000; }

    /** Every surface that text may sit on. */
    public int[] textSurfaces() { return new int[]{bg, surface, surfaceHigh}; }
}
