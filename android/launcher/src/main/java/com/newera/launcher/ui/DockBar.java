package com.newera.launcher.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.DockPresentation;

import java.util.List;

/** Compact dock: fixed essential controls, centered favorites and a secondary action menu.
 * The visual icons remain small while the touch cells retain their full dock height. */
public final class DockBar extends LinearLayout {
    public interface Actions {
        void home();
        void back();
        void apps();
        void map();
        void toggleMusic();
        void toggleSplit();
        void configureSplit();
        void chooseDockEdge();
        void toggleCatalog();
        void saveWorkspace();
        void chooseWorkspace();
        void notifications();
        void settings();
        void editWidgets();
        void chooseWidgetLayout();
        void searchApps();
        void open(AppEntry app);
    }

    public final ImageButton home, apps, split;
    /** Shown with the app list, which leaves its whole height to the apps. */
    private final ImageButton search;
    private final ImageButton more;
    private final LinearLayout favorites;
    private final HorizontalScrollView horizontalScroll;
    private final android.widget.ScrollView verticalScroll;
    private boolean vertical, edgeAvailable, edgeMode, catalogAvailable, catalogActive;
    private final TextView clock;
    private final IconCache icons;
    private final Actions actions;
    private boolean notificationsAvailable, musicActive, clockRequested = true;
    private int notificationCount;
    private List<AppEntry> shown = List.of();

    public DockBar(Context context, IconCache icons, Actions actions) {
        super(context);
        this.icons = icons;
        this.actions = actions;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackground(Ui.dockGlass(context, false));
        int pad = Ui.dp(context, 4);
        setPadding(pad, 0, pad, 0);

        home = add(R.drawable.nl_home, R.string.nl_dock_home, v -> actions.home());
        apps = add(R.drawable.nl_apps, R.string.nl_dock_apps, v -> actions.apps());

        HorizontalScrollView scroller = horizontalScroll = new HorizontalScrollView(context);
        verticalScroll = new android.widget.ScrollView(context);
        verticalScroll.setFillViewport(true);
        verticalScroll.setVerticalScrollBarEnabled(false);
        verticalScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setFillViewport(true);
        scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
        favorites = new LinearLayout(context);
        favorites.setGravity(Gravity.CENTER);
        scroller.addView(favorites, new FrameLayout.LayoutParams(-2, -1));
        addView(scroller, new LayoutParams(0, -1, 1));

        search = add(R.drawable.nl_search, R.string.nl_apps_search, v -> actions.searchApps());
        Ui.visible(search, false);
        split = add(R.drawable.nl_split, R.string.nl_dock_split, v -> actions.toggleSplit());
        split.setOnLongClickListener(v -> { actions.configureSplit(); return true; });
        Ui.visible(split, false);
        more = add(R.drawable.nl_more, R.string.nl_dock_more, this::openMenu);

        clock = Ui.text(context, "", 14, false, R.color.nl_text_muted);
        clock.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        clock.setFontFeatureSettings("tnum");
        clock.setSingleLine();
        clock.setPadding(Ui.dp(context, 6), 0, Ui.dp(context, 6), 0);
        addView(clock, new LayoutParams(-2, -2));
        Ui.visible(clock, false);
    }

