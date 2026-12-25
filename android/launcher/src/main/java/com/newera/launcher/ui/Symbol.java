package com.newera.launcher.ui;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import com.newera.launcher.core.SymbolBox;

/** The one-color symbol that an app brings for themed icons, cut to its drawing. */
final class Symbol {
    private Symbol() {}

    private static final int LOOK_PX = 96, SIZE_PX = 192;

    /** @return a picture to be tinted, or null if the app has no usable symbol; its whole icon is shown then */
    static Drawable of(Drawable icon, Resources resources) {
        if (!(icon instanceof AdaptiveIconDrawable adaptive)) return null;
        Drawable layer = adaptive.getMonochrome();
        if (layer == null) return null;
        try {
            Bitmap look = draw(layer, LOOK_PX, LOOK_PX, 0, 0, LOOK_PX);
            int[] pixels = new int[LOOK_PX * LOOK_PX];
            look.getPixels(pixels, 0, LOOK_PX, 0, 0, LOOK_PX, LOOK_PX);
            look.recycle();
            SymbolBox box = SymbolBox.find(pixels, LOOK_PX);
            if (box == null) return null;
            float scale = SIZE_PX / (float) Math.max(box.width(), box.height());
            Bitmap symbol = draw(layer, Math.max(1, Math.round(box.width() * scale)), Math.max(1, Math.round(box.height() * scale)),
                    box.left() * scale, box.top() * scale, LOOK_PX * scale);
            symbol.setHasMipMap(true);
            return new BitmapDrawable(resources, symbol);
        } catch (RuntimeException cannotBeCopied) {
            return null;
        }
    }

    /** An icon shows the middle of its layer; a quarter of that on every side is reserve for motion. */
    private static Bitmap draw(Drawable layer, int width, int height, float left, float top, float view) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.translate(-left, -top);
        float reserve = view * AdaptiveIconDrawable.getExtraInsetFraction();
        layer.setBounds(Math.round(-reserve), Math.round(-reserve), Math.round(view + reserve), Math.round(view + reserve));
        layer.draw(canvas);
        return bitmap;
    }
}
