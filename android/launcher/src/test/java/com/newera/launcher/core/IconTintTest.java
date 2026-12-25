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
        for (Palette palette : Palette.ALL) for (int surface : palette.glass()) {
            double plain = Contrast.ratio(palette.text(), surface);
            assertEquals("No color, no change", surface, IconTint.over(surface, 0, .85f, palette.text()));
            for (int r = 0; r < 256; r += 51) for (int g = 0; g < 256; g += 51) for (int b = 0; b < 256; b += 51) {
                int card = IconTint.over(surface, 0xff000000 | r << 16 | g << 8 | b, .85f, palette.text());
                assertTrue(Integer.toHexString(card), Contrast.ratio(palette.text(), card) >= Math.min(7, plain));
            }
        }
    }
}
