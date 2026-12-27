package com.newera.launcher.core;

/**
 * The colors of everything that NewEra shows, on the phone and in the car: Onyx and Platinum. The ground is black, two
 * surfaces rise from it in neutral grays, and platinum marks what is active or comes next. NIGHT is a dimmer variant
 * for driving at night. There is no free color choice. DARK matches colors.xml (checked by a test). Text, muted text
 * and the accent keep WCAG AA (4.5:1) on every surface, also on the cards in the colors of the apps ({@link IconTint}).
 */
public record Palette(String id, int bg, int surface, int surfaceHigh, int outline,
                      int text, int textMuted, int accent, int onAccent) {

    public static final Palette DARK = new Palette("dark",
            0xff0a0b0d, 0xff15171a, 0xff23262b, 0xff454a52,
            0xfff5f6f8, 0xffa9aeb7, 0xffeceef2, 0xff0f1114);

    public static final Palette NIGHT = new Palette("night",
            0xff000000, 0xff0c0d0f, 0xff17191c, 0xff31353b,
            0xffc4c7cc, 0xff888d95, 0xffb4b8bf, 0xff0a0b0d);

    // Smoked glass sits on true black in both projected themes.
    private static final Palette CAR_DARK = new Palette("dark",
            0xff000000, 0xff15191f, 0xff2e3540, 0xff505e70,
            0xfff4f7fb, 0xffafb9c6, 0xffa1d9ea, 0xff080e14);
    private static final Palette CAR_NIGHT = new Palette("night",
            0xff000000, 0xff0e1116, 0xff242a33, 0xff3d4a5b,
            0xffcdd5df, 0xff9ba6b5, 0xff84bacb, 0xff080e14);

    public Palette forProjection() { return NIGHT.id.equals(id) ? CAR_NIGHT : CAR_DARK; }

    /**
     * What a state means: done, needed, failed or ending. They never decorate and never fill a surface: a yellow or
     * red as dark as a surface is seen as brown.
     */
    public static final int SUCCESS = 0xff5edba6, WARNING = 0xffffc65c, DANGER = 0xffff9c96;
    /** Behind white: a button that ends or removes something, and a switch that is on. */
    public static final int DANGER_FILL = 0xffb3303a, SUCCESS_FILL = 0xff17805a;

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
