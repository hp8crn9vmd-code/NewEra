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
 * A large icon with its name. The whole tile is the target; only a touch draws a surface around it.
 * In a list the list itself takes the tap, and it passes over a child that can have the focus. So a tile
 * takes the focus and the tap only where it stands alone: {@link #opens}.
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
        int side = Ui.dp(context, 6), pad = Ui.dp(context, 12);
        setPadding(side, pad, side, pad);
        setBackground(Ui.pressable(context, 0, Ui.dp(context, 18)));
        icon = new ImageView(context);
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(icon, new LayoutParams(Ui.dp(context, ICON_DP), Ui.dp(context, ICON_DP)));
        Ui.iconFeedback(icon);
        label = Ui.text(context, "", 16, false, R.color.nl_text);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(2);
        label.setPadding(0, Ui.dp(context, 10), 0, 0);
        addView(label, new LayoutParams(-1, -2));
        bind(entry);
    }

    /** A tile outside a list is a button of its own. */
    AppTile opens(Runnable open) {
        setFocusable(true);
        setOnClickListener(v -> open.run());
        Ui.asButton(this, null);
        return this;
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

    /** Apps of the dock are marked among the results of a search, where a long press adds or removes them. */
    public void inDock(boolean yes) {
        label.setTextColor(Ui.color(getContext(), yes ? R.color.nl_accent : R.color.nl_text));
        setStateDescription(yes ? getContext().getString(R.string.nl_apps_in_dock) : null);
    }
}
