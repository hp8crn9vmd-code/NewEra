package com.newera.launcher.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;

/**
 * An app on a ruled line of a list: its picture, then its name.
 * The list around it takes the tap. It would pass over a tile that can have the focus, so a tile never can.
 */
public final class AppTile extends LinearLayout {
    public static final int ICON_DP = 40, HEIGHT_DP = 88, WIDTH_DP = 232;
    public final ImageView icon;
    public final TextView label;
    public AppEntry entry;
    private final IconCache icons;

    public AppTile(Context context, IconCache icons, AppEntry entry) {
        super(context);
        this.icons = icons;
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Ui.dp(context, 24), Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 8));
        setMinimumHeight(Ui.dp(context, HEIGHT_DP));
        setBackground(Ui.pressable(0));
        icon = new AppIcon(context, .06f);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        addView(icon, new LayoutParams(Ui.dp(context, ICON_DP), Ui.dp(context, ICON_DP)));
        Ui.iconFeedback(icon);
        label = Ui.text(context, "", 20, false, R.color.nl_text);
        label.setMaxLines(2);
        label.setPadding(Ui.dp(context, 16), 0, 0, 0);
        addView(label, new LayoutParams(0, -2, 1));
        bind(entry);
    }

    @Override protected void onDetachedFromWindow() {
        icon.jumpDrawablesToCurrentState();
        if (icon.getStateListAnimator()!=null) icon.getStateListAnimator().jumpToCurrentState();
        super.onDetachedFromWindow();
    }

    public void bind(AppEntry app) {
        entry = app;
        label.setText(app.label);
        setContentDescription(app.label);
        icons.into(icon, app.component);
    }
}
