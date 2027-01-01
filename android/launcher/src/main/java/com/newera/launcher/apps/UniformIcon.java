package com.newera.launcher.apps;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import com.newera.launcher.core.Palette;

import java.util.function.IntBinaryOperator;

/** Gives every app icon the same outline and size, so that both car screens read as one set. */
public final class UniformIcon {
    private UniformIcon() {}

    public static final int PLATE = Palette.DARK.surfaceHigh();
    /** The corner, as a share of the side. */
    public static final float CORNER = .24f;

    /** What the opaque part of an icon looks like, measured on a square bitmap. */
    public record Shape(int left, int top, int right, int bottom, int opaque) {
        public int width() { return right - left; }
        public int height() { return bottom - top; }
        /** A square or round icon is already complete. A bare symbol needs a plate behind it. */
        public boolean complete() {
            return width() > 0 && height() > 0 && opaque >= .74f * width() * height()
                    && Math.min(width(), height()) >= .85f * Math.max(width(), height());
        }

        /** @param alpha the opacity at x, y */
        public static Shape measure(int size, IntBinaryOperator alpha) {
            int left = size, top = size, right = 0, bottom = 0, opaque = 0;
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
                if (alpha.applyAsInt(x, y) <= 128) continue;
                opaque++;
                left = Math.min(left, x);
                right = Math.max(right, x + 1);
                top = Math.min(top, y);
                bottom = y + 1;
            }
            return opaque == 0 ? new Shape(0, 0, 0, 0, 0) : new Shape(left, top, right, bottom, opaque);
        }
    }

    /** Runs on the loading thread. An icon that cannot be redrawn is shown as Android gives it. */
    public static Drawable of(Drawable source, Resources resources, int size) {
        try {
            Bitmap result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(result);
            if (source instanceof AdaptiveIconDrawable adaptive) {
                Bitmap layers = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                Canvas layer = new Canvas(layers);
                int outside = size / 4; // The visible part is 72 of the 108 units of each layer.
                for (Drawable part : new Drawable[]{adaptive.getBackground(), adaptive.getForeground()}) {
                    if (part == null) continue;
                    part.setBounds(-outside, -outside, size + outside, size + outside);
                    part.draw(layer);
                }
                round(canvas, layers, new Rect(0, 0, size, size), size);
            } else {
                Bitmap picture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                source.setBounds(0, 0, size, size);
                source.draw(new Canvas(picture));
                int[] pixels = new int[size * size];
                picture.getPixels(pixels, 0, size, 0, 0, size, size);
                Shape shape = Shape.measure(size, (x, y) -> pixels[y * size + x] >>> 24);
                if (shape.opaque() == 0) return source;
                Rect content = new Rect(shape.left(), shape.top(), shape.right(), shape.bottom());
                // A full square gets the corners of the others. A round icon ends inside them and stays as it is.
                if (shape.complete()) round(canvas, picture, content, size);
                else {
                    Paint plate = new Paint(Paint.ANTI_ALIAS_FLAG);
                    plate.setColor(PLATE);
                    canvas.drawRoundRect(0, 0, size, size, size * CORNER, size * CORNER, plate);
                    float scale = size * .66f / Math.max(shape.width(), shape.height());
                    float w = shape.width() * scale, h = shape.height() * scale;
                    canvas.drawBitmap(picture, content,
                            new RectF((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2), new Paint(Paint.FILTER_BITMAP_FLAG));
                }
            }
            result.setHasMipMap(true);
            return new BitmapDrawable(resources, result);
        } catch (RuntimeException cannotBeRedrawn) {
            return source;
        }
    }

    /** A part of a picture, with the corners of an icon. */
    public static void round(Canvas canvas, Bitmap picture, Rect part, int size) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        BitmapShader shader = new BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix fit = new Matrix();
        fit.setRectToRect(new RectF(part), new RectF(0, 0, size, size), Matrix.ScaleToFit.FILL);
        shader.setLocalMatrix(fit);
        paint.setShader(shader);
        canvas.drawRoundRect(0, 0, size, size, size * CORNER, size * CORNER, paint);
    }
}
