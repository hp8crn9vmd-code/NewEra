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
            assertTrue(Color.red(surface.getPixel(160, 8)) > Color.red(surface.getPixel(160, 160)) + 10);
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

    private static Bitmap render(Palette colors, int ground) {
        Bitmap bitmap = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(ground);
        var glass = Ui.projectionPanel(RuntimeEnvironment.getApplication(), colors, 24, colors.accent(), true);
        glass.setBounds(0, 0, 320, 180);
        glass.draw(canvas);
        return bitmap;
    }
}
