package com.newera.launcher.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import com.newera.launcher.core.Palette;

/**
 * Black glass. Three layers: the smoked body, the light of the icon that lies behind it, and a thin bevel that catches
 * the light at the top. The light of the icon is faint, so that a row of glass reads as one material and text keeps
 * its contrast. The shaders are built when the size or the light changes, never while drawing.
 */
public final class ProjectionGlass extends Drawable {
    private static final int SILVER = 0xffdbe7f5;
    /** How much of the icon's color the glass reflects where it is strongest. */
    private static final int REFLECTION = 34, REFLECTION_NIGHT = 22;
    private static final float[] BODY_STOPS = {0f, .5f, 1f};
    private static final float[] RIM_STOPS = {0f, .35f, 1f};
    private static final float[] LIGHT_STOPS = {0f, .45f, 1f};
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final RectF edge = new RectF();
    private final float cornerRadius, stroke;
    private final int[] bodyColors, rimColors;
    private final int rimLit, reflection;
    private float lightX = .5f, lightY = .32f;
    private int tint;
    private float drawnRadius;

    ProjectionGlass(Palette colors, float radius, float stroke, int tint) {
        cornerRadius = radius;
        this.stroke = stroke;
        this.tint = tint;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(stroke);
        boolean night = Palette.NIGHT.id().equals(colors.id());
        reflection = night ? REFLECTION_NIGHT : REFLECTION;
        int lit = Ui.mix(Ui.mix(colors.surface(), colors.surfaceHigh(), .5f), SILVER, night ? .02f : .05f);
        bodyColors = new int[]{
                translucent(lit, 245),
                translucent(Ui.mix(colors.bg(), colors.surface(), .85f), 242),
                translucent(Ui.mix(colors.bg(), colors.surface(), .42f), 238)
        };
        rimLit = Ui.mix(colors.outline(), SILVER, night ? .10f : .34f);
        rimColors = new int[]{0, Ui.mix(colors.bg(), colors.outline(), .62f), Ui.mix(colors.bg(), colors.outline(), .38f)};
    }

    /** @param color the color of the icon on this glass, 0 for none */
    public void setReflection(int color) {
        if (tint == color) return;
        tint = color;
        build();
        invalidateSelf();
    }

    /** Where the icon stands, as shares of the width and the height. */
    public void setLight(float x, float y) {
        if (lightX == x && lightY == y) return;
        lightX = x;
        lightY = y;
        build();
        invalidateSelf();
    }

    @Override protected void onBoundsChange(Rect bounds) {
        edge.set(bounds);
        edge.inset(stroke / 2f, stroke / 2f);
        build();
    }

    private void build() {
        if (edge.isEmpty()) return;
        float width = edge.width(), height = edge.height();
        drawnRadius = Math.min(cornerRadius, Math.min(width, height) / 2f);
        body.setShader(new LinearGradient(edge.left, edge.top, edge.left + Math.min(width, height) * .28f, edge.bottom,
                bodyColors, BODY_STOPS, Shader.TileMode.CLAMP));
        light.setShader(tint == 0 ? null : new RadialGradient(edge.left + width * lightX, edge.top + height * lightY,
                Math.max(1f, Math.max(width * .62f, height * .8f)),
                new int[]{translucent(tint, reflection), translucent(tint, reflection * 2 / 5), translucent(tint, 0)},
                LIGHT_STOPS, Shader.TileMode.CLAMP));
        rimColors[0] = tint == 0 ? rimLit : Ui.mix(rimLit, tint, .22f);
        rim.setShader(new LinearGradient(edge.left, edge.top, edge.left + width * .45f, edge.bottom,
                rimColors, RIM_STOPS, Shader.TileMode.CLAMP));
    }

    @Override public void draw(Canvas canvas) {
        if (edge.isEmpty()) return;
        canvas.drawRoundRect(edge, drawnRadius, drawnRadius, body);
        if (tint != 0) canvas.drawRoundRect(edge, drawnRadius, drawnRadius, light);
        canvas.drawRoundRect(edge, drawnRadius, drawnRadius, rim);
    }

    @Override public void getOutline(Outline outline) {
        if (!edge.isEmpty()) outline.setRoundRect(getBounds(), drawnRadius);
    }

    @Override public void setAlpha(int alpha) {
        for (Paint paint : new Paint[]{body, light, rim}) paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        for (Paint paint : new Paint[]{body, light, rim}) paint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    private static int translucent(int color, int alpha) { return (color & 0x00ffffff) | (alpha << 24); }
}
