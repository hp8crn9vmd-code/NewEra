package com.newera.launcher.ui;

import android.content.Context;
import android.view.Gravity;
import android.widget.AbsListView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.TileGrid;

/**
 * A large icon with its name on glass. The grid owns selection so each tile is one target for touch and keys, and
 * it gives every tile the same height. All icons stand on one line, also beside a name that needs two lines.
 */
public final class AppTile extends LinearLayout {
    static final int MIN_WIDTH_DP = 136, GAP_DP = 10;
    private static final int SMALL_ICON_DP = 60, LARGE_ICON_DP = 88, NAME_SP = 18, PAD_DP = 13, NAME_GAP_DP = 9;
    private final LitIcon icon;
    public final TextView label;
    public AppEntry entry;
    private final IconCache icons;

    public AppTile(Context context, IconCache icons, AppEntry entry) {
        super(context);
        this.icons = icons;
        setOrientation(VERTICAL);
        setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        int side = Ui.dp(context, 8);
        setPadding(side, 0, side, 0);
        ProjectionGlass glass = Ui.projectionPanel(context, Ui.palette(), Ui.RADIUS_DP, 0);
        setBackground(Ui.pressableGlass(context, Ui.palette(), glass, Ui.RADIUS_DP));
        icon = new LitIcon(context, glass);
        addView(icon, new LayoutParams(Ui.dp(context, SMALL_ICON_DP), Ui.dp(context, SMALL_ICON_DP)));
        Ui.iconFeedback(icon);
        label = name(context);
        addView(label, new LayoutParams(-1, -2));
        bind(entry);
    }

    private static TextView name(Context context) {
        TextView label = Ui.text(context, "", NAME_SP, true, R.color.nl_text);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(2);
        // The same line height in every script, so the second line is never cut.
        label.setFallbackLineSpacing(false);
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        label.setPadding(0, Ui.dp(context, NAME_GAP_DP), 0, 0);
        return label;
    }

    /** The tiles that fill a page of this size. */
    static TileGrid grid(Context context, int width, int height) {
        int name = 2 * name(context).getLineHeight();
        return TileGrid.measure(width, height, Ui.dp(context, GAP_DP), Ui.dp(context, MIN_WIDTH_DP),
                name + Ui.dp(context, 2 * PAD_DP + NAME_GAP_DP), Ui.dp(context, SMALL_ICON_DP), Ui.dp(context, LARGE_ICON_DP));
    }

    void size(TileGrid grid) {
        int name = 2 * label.getLineHeight() + Ui.dp(getContext(), NAME_GAP_DP);
        int top = Math.max(0, grid.tileHeight() - grid.icon() - name) / 2;
        if (getPaddingTop() != top) setPadding(getPaddingLeft(), top, getPaddingRight(), 0);
        if (getLayoutParams() == null || getLayoutParams().height != grid.tileHeight())
            setLayoutParams(new AbsListView.LayoutParams(-1, grid.tileHeight()));
        if (icon.getLayoutParams().height != grid.icon())
            icon.setLayoutParams(new LayoutParams(grid.icon(), grid.icon()));
    }

    @Override protected void onDetachedFromWindow() {
        icon.jumpDrawablesToCurrentState();
        if (icon.getStateListAnimator() != null) icon.getStateListAnimator().jumpToCurrentState();
        super.onDetachedFromWindow();
    }

    public void bind(AppEntry app) {
        entry = app;
        label.setText(app.label);
        setContentDescription(app.label);
        icons.into(icon, app.component);
    }
}
