package com.newera.launcher.ui;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import com.newera.launcher.core.IconTint;

import java.util.Map;
import java.util.WeakHashMap;

/** The colors that an app icon throws on the glass below it. Used on the UI thread. */
public final class IconLight {
    private static final int SAMPLE_PX = 24;
    /** Scrolling binds the same pictures again and again; each is measured once. */
    private static final Map<Bitmap, IconTint.Pair> known = new WeakHashMap<>();

    private IconLight() {}

    /** @return none for no picture and for one without a color */
    public static IconTint.Pair of(Drawable icon) {
        Bitmap picture = icon instanceof BitmapDrawable drawn ? drawn.getBitmap() : null;
        if (icon == null) return IconTint.Pair.NONE;
        IconTint.Pair measured = picture == null ? null : known.get(picture);
        if (measured != null) return measured;
        IconTint.Pair colors = measure(icon);
        if (picture != null) known.put(picture, colors);
        return colors;
    }

    /** From a small copy. The place of the icon on the screen is not touched. */
    private static IconTint.Pair measure(Drawable icon) {
        Bitmap small = Bitmap.createBitmap(SAMPLE_PX, SAMPLE_PX, Bitmap.Config.ARGB_8888);
        Rect place = icon.copyBounds();
        icon.setBounds(0, 0, SAMPLE_PX, SAMPLE_PX);
        try {
            icon.draw(new Canvas(small));
            int[] pixels = new int[SAMPLE_PX * SAMPLE_PX];
            small.getPixels(pixels, 0, SAMPLE_PX, 0, 0, SAMPLE_PX, SAMPLE_PX);
            return IconTint.pair(pixels);
        } catch (RuntimeException cannotBeCopied) {
            return IconTint.Pair.NONE;
        } finally {
            icon.setBounds(place);
            small.recycle();
        }
    }
}
