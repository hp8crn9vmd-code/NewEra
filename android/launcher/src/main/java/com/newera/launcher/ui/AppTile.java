package com.newera.launcher.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;

/** Icon with a two-line label, sized for a fingertip on a car screen. */
public final class AppTile extends LinearLayout {
    public final ImageView icon;
    public final TextView label;
    public AppEntry entry;
    private final IconCache icons;

    public AppTile(Context context, IconCache icons, AppEntry entry, int iconDp) {
        super(context);
        this.icons = icons;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(context, 10);
        setPadding(pad, pad, pad, pad);
        setBackground(Ui.glassPressable(context,16));
        setFocusable(true);
        setMinimumHeight(Ui.dp(context,48));
        icon = new ImageView(context);
        int size = Ui.dp(context, iconDp);
        addView(icon, new LayoutParams(size, size));
        Ui.iconFeedback(icon);
        label = Ui.text(context, "", 14, false, R.color.nl_text);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(2);
        label.setPadding(0, Ui.dp(context, 8), 0, 0);
        addView(label, new LayoutParams(-1, -2));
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