    private void openMenu(View anchor) {
        PopupMenu popup = new PopupMenu(getContext(), anchor);
        var menu = popup.getMenu();
        menu.add(0, 1, 0, R.string.nl_dock_back);
        menu.add(0, 2, 1, R.string.nl_dock_map);
        if (!edgeMode) menu.add(0, 3, 2, R.string.nl_dock_music).setCheckable(true).setChecked(musicActive);
        if (edgeAvailable) menu.add(0, 6, 5, R.string.nl_dock_placement);
        if (catalogAvailable) menu.add(0, 7, 6, R.string.nl_catalog_workspace).setCheckable(true).setChecked(catalogActive);
        if (notificationsAvailable) {
            String label = getContext().getString(R.string.nl_dock_notifications);
            menu.add(0, 4, 3, notificationCount > 0 ? label + " (" + Math.min(notificationCount, 999) + ")" : label);
        }
        menu.add(0, 8, 7, R.string.nl_dock_workspaces);
        menu.add(0, 9, 8, R.string.nl_dock_workspace_save);
        menu.add(0, 10, 9, R.string.nl_widget_edit);
        menu.add(0, 11, 10, R.string.nl_widget_preset_choose);
        menu.add(0, 5, 11, R.string.nl_dock_settings);
        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: actions.back(); return true;
                case 2: actions.map(); return true;
                case 3: actions.toggleMusic(); return true;
                case 4: actions.notifications(); return true;
                case 5: actions.settings(); return true;
                case 6: actions.chooseDockEdge(); return true;
                case 7: actions.toggleCatalog(); return true;
                case 8: actions.chooseWorkspace(); return true;
                case 9: actions.saveWorkspace(); return true;
                case 10: actions.editWidgets(); return true;
                case 11: actions.chooseWidgetLayout(); return true;
                default: return false;
            }
        });
        popup.show();
    }

    private ImageButton add(int icon, int label, OnClickListener click) {
        ImageButton button = Ui.iconButton(getContext(), icon, label);
        button.setPadding(Ui.dp(getContext(), 12), Ui.dp(getContext(), 12),
                Ui.dp(getContext(), 12), Ui.dp(getContext(), 12));
        button.setBackground(Ui.dockControl(getContext()));
        button.setFocusable(true);
        button.setOnClickListener(click);
        addView(button, cell());
        return button;
    }

    private LayoutParams cell() {
        int size = Ui.dp(getContext(), 48);
        return vertical ? new LayoutParams(LayoutParams.MATCH_PARENT,size) : new LayoutParams(size,LayoutParams.MATCH_PARENT);
    }

    public void setCatalogAvailable(boolean available, boolean active) {
        catalogAvailable = available; catalogActive = active;
    }

    public void setEdgeAvailable(boolean available, boolean active) {
        edgeAvailable = available; edgeMode = active;
    }

    public void setVertical(boolean value) {
        if (vertical == value) return;
        vertical = value;
        setBackground(Ui.dockGlass(getContext(),vertical));
        removeAllViews();
        horizontalScroll.removeAllViews();
        verticalScroll.removeAllViews();
        setOrientation(vertical ? VERTICAL : HORIZONTAL);
        setPadding(vertical ? 0 : Ui.dp(getContext(),4), vertical ? Ui.dp(getContext(),4) : 0,
                vertical ? 0 : Ui.dp(getContext(),4), vertical ? Ui.dp(getContext(),4) : 0);
        favorites.setOrientation(vertical ? VERTICAL : HORIZONTAL);
        for (int i=0;i<favorites.getChildCount();i++) favorites.getChildAt(i).setLayoutParams(cell());
        addView(home,cell()); addView(apps,cell());
        if (vertical) {
            verticalScroll.addView(favorites,new FrameLayout.LayoutParams(-1,-2));
            addView(verticalScroll,new LayoutParams(-1,0,1));
        } else {
            horizontalScroll.addView(favorites,new FrameLayout.LayoutParams(-2,-1));
            addView(horizontalScroll,new LayoutParams(0,-1,1));
        }
        addView(search,cell()); addView(split,cell()); addView(more,cell());
        addView(clock,new LayoutParams(-2,-2));
        updateClockVisibility();
    }

    public void setFavorites(List<AppEntry> entries) {
        if (sameEntries(entries)) return;
        shown = List.copyOf(entries);
        favorites.removeAllViews();
        for (AppEntry entry : shown) {
            ImageView button = new ImageView(getContext());
            int pad = Ui.dp(getContext(), 9);
            button.setPadding(pad, pad, pad, pad);
            button.setScaleType(ImageView.ScaleType.FIT_CENTER);
            button.setBackground(Ui.dockControl(getContext()));
            button.setFocusable(true);
            button.setContentDescription(entry.label);
            button.setTooltipText(entry.label);
            button.setOnClickListener(v -> actions.open(entry));
            icons.into(button, entry.component);
            favorites.addView(button, cell());
        }
        updateClockVisibility();
    }

    private boolean sameEntries(List<AppEntry> entries) {
        if (shown.size() != entries.size()) return false;
        for (int i = 0; i < shown.size(); i++)
            if (!shown.get(i).component.equals(entries.get(i).component)
                    || !shown.get(i).label.equals(entries.get(i).label)) return false;
        return true;
    }

    public void setSplitState(boolean available, boolean requested, boolean pending) {
        Ui.visible(split, available);
        split.setEnabled(!pending);
        Ui.setActive(split, requested);
        updateClockVisibility();
    }

    public void setSearchAvailable(boolean available, boolean active) {
        Ui.visible(search, available);
        Ui.setActive(search, available && active);
        updateClockVisibility();
    }

    public void setClock(CharSequence time) {
        if (!android.text.TextUtils.equals(clock.getText(),time)) {
            clock.setText(time);
            updateClockVisibility();
        }
    }
    public void setMusicActive(boolean active) { musicActive = active; }

    public void setNotifications(boolean available, int count) {
        int normalized = available ? Math.max(0, Math.min(999,count)) : 0;
        if (notificationsAvailable == available && notificationCount == normalized) return;
        notificationsAvailable = available;
        notificationCount = normalized;
        more.setContentDescription(getContext().getString(R.string.nl_dock_more)
                + (normalized > 0 ? ", " + normalized + " " + getContext().getString(R.string.nl_dock_notifications) : ""));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw) post(this::updateClockVisibility);
    }

    private void updateClockVisibility() {
        int fixed = 3 + (split.getVisibility()==View.VISIBLE ? 1 : 0) + (search.getVisibility()==View.VISIBLE ? 1 : 0);
        int clockWidth = (int)Math.ceil(clock.getPaint().measureText(clock.getText().toString()))
                + clock.getPaddingLeft() + clock.getPaddingRight();
        boolean show = DockPresentation.showClock(clockRequested,vertical,getWidth(),
                getPaddingLeft()+getPaddingRight(),Ui.dp(getContext(),48),fixed,shown.size(),clockWidth);
        if (clock.getVisibility() != (show ? View.VISIBLE : View.GONE)) Ui.visible(clock,show);
    }

    public void showClock(boolean show) {
        clockRequested = show;
        updateClockVisibility();
    }
}
