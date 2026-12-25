package com.newera.launcher.core;

/**
 * One gray ground, one ink, fine lines between the parts, and a single orange that marks one thing at a time.
 * There are two of them, the dark one for a car at night and the light one for the day; no free color choice.
 * Both match colors.xml (checked by a test). Text and muted text keep WCAG AA (4.5:1) on the ground, and so does
 * the ink on the orange. The orange itself never carries words.
 */
public record Palette(String id, int bg, int surface, int line, int text, int textMuted, int accent, int onAccent) {

    public static final Palette DARK = new Palette("dark",
            0xff3a3a3a, 0xff464646, 0xff858585, 0xffe3e3e3, 0xffb4b4b4, 0xfff25511, 0xff1e1e1e);

    public static final Palette LIGHT = new Palette("light",
            0xffd6d6d6, 0xffcacaca, 0xff8a8a8a, 0xff2d2d2d, 0xff505050, 0xfff25511, 0xff1e1e1e);

    public static final Palette[] ALL = {DARK, LIGHT};

    /** Unknown, missing and retired ids ("night") fall back to DARK, the default. */
    public static Palette of(String id) {
        for (Palette p : ALL) if (p.id.equals(id)) return p;
        return DARK;
    }

    /** The mark of a touch: the ink, seen through. */
    public int press() { return text & 0x00ffffff | 0x2e000000; }

    /** Every surface that text may sit on. */
    public int[] textSurfaces() { return new int[]{bg, surface}; }
}
