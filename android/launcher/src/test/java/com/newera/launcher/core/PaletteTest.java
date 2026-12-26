package com.newera.launcher.core;

import static org.junit.Assert.*;

import java.util.Map;
import org.junit.Test;

public class PaletteTest {
    @Test public void darkMatchesTheShippedResources() throws Exception {
        Map<String, Integer> xml = ContrastTest.palette();
        Palette d = Palette.DARK;
        assertEquals((int) xml.get("bg"), d.bg());
        assertEquals((int) xml.get("surface"), d.surface());
        assertEquals((int) xml.get("surface_high"), d.surfaceHigh());
        assertEquals((int) xml.get("outline"), d.outline());
        assertEquals((int) xml.get("text"), d.text());
        assertEquals((int) xml.get("text_muted"), d.textMuted());
        assertEquals((int) xml.get("accent"), d.accent());
        assertEquals((int) xml.get("on_accent"), d.onAccent());
    }

    @Test public void everyPaletteKeepsTextReadableOnEverySurface() {
        for (Palette p : Palette.ALL)
            for (int fg : new int[]{p.text(), p.textMuted(), p.accent()})
                for (int bg : p.textSurfaces()) {
                    double ratio = Contrast.ratio(fg, bg);
                    assertTrue(p.id() + " " + Integer.toHexString(fg) + " on " + Integer.toHexString(bg) + " = " + ratio,
                            ratio >= Contrast.AA_TEXT);
                }
    }

    @Test public void textOnTheAccentIsReadable() {
        for (Palette p : Palette.ALL) assertTrue(p.id(), Contrast.ratio(p.onAccent(), p.accent()) >= Contrast.AA_TEXT);
    }

    @Test public void nightIsDimmerThanDark() {
        assertTrue(Contrast.luminance(Palette.NIGHT.text()) < Contrast.luminance(Palette.DARK.text()));
        assertTrue(Contrast.luminance(Palette.NIGHT.surfaceHigh()) < Contrast.luminance(Palette.DARK.surfaceHigh()));
        assertTrue(Contrast.luminance(Palette.NIGHT.accent()) < Contrast.luminance(Palette.DARK.accent()));
    }

    @Test public void unknownIdsFallBackToDark() {
        assertSame(Palette.DARK, Palette.of(null));
        assertSame(Palette.DARK, Palette.of("purple"));
        assertSame("A choice of 0.0.44 that is gone", Palette.DARK, Palette.of("light"));
        assertSame(Palette.NIGHT, Palette.of("night"));
        assertSame(Palette.DARK, Palette.of("dark"));
    }
}
