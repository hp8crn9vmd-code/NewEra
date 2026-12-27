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
 * A large icon with its name. The grid owns selection so each tile is one target for touch and keys.
 */
public final class AppTile extends LinearLayout {
    public static final int ICON_DP = 64;
    public final ImageView icon;
    public final TextView label;
    public AppEntry entry;
    private final IconCache icons;

    public AppTile(Context context, IconCache icons, AppEntry entry) {
        super(context);
        this.icons = icons;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        int side = Ui.dp(context, 8), pad = Ui.dp(context, 14);
        setPadding(side, pad, side, pad);
        setBackground(Ui.projectionButton(context, Ui.palette(), 18));
        icon = new ImageView(context);
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(icon, new LayoutParams(Ui.dp(context, ICON_DP), Ui.dp(context, ICON_DP)));
        Ui.iconFeedback(icon);
        label = Ui.text(context, "", 18, true, R.color.nl_text);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(2);
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        label.setPadding(0, Ui.dp(context, 10), 0, 0);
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
