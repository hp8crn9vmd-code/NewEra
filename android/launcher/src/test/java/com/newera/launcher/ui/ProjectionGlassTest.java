package com.newera.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;

import com.newera.launcher.core.Contrast;
import com.newera.launcher.core.Palette;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, application = android.app.Application.class, qualifiers = "mdpi")
public class ProjectionGlassTest {
    @Test public void glassKeepsTheBlackCanvasAndShowsAReflection() {
        for (Palette theme : Palette.ALL) {
            Palette colors = theme.forProjection();
            assertEquals(Color.BLACK, colors.bg());
            Bitmap surface = render(colors, colors.bg());
            assertEquals(Color.BLACK, surface.getPixel(0, 0));
            assertTrue("The light falls off", brightness(surface.getPixel(160, 58)) > brightness(surface.getPixel(160, 170)) + 10);
            Bitmap overAnApp = render(colors, Color.WHITE);
            assertNotEquals(surface.getPixel(160, 80), overAnApp.getPixel(160, 80));
        }
    }

    @Test public void reflectedGlassStaysReadableEvenOverABrightApp() {
        for (Palette theme : Palette.ALL) {
            Palette colors = theme.forProjection();
            Bitmap surface = render(colors, Color.WHITE);
            for (int y = 6; y < 175; y += 12) {
                int background = surface.getPixel(160, y);
                assertTrue(Contrast.ratio(colors.text(), background) >= Contrast.AA_TEXT);
                assertTrue(Contrast.ratio(colors.textMuted(), background) >= Contrast.AA_TEXT);
                assertTrue(Contrast.ratio(colors.accent(), background) >= 3);
            }
        }
    }

    /** The color of an icon is seen at a glance, and it is light from the icon, not paint on the whole card. */
    @Test public void theIconLightsTheGlassAroundIt() {
        for (Palette theme : Palette.ALL) {
            Palette colors = theme.forProjection();
            Bitmap plain = card(colors, 0), red = card(colors, 0xffff3b30);
            int near = Color.red(red.getPixel(160, 58)) - Color.red(plain.getPixel(160, 58));
            assertTrue("seen: " + near, near >= 55);
            assertTrue("weaker at the corner", Color.red(red.getPixel(300, 165)) - Color.red(plain.getPixel(300, 165)) <= near / 2);
        }
    }

    @Test public void aSecondColorStandsInTheOppositeCorner() {
        Palette colors = Palette.DARK.forProjection();
        var glass = Ui.projectionPanel(RuntimeEnvironment.getApplication(), colors, 24, 0);
        glass.setLight(.15f, .5f);
        glass.setReflection(new com.newera.launcher.core.IconTint.Pair(0xff1a73e8, 0xffea4335));
        Bitmap card = draw(glass, colors.bg());
        int beside = card.getPixel(60, 90), corner = card.getPixel(296, 166);
        assertTrue(Color.blue(beside) > Color.red(beside) + 40);
        assertTrue(Color.red(corner) > Color.blue(corner) + 10);
    }

    /** Any icon may light a card, a white or yellow one too. The name stands beside or below the icon. */
    @Test public void textStaysReadableOnTheStrongestReflection() {
        for (Palette theme : Palette.ALL) for (int r = 0; r < 256; r += 51) for (int g = 0; g < 256; g += 51) for (int b = 0; b < 256; b += 51) {
            int tint = 0xff000000 | r << 16 | g << 8 | b;
            Palette colors = theme.forProjection();
            Bitmap surface = card(colors, tint);
            for (int y = 6; y < 175; y += 24) assertTrue(Integer.toHexString(tint) + " at " + y, Contrast.ratio(colors.text(), surface.getPixel(160, y)) >= Contrast.AA_TEXT);
        }
    }

    private static int brightness(int color) { return Math.round(Color.luminance(color) * 1000); }

    /** A panel in the color of the theme, such as the one for voice. It holds quiet text too. */
    private static Bitmap render(Palette colors, int ground) {
        return draw(Ui.projectionPanel(RuntimeEnvironment.getApplication(), colors, 24, colors.accent()), ground);
    }

    /** A card with an icon of this color. */
    private static Bitmap card(Palette colors, int tint) {
        var glass = Ui.projectionPanel(RuntimeEnvironment.getApplication(), colors, 24, 0);
        glass.setReflection(com.newera.launcher.core.IconTint.Pair.of(tint));
        return draw(glass, colors.bg());
    }

    private static Bitmap draw(ProjectionGlass glass, int ground) {
        Bitmap bitmap = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(ground);
        glass.setBounds(0, 0, 320, 180);
        glass.draw(canvas);
        return bitmap;
    }
}
