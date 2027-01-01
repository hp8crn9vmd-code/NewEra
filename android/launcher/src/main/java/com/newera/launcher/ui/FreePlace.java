package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.ImageView;

import com.newera.launcher.R;

/** A place of Home without an app: as large as a card, as quiet as possible. A tap offers the apps for it. */
public final class FreePlace extends ImageView {
    FreePlace(Context context, Runnable tap) {
        super(context);
        GradientDrawable outline = Ui.rounded(0, Ui.dp(context, Ui.CARD_RADIUS_DP));
        outline.setStroke(Math.max(1, Ui.dp(context, 1)), Ui.mix(Ui.palette().bg(), Ui.palette().outline(), .5f));
        setBackground(new RippleDrawable(ColorStateList.valueOf(Ui.palette().accentDim()), outline,
                Ui.rounded(-1, Ui.dp(context, Ui.CARD_RADIUS_DP))));
        setImageResource(R.drawable.nl_plus);
        setImageTintList(ColorStateList.valueOf(Ui.mix(Ui.palette().bg(), Ui.palette().textMuted(), .62f)));
        setScaleType(ScaleType.FIT_CENTER);
        setContentDescription(context.getString(R.string.nl_card_add_here));
        setFocusable(true);
        setForeground(Ui.focusRing(context, Ui.CARD_RADIUS_DP));
        setOnClickListener(v -> tap.run());
        Ui.asButton(this, null);
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        int picture = Math.min(Ui.dp(getContext(), 34), Math.min(width, height) / 2);
        int x = (width - picture) / 2, y = (height - picture) / 2;
        post(() -> setPadding(x, y, x, y));
    }
}
