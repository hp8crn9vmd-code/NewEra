package com.newera.launcher.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;

import java.util.List;
import java.util.function.Consumer;

/** The apps used last, as many as fit at a size that a finger finds. */
public final class AppsCard extends LinearLayout {
    private static final int CELL_DP = 112, ROW_DP = 118, PAD_DP = 10;
    private final IconCache icons;
    private final Consumer<AppEntry> open;
    private final TextView empty;
    private List<AppEntry> apps = List.of(), drawn;
    private int drawnColumns;

    public AppsCard(Context context, IconCache icons, Consumer<AppEntry> open) {
        super(context);
        this.icons = icons;
        this.open = open;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setBackground(Ui.glass(context, Ui.CARD_RADIUS_DP));
        int pad = Ui.dp(context, PAD_DP);
        setPadding(pad, pad, pad, pad);
        empty = Ui.text(context, context.getString(R.string.nl_home_apps_empty), 16, false, R.color.nl_text_muted);
        empty.setGravity(Gravity.CENTER);
    }

    public void show(List<AppEntry> next) {
        apps = List.copyOf(next);
        render();
    }

    /** One row is enough. The page decides whether there is room for more. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED ? heightSpec
                : MeasureSpec.makeMeasureSpec(Ui.dp(getContext(), ROW_DP + 2 * PAD_DP), MeasureSpec.EXACTLY));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        post(this::render);
    }

    private void render() {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        int columns = Math.max(1, (getWidth() - 2 * getPaddingLeft()) / Ui.dp(getContext(), CELL_DP));
        int rows = Math.max(1, (getHeight() - 2 * getPaddingTop()) / Ui.dp(getContext(), ROW_DP));
        List<AppEntry> next = apps.subList(0, Math.min(columns * rows, apps.size()));
        if (next.equals(drawn) && columns == drawnColumns) return;
        drawn = next;
        drawnColumns = columns;
        removeAllViews();
        if (next.isEmpty()) { addView(empty, new LayoutParams(-1, -2)); return; }
        // Two even rows look calmer than a full one above a single app.
        int lines = (next.size() + columns - 1) / columns, across = (next.size() + lines - 1) / lines;
        for (int start = 0; start < next.size(); start += across) {
            LinearLayout line = new LinearLayout(getContext());
            for (int i = start; i < start + across; i++) {
                if (i >= next.size()) { line.addView(new View(getContext()), new LayoutParams(0, 1, 1)); continue; }
                AppEntry app = next.get(i);
                AppTile tile = new AppTile(getContext(), icons, app);
                tile.setOnClickListener(v -> open.accept(app));
                line.addView(tile, new LayoutParams(0, -1, 1));
            }
            addView(line, new LayoutParams(-1, 0, 1));
        }
    }
}
