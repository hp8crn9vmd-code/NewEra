package com.newera.launcher.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import com.newera.launcher.core.Palette;

/** Smoked glass with a soft reflection and a bevel. Both shaders are built when the bounds change. */
final class ProjectionGlass extends Drawable {
    private static final int SILVER = 0xffdbe7f5;
    private static final float[] BODY_STOPS = {0f, .13f, .52f, 1f};
    private static final float[] RIM_STOPS = {0f, .40f, 1f};
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final RectF edge = new RectF();
    private final float cornerRadius;
    private final float stroke;
    private final int[] bodyColors;
    private final int[] rimColors;
    private float drawnRadius;

    ProjectionGlass(Palette colors, float radius, float stroke, int tint, boolean raised) {
        cornerRadius = radius;
        this.stroke = stroke;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(stroke);
        boolean night = "night".equals(colors.id());
        float shine = night ? .095f : raised ? .23f : .16f;
        int upper = tint == 0 ? colors.surfaceHigh() : Ui.mix(colors.surfaceHigh(), tint, .16f);
        bodyColors = new int[]{
                translucent(Ui.mix(upper, SILVER, shine), 245),
                translucent(upper, 245),
                translucent(Ui.mix(colors.surface(), upper, .19f), 240),
                translucent(Ui.mix(colors.bg(), colors.surface(), .46f), 235)
        };
        rimColors = new int[]{
                Ui.mix(colors.outline(), SILVER, night ? .16f : raised ? .56f : .40f),
                Ui.mix(colors.outline(), upper, .30f),
                Ui.mix(colors.bg(), colors.outline(), .52f)
        };
    }

    @Override protected void onBoundsChange(Rect bounds) {
        edge.set(bounds);
        edge.inset(stroke / 2f, stroke / 2f);
        if (edge.isEmpty()) return;
        drawnRadius = Math.min(cornerRadius, Math.min(edge.width(), edge.height()) / 2f);
        float reflection = Math.min(edge.width() * .33f, edge.height() * .45f);
        body.setShader(new LinearGradient(edge.left, edge.top, edge.left + reflection, edge.bottom,
                bodyColors, BODY_STOPS, Shader.TileMode.CLAMP));
        rim.setShader(new LinearGradient(edge.left, edge.top, edge.right, edge.bottom,
                rimColors, RIM_STOPS, Shader.TileMode.CLAMP));
    }

    @Override public void draw(Canvas canvas) {
        if (edge.isEmpty()) return;
        canvas.drawRoundRect(edge, drawnRadius, drawnRadius, body);
        canvas.drawRoundRect(edge, drawnRadius, drawnRadius, rim);
    }

    @Override public void getOutline(Outline outline) {
        if (!edge.isEmpty()) outline.setRoundRect(getBounds(), drawnRadius);
    }

    @Override public void setAlpha(int alpha) {
        body.setAlpha(alpha);
        rim.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        body.setColorFilter(filter);
        rim.setColorFilter(filter);
        invalidateSelf();
    }

    @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    private static int translucent(int color, int alpha) { return (color & 0x00ffffff) | (alpha << 24); }
}
