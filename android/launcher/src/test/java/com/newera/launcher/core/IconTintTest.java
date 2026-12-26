package com.newera.launcher.core;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.*;

public class IconTintTest {
    @Test public void theStrongestColorWins() {
        int[] icon = new int[100];
        Arrays.fill(icon, 0xffffffff);
        Arrays.fill(icon, 0, 30, 0xff1e8e3e);
        Arrays.fill(icon, 30, 40, 0xffea4335);
        assertEquals(0xff1e8e3e, IconTint.of(icon));
    }

    @Test public void anIconWithoutAColorHasNone() {
        int[] icon = new int[100];
        Arrays.fill(icon, 0, 50, 0xff101010);
        Arrays.fill(icon, 50, 90, 0xfff0f0f0);
        assertEquals(0, IconTint.of(icon));
        icon[0] = 0xffff0000;
        assertEquals("One pixel is not the color of an icon", 0, IconTint.of(icon));
        assertEquals("Transparent", 0, IconTint.of(new int[100]));
        assertEquals(0, IconTint.of(new int[0]));
    }

    /** Any icon may stand on a card, a white or yellow one too. */
    @Test public void theNameStaysReadableOnEveryCard() {
        for (Palette palette : Palette.ALL) for (int surface : new int[]{palette.surface(), palette.surfaceHigh()})
            for (int tint : colors()) {
                int card = IconTint.tone(surface, tint, .075);
                assertTrue(Integer.toHexString(card), Contrast.ratio(palette.text(), card) >= 7);
                assertTrue(Integer.toHexString(card), Contrast.ratio(palette.textMuted(), card) >= Contrast.AA_TEXT);
            }
    }

    /** Six cards of six colors look like one set, none is brighter than its neighbors. */
    @Test public void everyCardIsAsDarkAsThePlainOne() {
        for (Palette palette : Palette.ALL) for (int tint : colors()) {
            int card = IconTint.tone(palette.surfaceHigh(), tint, .075);
            assertEquals(Integer.toHexString(card), IconTint.lab(palette.surfaceHigh())[0], IconTint.lab(card)[0], .01);
        }
    }

    @Test public void aCardHasTheColorOfItsIcon() {
        int surface = Palette.DARK.surfaceHigh();
        int red = IconTint.tone(surface, 0xffd03030, .075), green = IconTint.tone(surface, 0xff30a040, .075), blue = IconTint.tone(surface, 0xff3060d0, .075);
        assertTrue((red >> 16 & 255) > (red >> 8 & 255) && (red >> 16 & 255) > (red & 255));
        assertTrue((green >> 8 & 255) > (green >> 16 & 255) && (green >> 8 & 255) > (green & 255));
        assertTrue((blue & 255) > (blue >> 16 & 255) && (blue & 255) > (blue >> 8 & 255));
        assertEquals("No color, no change", surface, IconTint.tone(surface, 0, .075));
        assertEquals("Gray is no color", surface, IconTint.tone(surface, 0xff808080, .075));
    }

    /** Dark orange, yellow, olive and red are seen as brown, which no icon has. */
    @Test public void noCardIsBrown() {
        for (Palette palette : Palette.ALL) for (int surface : new int[]{palette.surface(), palette.surfaceHigh()})
            for (int tint : colors()) for (double strength : new double[]{.055, .075}) {
                int card = IconTint.tone(surface, tint, strength);
                if (card == surface) continue;
                double[] lab = IconTint.lab(card);
                double hue = Math.toDegrees(Math.atan2(lab[2], lab[1]));
                assertTrue(Integer.toHexString(tint) + " gives " + Integer.toHexString(card) + " with hue " + hue, hue < 20 || hue > 140);
            }
    }

    private static int[] colors() {
        int[] colors = new int[216];
        int n = 0;
        for (int r = 0; r < 256; r += 51) for (int g = 0; g < 256; g += 51) for (int b = 0; b < 256; b += 51)
            colors[n++] = 0xff000000 | r << 16 | g << 8 | b;
        return colors;
    }
}
