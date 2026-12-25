package com.newera.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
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
import java.util.function.Predicate;

/**
 * Every app that the host can open, without those that stand in the dock below. The search finds them all.
 * A long press adds an app to the dock or removes it.
 */
public final class AppDrawer extends LinearLayout {
    private final EditText search;
    private final LinearLayout searchBar;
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
    private List<AppEntry> all = List.of();
    private record IndexedApp(AppEntry app, String text) {}
    private List<IndexedApp> searchIndex = List.of();
    private Predicate<AppEntry> isFavorite = app -> false;
    private Runnable searchChanged = () -> {};

    public AppDrawer(Context context, IconCache icons, Consumer<AppEntry> open, Consumer<AppEntry> toggleFavorite) {
        super(context);
        this.icons = icons;
        setOrientation(VERTICAL);
        // The drawer itself owns initial focus. The editor is entered only by a deliberate tap.
        setFocusableInTouchMode(true);
        setDescendantFocusability(FOCUS_BEFORE_DESCENDANTS);
        setBackground(Ui.workspaceBackdrop(context));
        int pad = Ui.dp(context, PADDING_DP);
        setPadding(pad, pad, pad, 0);

        LinearLayout bar = searchBar = new LinearLayout(context);
        Ui.visible(bar, false);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Ui.glass(context,24));
        bar.setPadding(Ui.dp(context, 16), 0, Ui.dp(context, 8), 0);
        ImageView glass = new ImageView(context);
        glass.setImageResource(R.drawable.nl_search);
        glass.setImageTintList(ColorStateList.valueOf(Ui.color(context, R.color.nl_text_muted)));
        glass.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        bar.addView(glass, new LayoutParams(Ui.dp(context, 22), Ui.dp(context, 22)));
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
        search = new EditText(context);
        search.setHint(R.string.nl_apps_search_hint);
        search.setHintTextColor(Ui.color(context, R.color.nl_text_muted));
        search.setTextColor(Ui.color(context, R.color.nl_text));
        search.setTextSize(17);
        search.setSingleLine();
        search.setShowSoftInputOnFocus(false);
        search.setOnClickListener(v -> typeSearch());
        search.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            dismissSearchInput();
            return true;
        });
        search.setBackground(null);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setPadding(Ui.dp(context, 12), Ui.dp(context, 12), 0, Ui.dp(context, 12));
        bar.addView(search, new LayoutParams(0, -2, 1));
        android.widget.ImageButton clear = Ui.iconButton(context, R.drawable.nl_close, R.string.nl_apps_search_clear);
        clear.setOnClickListener(v -> { if (search.length() > 0) search.setText(""); else closeSearch(); });
        bar.addView(clear, new LayoutParams(Ui.dp(context, Ui.MIN_TOUCH_DP), Ui.dp(context, Ui.MIN_TOUCH_DP)));
        addView(bar, new LayoutParams(-1, -2));

        empty = Ui.text(context, context.getString(R.string.nl_apps_empty), 15, false, R.color.nl_text_muted);
        empty.setPadding(Ui.dp(context, 8), Ui.dp(context, 24), 0, 0);
        Ui.visible(empty, false);
        addView(empty);

        grid = new GridView(context);
        grid.setAdapter(adapter);
        grid.setVerticalSpacing(Ui.dp(context, 4));
        grid.setHorizontalSpacing(0);
        grid.setVerticalScrollBarEnabled(false);
        grid.setClipToPadding(false);
        grid.setPadding(0, 0, 0, Ui.dp(context, 12));
        grid.setSelector(Ui.tileSelector(context));
        grid.setOnItemClickListener((parent, view, position, id) -> {
            dismissSearchInput();
            open.accept(adapter.getItem(position));
        });
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            toggleFavorite.accept(adapter.getItem(position));
            adapter.notifyDataSetChanged();
            return true;
        });
        addView(grid, new LayoutParams(-1, 0, 1));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) { filter(); }
        });
    }

    public void onSearchChanged(Runnable changed) { searchChanged = changed; }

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

    public void setApps(List<AppEntry> apps, Predicate<AppEntry> favorite) {
        if (!all.equals(apps)) {
            all = List.copyOf(apps);
            List<IndexedApp> indexed = new ArrayList<>(all.size());
            for (AppEntry app : all)
                indexed.add(new IndexedApp(app, AppSearch.index(app.label, app.component.getPackageName())));
            searchIndex = List.copyOf(indexed);
        }
        isFavorite = favorite;
        filter();
    }

    public boolean searching() { return searchBar.getVisibility() == VISIBLE; }

    /** The magnifier of the dock opens the search with its keyboard, and closes it again. */
    public void toggleSearch() {
        if (searching()) { closeSearch(); return; }
        Ui.visible(searchBar, true);
        typeSearch();
    }

    private void closeSearch() {
        dismissSearchInput();
        if (search.length() > 0) search.setText("");
        Ui.visible(searchBar, false);
        searchChanged.run();
    }

    private void typeSearch() {
        search.requestFocus();
        android.view.inputmethod.InputMethodManager ime = getContext().getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (ime != null) ime.showSoftInput(search, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
    }

    /** Only hide the keyboard belonging to this editor, never another app's IME. */
    public void dismissSearchInput() {
        if (!search.hasFocus()) return;
        android.view.inputmethod.InputMethodManager ime = getContext().getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (ime != null && search.getWindowToken() != null) ime.hideSoftInputFromWindow(search.getWindowToken(), 0);
        requestFocus();
        search.clearFocus();
    }

    /** Clears the query when the drawer is opened again without opening the keyboard. */
    public void reset() {
        closeSearch();
        requestFocus();
        grid.setSelection(0);
    }

    private void filter() {
        AppSearch.Query query = AppSearch.compile(search.getText().toString());
        List<AppEntry> matches = new ArrayList<>();
        for (IndexedApp entry : searchIndex)
            if (query.isEmpty() ? !isFavorite.test(entry.app()) : query.matchesIndexed(entry.text())) matches.add(entry.app());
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
            tile.inDock(isFavorite.test(app));
            return tile;
        }
    }
}
