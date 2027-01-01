package com.newera.launcher.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/** An app icon that colors the glass it lies on. */
final class LitIcon extends ImageView {
    private final ProjectionGlass glass;

    LitIcon(Context context, ProjectionGlass glass) {
        super(context);
        this.glass = glass;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setScaleType(ScaleType.FIT_CENTER);
    }

    @Override public void setImageDrawable(Drawable picture) {
        super.setImageDrawable(picture);
        if (glass != null) glass.setReflection(IconLight.of(picture));
    }
}
