package com.newera.launcher.core;

import static org.junit.Assert.*;

import java.util.Map;
import org.junit.Test;

public class PaletteTest {
    @Test public void bothPalettesMatchTheShippedResources() throws Exception {
        Map<String, Integer> xml = ContrastTest.palette();
        for (Palette p : Palette.ALL) {
            String of = p == Palette.LIGHT ? "light_" : "";
            assertEquals((int) xml.get(of + "bg"), p.bg());
            assertEquals((int) xml.get(of + "surface"), p.surface());
            assertEquals((int) xml.get(of + "line"), p.line());
            assertEquals((int) xml.get(of + "text"), p.text());
            assertEquals((int) xml.get(of + "text_muted"), p.textMuted());
            assertEquals((int) xml.get(of + "accent"), p.accent());
            assertEquals((int) xml.get(of + "on_accent"), p.onAccent());
        }
    }

    @Test public void everyPaletteKeepsTextReadableOnEverySurface() {
        for (Palette p : Palette.ALL) {
            for (int fg : new int[]{p.text(), p.textMuted()})
                for (int bg : p.textSurfaces()) atLeast(Contrast.AA_TEXT, p, fg, bg);
            atLeast(Contrast.AA_TEXT, p, p.onAccent(), p.accent());
            // A message is written in the ground on the ink.
            atLeast(Contrast.AA_TEXT, p, p.bg(), p.text());
        }
    }

    /** The orange is the only color: everything else is a shade of gray. */
    @Test public void onlyTheAccentHasAColor() {
        for (Palette p : Palette.ALL) {
            for (int gray : new int[]{p.bg(), p.surface(), p.line(), p.text(), p.textMuted(), p.onAccent()}) {
                assertEquals(gray >> 16 & 0xff, gray >> 8 & 0xff);
                assertEquals(gray >> 8 & 0xff, gray & 0xff);
            }
            assertEquals(Palette.DARK.accent(), p.accent());
        }
        assertTrue(Contrast.luminance(Palette.DARK.bg()) < Contrast.luminance(Palette.DARK.text()));
        assertTrue(Contrast.luminance(Palette.LIGHT.bg()) > Contrast.luminance(Palette.LIGHT.text()));
    }

    @Test public void unknownIdsFallBackToDark() {
        assertSame(Palette.DARK, Palette.of(null));
        assertSame(Palette.DARK, Palette.of("purple"));
        assertSame("Retired", Palette.DARK, Palette.of("night"));
        assertSame(Palette.LIGHT, Palette.of("light"));
        assertSame(Palette.DARK, Palette.of("dark"));
    }

    private static void atLeast(double least, Palette p, int fg, int bg) {
        double ratio = Contrast.ratio(fg, bg);
        assertTrue(p.id() + " " + Integer.toHexString(fg) + " on " + Integer.toHexString(bg) + " = " + ratio, ratio >= least);
    }
}
