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

import com.newera.launcher.core.Contrast;
import com.newera.launcher.core.IconTint;
import com.newera.launcher.core.Palette;

/**
 * Black glass that reflects the app on it. From below: the smoked body, which takes a breath of the icon's color; the
 * light of the icon, strongest around it and gone at the far side; the second color of the icon in the opposite corner;
 * and a thin bevel that catches the same light. Every icon shines equally bright ({@link IconTint#glow}), so that cards
 * of many colors are one set, and the light is weak enough wherever a name stands. The shaders are built when the size
 * or the light changes, never while drawing.
 */
public final class ProjectionGlass extends Drawable {
    private static final int SILVER = 0xffdbe7f5;
    /** How much of the light the glass reflects around the icon and in the far corner, of 255. */
    private static final int REFLECTION = 150, FAR = 74;
    private static final float NIGHT = .62f;
    /** A little more than WCAG AA asks for, as the two lights meet in the middle of a card. */
    private static final double READABLE = Contrast.AA_TEXT + .35, READABLE_MARK = 3.2;
    /** How strongly the body takes the color, as a step in OKLab. */
    private static final double BODY_TONE = .05;
    private static final float[] BODY_STOPS = {0f, .5f, 1f};
    private static final float[] RIM_STOPS = {0f, .45f, 1f};
    private static final float[] LIGHT_STOPS = {0f, .22f, .5f, .78f, 1f};
    private static final float[] LIGHT_FALLS = {1f, .74f, .34f, .10f, 0f};
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint far = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final RectF edge = new RectF();
    private final float cornerRadius, stroke, strength;
    private final int[] bodyColors, rimColors;
    private final Palette colors;
    /** A panel also holds quiet text; a card of an app holds its name only, so its light may be stronger. */
    private boolean quietText = true;
    private float lightX = .5f, lightY = .32f;
    private IconTint.Pair tint;
    private float drawnRadius;

    ProjectionGlass(Palette colors, float radius, float stroke, int tint) {
        cornerRadius = radius;
        this.colors = colors;
        this.stroke = stroke;
        this.tint = IconTint.Pair.of(tint);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(stroke);
        boolean night = Palette.NIGHT.id().equals(colors.id());
        strength = night ? NIGHT : 1f;
        bodyColors = new int[]{
                Ui.mix(Ui.mix(colors.surface(), colors.surfaceHigh(), .5f), SILVER, night ? .02f : .05f),
                Ui.mix(colors.bg(), colors.surface(), .85f),
                Ui.mix(colors.bg(), colors.surface(), .42f)
        };
        rimColors = new int[]{Ui.mix(colors.outline(), SILVER, night ? .10f : .34f),
                Ui.mix(colors.bg(), colors.outline(), .62f), Ui.mix(colors.bg(), colors.outline(), .38f)};
    }

    /** @param colors the colors of the icon on this glass */
    public void setReflection(IconTint.Pair colors) {
        if (tint.equals(colors) && !quietText) return;
        tint = colors;
        quietText = false;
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
        int near = IconTint.glow(tint.first()), other = IconTint.glow(tint.second());
        int away = other != 0 ? other : near;
        body.setShader(new LinearGradient(edge.left, edge.top, edge.left + Math.min(width, height) * .28f, edge.bottom,
                new int[]{translucent(toned(bodyColors[0]), 246), translucent(toned(bodyColors[1]), 243), translucent(bodyColors[2], 240)},
                BODY_STOPS, Shader.TileMode.CLAMP));
        light.setShader(near == 0 ? null : glow(edge.left + width * lightX, edge.top + height * lightY,
                Math.max(width * .72f, height * .95f), near, readable(near, lightY, REFLECTION * strength)));
        far.setShader(away == 0 ? null : glow(lightX > .6f ? edge.left : edge.right, edge.bottom,
                Math.max(width * .55f, height * .7f), away, readable(away, 1f, (other != 0 ? FAR : FAR * .55f) * strength)));
        rim.setShader(new LinearGradient(edge.left, edge.top, edge.left + width * .6f, edge.bottom,
                near == 0 ? rimColors : new int[]{Ui.mix(rimColors[0], near, .62f), Ui.mix(rimColors[1], near, .28f), Ui.mix(rimColors[2], away, .42f)},
                RIM_STOPS, Shader.TileMode.CLAMP));
    }

    /** As much of the light as the text bears in the middle of it, [height] of the way down, with a white app behind the glass. */
    private float readable(int light, float height, float alpha) {
        int glass = height < .5f ? Ui.mix(toned(bodyColors[0]), toned(bodyColors[1]), height * 2)
                : Ui.mix(toned(bodyColors[1]), bodyColors[2], height * 2 - 1);
        int ground = Ui.mix(glass, 0xffffffff, .055f);
        for (float left = alpha; left > 0; left -= 4) {
            int lit = Ui.mix(ground, light, left / 255f);
            if (Contrast.ratio(colors.text(), lit) >= READABLE && (!quietText ||
                    Contrast.ratio(colors.textMuted(), lit) >= READABLE && Contrast.ratio(colors.accent(), lit) >= READABLE_MARK)) return left;
        }
        return 0;
    }

    private int toned(int color) { return IconTint.tone(color, tint.first(), BODY_TONE * strength); }

    /** Light falls off quickly at first and slowly at the end; a straight fall would show a ring. */
    private static RadialGradient glow(float x, float y, float radius, int color, float alpha) {
        int[] falling = new int[LIGHT_FALLS.length];
        for (int i = 0; i < falling.length; i++) falling[i] = translucent(color, Math.round(alpha * LIGHT_FALLS[i]));
        return new RadialGradient(x, y, Math.max(1f, radius), falling, LIGHT_STOPS, Shader.TileMode.CLAMP);
    }

    @Override public void draw(Canvas canvas) {
        if (edge.isEmpty()) return;
        canvas.drawRoundRect(edge, drawnRadius, drawnRadius, body);
        if (far.getShader() != null) canvas.drawRoundRect(edge, drawnRadius, drawnRadius, far);
        if (light.getShader() != null) canvas.drawRoundRect(edge, drawnRadius, drawnRadius, light);
        canvas.drawRoundRect(edge, drawnRadius, drawnRadius, rim);
    }

    @Override public void getOutline(Outline outline) {
        if (!edge.isEmpty()) outline.setRoundRect(getBounds(), drawnRadius);
    }

    @Override public void setAlpha(int alpha) {
        for (Paint paint : new Paint[]{body, light, far, rim}) paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        for (Paint paint : new Paint[]{body, light, far, rim}) paint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    private static int translucent(int color, int alpha) { return (color & 0x00ffffff) | (alpha << 24); }
}
