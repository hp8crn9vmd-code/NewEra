package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.widget.ImageView;

/**
 * The picture of an app without its colors, so that the orange stays the only one. An app that brings a symbol for
 * themed icons shows that symbol in the ink of the page; any other shows its whole icon in shades of gray.
 */
final class AppIcon extends ImageView {
    private static final ColorMatrixColorFilter GRAY;
    static {
        ColorMatrix gray = new ColorMatrix();
        gray.setSaturation(0);
        GRAY = new ColorMatrixColorFilter(gray);
    }

    private final float reserve;

    /** @param reserve what a symbol leaves free on every side, so that it looks as large as a whole icon beside it */
    AppIcon(Context context, float reserve) {
        super(context);
        this.reserve = reserve;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override public void setImageDrawable(Drawable picture) {
        Drawable symbol = picture == null ? null : Symbol.of(picture, getResources());
        setImageTintList(symbol == null ? null : ColorStateList.valueOf(Ui.palette().text()));
        if (symbol == null) setColorFilter(GRAY); else clearColorFilter();
        super.setImageDrawable(symbol == null ? picture : reserve > 0 ? new InsetDrawable(symbol, reserve) : symbol);
    }

    /** A sign of the launcher itself, in the place of an app. */
    void sign(int glyph, int color) {
        setTag(null); // Invalidate any pending icon load.
        clearColorFilter();
        setImageTintList(ColorStateList.valueOf(color));
        super.setImageDrawable(getContext().getDrawable(glyph));
    }
}
