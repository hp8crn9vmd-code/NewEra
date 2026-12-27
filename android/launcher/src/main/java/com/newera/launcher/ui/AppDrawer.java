package com.newera.launcher.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.AppSearch;
import com.newera.launcher.core.CatalogResizeGate;
import com.newera.launcher.core.DashboardGeometry;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Every app that the host can open. A tap opens an app, holding it puts it on Home.
 */
public final class AppDrawer extends LinearLayout {
    private final CatalogBar header;
    private final LinearLayout resizeControls;
    private final android.widget.SeekBar ratioSlider;
    public static final int PADDING_DP = 16;
    static final int DISCRETE_STEP = 50;
    static final long DISCRETE_SETTLE_MS = 600L;
    private final Runnable discreteCommit = this::commitDiscreteRatio;
    private final TextView ratioLabel;
    private final CatalogResizeGate resizeGate = new CatalogResizeGate();
    private java.util.function.IntConsumer resizeCommit = ignored -> {};
    private final GridView grid;
    private final TextView empty;
    private final IconCache icons;
    private final Adapter adapter = new Adapter();
    private record IndexedApp(AppEntry app, String text) {}
    private List<IndexedApp> searchIndex = List.of();

    public AppDrawer(Context context, IconCache icons, Consumer<AppEntry> open, Consumer<AppEntry> hold) {
        super(context);
        this.icons = icons;
        setOrientation(VERTICAL);
        // The drawer itself owns initial focus. The editor is entered only by a deliberate tap.
        setFocusableInTouchMode(true);
        setDescendantFocusability(FOCUS_BEFORE_DESCENDANTS);
        setBackgroundColor(Ui.palette().bg());
        int pad = Ui.dp(context, PADDING_DP);
        setPadding(pad, pad, pad, 0);

        resizeControls = new LinearLayout(context);
        resizeControls.setOrientation(VERTICAL);
        ratioLabel = Ui.text(context,"",14,false,R.color.nl_text);
        ratioSlider = new android.widget.SeekBar(context);
        ratioSlider.setMax(500);
        // Keyboard and D-pad steps of 5 percentage points instead of 0.1.
        ratioSlider.setKeyProgressIncrement(DISCRETE_STEP);
        ratioSlider.setContentDescription(context.getString(R.string.nl_catalog_ratio));
        resizeControls.addView(ratioLabel,new LayoutParams(-1,-2));
        resizeControls.addView(ratioSlider,new LayoutParams(-1,Ui.dp(context,48)));
        addView(resizeControls,new LayoutParams(-1,-2));
        Ui.visible(resizeControls,false);
        ratioSlider.setOnTouchListener((view,event) -> {
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_CANCEL ||
                    action == android.view.MotionEvent.ACTION_POINTER_DOWN)
                cancelCatalogResize();
            return false;
        });
        ratioSlider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(android.widget.SeekBar b,int progress,boolean user){
                ratioLabel.setText(context.getString(R.string.nl_catalog_ratio_value,(progress+250)/10.0));
                // Accessibility actions and keys change progress without a touch gesture.
                // Commit their final value once input settles, through the same gate.
                if (user && !resizeGate.tracking()) {
                    removeCallbacks(discreteCommit);
                    postDelayed(discreteCommit, DISCRETE_SETTLE_MS);
                }
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar b){removeCallbacks(discreteCommit);resizeGate.start();}
            @Override public void onStopTrackingTouch(android.widget.SeekBar b){
                int next = resizeGate.finish(b.getProgress() + 250);
                if (next >= 0) resizeCommit.accept(next);
                else b.setProgress(resizeGate.baseline() - 250);
            }
        });
        header = new CatalogBar(context, Ui.palette(), false, this::requestFocus, this::queryChanged);
        addView(header, new LayoutParams(-1, -2));

        empty = Ui.text(context, context.getString(R.string.nl_apps_empty), 18, false, R.color.nl_text_muted);
        empty.setPadding(Ui.dp(context, 8), Ui.dp(context, 24), 0, 0);
        Ui.visible(empty, false);
        addView(empty);

        grid = new GridView(context);
        grid.setAdapter(adapter);
        grid.setVerticalSpacing(Ui.dp(context, 10));
        grid.setHorizontalSpacing(Ui.dp(context, 10));
        grid.setVerticalScrollBarEnabled(false);
        grid.setClipToPadding(false);
        grid.setPadding(0, 0, 0, Ui.dp(context, 12));
        grid.setSelector(Ui.tileSelector(context));
        grid.setOnItemClickListener((parent, view, position, id) -> {
            dismissSearchInput();
            open.accept(adapter.getItem(position));
        });
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            hold.accept(adapter.getItem(position));
            return true;
        });
        addView(grid, new LayoutParams(-1, 0, 1));

    }

    private void queryChanged(String query) {
        filter(query);
        grid.setSelection(0);
    }

    public void onSearchChanged(Runnable changed) { header.onSearchChanged(changed); }

    public void setCatalogResize(boolean active, boolean enabled, int ratio, java.util.function.IntConsumer commit) {
        removeCallbacks(discreteCommit);
        resizeCommit=commit;
        resizeGate.configure(active && enabled, ratio);
        ratioSlider.setProgress(resizeGate.baseline() - 250);
        ratioSlider.setEnabled(active && enabled);
        Ui.visible(resizeControls,active);
    }

    private void commitDiscreteRatio() {
        int next = resizeGate.discrete(ratioSlider.getProgress() + 250);
        if (next >= 0 && resizeCommit != null) resizeCommit.accept(next);
        else if (!resizeGate.tracking()) ratioSlider.setProgress(resizeGate.baseline() - 250);
    }

    public void cancelCatalogResize() {
        removeCallbacks(discreteCommit);
        resizeGate.cancel();
        ratioSlider.setProgress(resizeGate.baseline() - 250);
    }

    public void setApps(List<AppEntry> apps) {
        List<IndexedApp> indexed = new ArrayList<>(apps.size());
        for (AppEntry app : apps)
            indexed.add(new IndexedApp(app, AppSearch.index(app.label, app.component.getPackageName())));
        searchIndex = List.copyOf(indexed);
        filter(header.query());
    }

    public boolean searching() { return header.isSearching(); }

    public void toggleSearch() { header.toggleSearch(); }
    public boolean closeSearch() { return header.closeSearch(); }
    public boolean editingSearch() { return header.isEditing(); }

    public void dismissSearchInput() { header.dismissInput(); }

    /** Clears the query when the drawer is opened again without opening the keyboard. */
    public void reset() {
        header.closeSearch();
        requestFocus();
        grid.setSelection(0);
    }

    private void filter(String text) {
        AppSearch.Query query = AppSearch.compile(text);
        List<AppEntry> matches = new ArrayList<>();
        for (IndexedApp entry : searchIndex)
            if (query.isEmpty() || query.matchesIndexed(entry.text())) matches.add(entry.app());
        adapter.items = matches;
        adapter.notifyDataSetChanged();
        Ui.visible(empty, matches.isEmpty() && !query.isEmpty());
    }

    /** The columns are known before the grid measures its tiles. Later it would keep tiles of the old width. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int inner = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        if (inner > 0) grid.setNumColumns(DashboardGeometry.columns(inner, Ui.dp(getContext(), 136), 10));
        super.onMeasure(widthSpec, heightSpec);
    }

    private final class Adapter extends BaseAdapter {
        List<AppEntry> items = List.of();
        @Override public int getCount() { return items.size(); }
        @Override public AppEntry getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            AppEntry app = getItem(position);
            AppTile tile = convertView instanceof AppTile ? (AppTile) convertView : new AppTile(getContext(), icons, app);
            if (tile.entry != app) tile.bind(app);
            return tile;
        }
    }
}
