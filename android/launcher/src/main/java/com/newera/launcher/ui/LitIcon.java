package com.newera.launcher.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/** An app icon that colors the glass it lies on. */
final class LitIcon extends ImageView {
    private final ProjectionGlass glass;
    private boolean lights = true;

    LitIcon(Context context, ProjectionGlass glass) {
        super(context);
        this.glass = glass;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setScaleType(ScaleType.FIT_CENTER);
    }

    /** A drawn symbol is no app icon: its glass gets the given color instead. */
    void light(int color) {
        lights = false;
        glass.setReflection(com.newera.launcher.core.IconTint.Pair.of(color));
    }

    void lightFromPicture() { lights = true; }

    @Override public void setImageDrawable(Drawable picture) {
        super.setImageDrawable(picture);
        if (glass != null && lights) glass.setReflection(IconLight.of(picture));
    }
}
