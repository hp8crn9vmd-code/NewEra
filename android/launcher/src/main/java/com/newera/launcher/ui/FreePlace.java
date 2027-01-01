package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;

import com.newera.launcher.R;

/** A place of Home without an app. It is in sight only while the driver moves an app, as a place where it can go. */
public final class FreePlace extends View {
    FreePlace(Context context, Runnable tap) {
        super(context);
        StateListDrawable place = new StateListDrawable();
        place.addState(new int[]{android.R.attr.state_selected}, outline(context, Ui.palette().accentDim(), 0));
        place.addState(new int[]{}, outline(context, 0, 8));
        setBackground(new RippleDrawable(ColorStateList.valueOf(Ui.palette().accentDim()), place,
                Ui.rounded(-1, Ui.dp(context, Ui.CARD_RADIUS_DP))));
        setContentDescription(context.getString(R.string.nl_card_free));
        setFocusable(true);
        setForeground(Ui.focusRing(context, Ui.CARD_RADIUS_DP));
        setOnClickListener(v -> tap.run());
        Ui.asButton(this, null);
    }

    private static GradientDrawable outline(Context context, int fill, int dash) {
        GradientDrawable outline = Ui.rounded(fill, Ui.dp(context, Ui.CARD_RADIUS_DP));
        outline.setStroke(Math.max(1, Ui.dp(context, 2)), Ui.palette().accent(), Ui.dp(context, dash), Ui.dp(context, dash));
        return outline;
    }
}
