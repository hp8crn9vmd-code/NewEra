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
 * it gives every tile the same height. All icons of a row stand on one line, also beside a name that needs two lines.
 */
public final class AppTile extends LinearLayout {
    static final int MIN_WIDTH_DP = 136, GAP_DP = 10;
    private static final int SMALL_ICON_DP = 60, LARGE_ICON_DP = 88, PAD_DP = 13, NAME_GAP_DP = 9;
    private static final int[] NAMES_SP = {18, 20, 22};
    private final LitIcon icon;
    public final TextView label;
    public AppEntry entry;
    private final IconCache icons;

    public AppTile(Context context, IconCache icons, AppEntry entry) {
        super(context);
        this.icons = icons;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        int side = Ui.dp(context, 8);
        setPadding(side, 0, side, 0);
        ProjectionGlass glass = Ui.projectionPanel(context, Ui.palette(), Ui.RADIUS_DP, 0);
        setBackground(Ui.pressableGlass(context, Ui.palette(), glass, Ui.RADIUS_DP));
        icon = new LitIcon(context, glass);
        addView(icon, new LayoutParams(Ui.dp(context, SMALL_ICON_DP), Ui.dp(context, SMALL_ICON_DP)));
        Ui.iconFeedback(icon);
        label = name(context, NAMES_SP[0]);
        addView(label, new LayoutParams(-1, -2));
        bind(entry);
    }

    private static TextView name(Context context, int sp) {
        TextView label = Ui.text(context, "", sp, true, R.color.nl_text);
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
        return TileGrid.measure(width, height, Ui.dp(context, GAP_DP), Ui.dp(context, MIN_WIDTH_DP), NAMES_SP,
                sp -> 2 * name(context, sp).getLineHeight() + Ui.dp(context, 2 * PAD_DP + NAME_GAP_DP),
                Ui.dp(context, SMALL_ICON_DP), Ui.dp(context, LARGE_ICON_DP));
    }

    /** Whether this name needs a second line in a tile of this width. */
    boolean needsTwoLines(String name, int width) {
        return label.getPaint().measureText(name) > width - getPaddingLeft() - getPaddingRight();
    }

    /** How many lines the longest name of the row needs. All its tiles keep that room, so their icons stand on one line. */
    void lines(int count) {
        if (label.getMinLines() != count) label.setMinLines(count);
    }

    void size(TileGrid grid) {
        float sp = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, grid.name(), getResources().getDisplayMetrics());
        if (label.getTextSize() != sp) label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sp);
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
