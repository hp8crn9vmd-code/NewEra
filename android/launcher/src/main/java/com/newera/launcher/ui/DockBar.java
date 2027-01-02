package com.newera.launcher.ui;

import android.content.Context;
import android.content.ComponentName;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.DockPresentation.Control;

import java.util.EnumSet;
import java.util.List;

/**
 * The bar that never leaves the screen, in groups with a fine line between them.
 * <ol>
 * <li>Where the driver sits: Home, Back and the cross, always at the same three places. The first button leads from Home
 * to all apps, and from everywhere else to Home; its picture is the place it leads to. Back goes one step back. The
 * cross on its red plate closes the app in front. Where Back or the cross have nothing to do, they are dimmed.
 * <li>What to say: the microphone.
 * <li>Apps: every open one, on every page, until it is closed.
 * </ol>
 * The only clock of the launcher is the last.
 */
public final class DockBar extends LinearLayout {
    public interface Actions {
        void home();
        void back();
        void closeApp();
        void apps();
        void toggleSplit();
        void configureSplit();
        void chooseDockEdge();
        void toggleCatalog();
        void saveWorkspace();
        void chooseWorkspace();
        void notifications();
        void searchApps();
        void voice();
        /** The microphone is held: the keyboard instead of the voice, for the search among the apps. */
        void typeSearch();
        void open(AppEntry app);
        void holdOpenApp(AppEntry app);
        /** The sizes of the app in front, of the bar and of everything. */
        void sizes();
    }

    /** A second tap this soon was meant for the picture that the first one saw. */
    private static final long CHANGE_MS = 300;
    private static final int APPS_IN_SIGHT = 3;
    private static final int CELL_DP = 72, GLYPH_DP = 28, CROSS_DP = 26, APP_DP = 46, VOICE_DP = 48,
            LINE_DP = 13, LINE_LENGTH_DP = 34, TIME_SP = 26, DATE_SP = 15;
    /** A button without anything to do keeps its place and is hardly seen. */
    private static final int IDLE_ALPHA = 76;

    public final ImageButton start, back, voice, close;
    private final ImageButton search, split, more;
    /** Before the microphone and before the apps. */
    private View[] lines = {};
    private final LinearLayout openApps, clock;
    private final HorizontalScrollView horizontalScroll;
    private final ScrollView verticalScroll;
    private final TextView time, date;
    private final IconCache icons;
    private final Actions actions;
    private boolean vertical, edgeAvailable, edgeMode, catalogAvailable, catalogActive, workspacesAvailable;
    private boolean notificationsAvailable, freshNotifications;
    private int notificationCount;
    private List<AppEntry> shown = List.of();
    private ComponentName frontApp;
    private boolean onHome = true;
    private long changed = -CHANGE_MS;
    /** The size of the bar that the person chose, 1 is the usual one. */
    private float size = 1f;

    public DockBar(Context context, IconCache icons, Actions actions) {
        super(context);
        this.icons = icons;
        this.actions = actions;
        start = control(R.drawable.nl_apps, R.string.nl_dock_apps, v -> start());
        start.setOnLongClickListener(v -> { actions.apps(); return true; });
        voice = control(R.drawable.nl_voice, R.string.nl_dock_voice, VOICE_DP, v -> actions.voice());
        voice.setImageTintList(null);
        // The brightest picture of the bar, so the night theme dims it.
        if (com.newera.launcher.core.Palette.NIGHT.id().equals(Ui.palette().id())) voice.setImageAlpha(170);
        voice.setOnLongClickListener(v -> { actions.typeSearch(); return true; });
        openApps = new LinearLayout(context);
        openApps.setGravity(Gravity.CENTER_VERTICAL);
        horizontalScroll = new HorizontalScrollView(context);
        horizontalScroll.setHorizontalScrollBarEnabled(false);
        horizontalScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // More open apps than fit: the last one fades, which tells that the row goes on.
        horizontalScroll.setHorizontalFadingEdgeEnabled(true);
        horizontalScroll.setFadingEdgeLength(dp(28));
        verticalScroll = new ScrollView(context);
        verticalScroll.setVerticalScrollBarEnabled(false);
        verticalScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        verticalScroll.setVerticalFadingEdgeEnabled(true);
        verticalScroll.setFadingEdgeLength(dp(28));

        search = control(R.drawable.nl_search, R.string.nl_apps_search, v -> actions.searchApps());
        back = control(R.drawable.nl_back, R.string.nl_dock_back, v -> actions.back());
        close = control(R.drawable.nl_close, R.string.nl_dock_close, CROSS_DP, v -> actions.closeApp());
        close.setBackground(Ui.endControl(context));
        close.setImageTintList(android.content.res.ColorStateList.valueOf(0xffffffff));
        split = control(R.drawable.nl_split, R.string.nl_dock_split, v -> actions.toggleSplit());
        split.setOnLongClickListener(v -> { actions.configureSplit(); return true; });
        more = control(R.drawable.nl_more, R.string.nl_dock_more, this::openMenu);

        clock = new LinearLayout(context);
        clock.setOrientation(VERTICAL);
        clock.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        clock.setPadding(dp(12), 0, dp(14), 0);
        time = Ui.text(context, "", TIME_SP, true, R.color.nl_text);
        time.setFontFeatureSettings("tnum");
        time.setSingleLine();
        date = Ui.text(context, "", DATE_SP, false, R.color.nl_text_muted);
        date.setSingleLine();
        date.setPadding(0, dp(3), 0, 0);
        clock.addView(time, new LayoutParams(-2, -2));
        clock.addView(date, new LayoutParams(-2, -2));
        // The notifications of the phone wait behind the clock, as on the phone itself.
        clock.setBackground(Ui.dockControl(context));
        clock.setOnClickListener(view -> actions.notifications());
        clock.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> markClock());
        clock.setClickable(false);
        clock.setFocusable(false);
        assemble();
        show(EnumSet.noneOf(Control.class));
    }

    private int dp(float value) { return Ui.dp(getContext(), value * size); }

    /** Every button, symbol and the time. The thickness of the bar belongs to whoever places it. */
    public void setSize(int percent) {
        if (size == percent / 100f) return;
        size = percent / 100f;
        time.setTextSize(TIME_SP * size);
        date.setTextSize(DATE_SP * size);
        clock.setPadding(dp(12), 0, dp(14), 0);
        markFrontApp();
        assemble();
    }

    private void assemble() {
        removeAllViews();
        horizontalScroll.removeAllViews();
        verticalScroll.removeAllViews();
        paintGround();
        setOrientation(vertical ? VERTICAL : HORIZONTAL);
        setGravity(vertical ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL);
        // The main button and the time end where the cards of Home end.
        int pad = Ui.dp(getContext(), HomePage.MARGIN_DP + 4);
        setPadding(vertical ? 0 : pad, vertical ? pad : 0, vertical ? 0 : pad, vertical ? pad : 0);
        openApps.setOrientation(vertical ? VERTICAL : HORIZONTAL);
        for (int i = 0; i < openApps.getChildCount(); i++) openApps.getChildAt(i).setLayoutParams(cell());
        lines = new View[]{line(), line()};
        addView(start, cell());
        addView(back, cell());
        addView(close, cell());
        addView(lines[0]);
        addView(voice, cell());
        addView(search, cell()); // Only where nobody can listen: then it stands in the place of the microphone.
        addView(lines[1]);
        showLines();
        if (vertical) {
            verticalScroll.addView(openApps, new FrameLayout.LayoutParams(-1, -2));
            addView(verticalScroll, new LayoutParams(-1, 0, 1));
        } else {
            horizontalScroll.addView(openApps, new FrameLayout.LayoutParams(-2, -1));
            addView(horizontalScroll, new LayoutParams(0, -1, 1));
        }
        for (View view : new View[]{split, more}) addView(view, cell());
        // A column at the side is too narrow for the time beside its icons.
        if (!vertical) addView(clock, new LayoutParams(-2, -1));
    }

    private View line() {
        Context context = getContext();
        View line = Ui.separator(context, Ui.palette(), !vertical);
        int thick = Math.max(1, Ui.dp(context, 1)), length = dp(LINE_LENGTH_DP), beside = dp((LINE_DP - 1) / 2f);
        LayoutParams place = vertical ? new LayoutParams(length, thick) : new LayoutParams(thick, length);
        place.gravity = vertical ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL;
        if (vertical) { place.topMargin = beside; place.bottomMargin = beside; } else { place.leftMargin = beside; place.rightMargin = beside; }
        line.setLayoutParams(place);
        return line;
    }

    private void showLines() {
        if (lines.length == 0) return;
        Ui.visible(lines[0], voice.getVisibility() == VISIBLE || search.getVisibility() == VISIBLE);
        Ui.visible(lines[1], !shown.isEmpty());
    }

    private void paintGround() {
        Context context = getContext();
        int side = vertical || edgeMode ? 0 : Ui.dp(context, HomePage.MARGIN_DP);
        int bottom = vertical || edgeMode ? 0 : Ui.dp(context, 4);
        setBackground(new android.graphics.drawable.InsetDrawable(
                Ui.projectionPanel(context, Ui.palette(), 18), side, 0, side, bottom));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (!vertical) {
            View[] fixedControls = {start, back, close, voice, search, split, more};
            int visible = 0;
            for (View control : fixedControls) if (control.getVisibility() != GONE) visible++;
            int room = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
            for (View line : lines) if (line.getVisibility() != GONE) room -= dp(LINE_DP);
            // On an upright screen the buttons move together, so that three open apps are in sight. If that is not
            // enough, first the date and then the time make room: the car has them too, but no other way back to those apps.
            int places = visible + Math.min(APPS_IN_SIGHT, shown.size());
            int spare = room - places * dp(56);
            Ui.visible(date, true);
            int clockRoom = clockWidth(heightSpec);
            if (clockRoom > spare) { Ui.visible(date, false); clockRoom = clockWidth(heightSpec); }
            boolean showClock = clockRoom <= spare;
            Ui.visible(clock, showClock);
            if (showClock) room -= clockRoom;
            int size = Math.max(Ui.dp(getContext(), Ui.MIN_TOUCH_DP),
                    Math.min(dp(CELL_DP), room / Math.max(1, places)));
            for (View control : fixedControls) control.getLayoutParams().width = size;
            for (int i = 0; i < openApps.getChildCount(); i++) openApps.getChildAt(i).getLayoutParams().width = size;
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private int clockWidth(int heightSpec) {
        clock.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), heightSpec);
        return clock.getMeasuredWidth();
    }

    private void start() {
        if (android.os.SystemClock.uptimeMillis() - changed < CHANGE_MS) return;
        if (onHome) actions.apps(); else actions.home();
    }

    /** @param home the driver looks at Home, so the button offers all apps; otherwise it offers Home */
    public void setOnHome(boolean home) {
        if (onHome == home) return;
        onHome = home;
        changed = android.os.SystemClock.uptimeMillis();
        String label = getContext().getString(home ? R.string.nl_dock_apps : R.string.nl_dock_home);
        start.setContentDescription(label);
        start.setTooltipText(label);
        Ui.changeIcon(start, home ? R.drawable.nl_apps : R.drawable.nl_home);
    }

    private void openMenu(View anchor) {
        java.util.List<Sheet.Item> items = new java.util.ArrayList<>();
        java.util.List<Runnable> run = new java.util.ArrayList<>();
        add(items, run, R.string.nl_dock_screen, "", actions::sizes);
        if (notificationsAvailable) add(items, run, R.string.nl_dock_notifications,
                notificationCount > 0 ? String.valueOf(notificationCount) : "", actions::notifications);
        if (edgeAvailable) add(items, run, R.string.nl_dock_placement, "", actions::chooseDockEdge);
        if (catalogAvailable) add(items, run, R.string.nl_catalog_workspace,
                getContext().getString(catalogActive ? R.string.nl_on : R.string.nl_off), actions::toggleCatalog);
        if (workspacesAvailable) {
            add(items, run, R.string.nl_dock_workspaces, "", actions::chooseWorkspace);
            add(items, run, R.string.nl_dock_workspace_save, "", actions::saveWorkspace);
        }
        new Sheet.Builder(getContext()).setTitle(R.string.nl_dock_more)
                .setItems(items, (sheet, index) -> run.get(index).run())
                .setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private void add(java.util.List<Sheet.Item> items, java.util.List<Runnable> run, int title, String detail, Runnable action) {
        items.add(new Sheet.Item(getContext().getString(title), detail));
        run.add(action);
    }

    private ImageButton control(int icon, int label, OnClickListener click) { return control(icon, label, GLYPH_DP, click); }

    private ImageButton control(int icon, int label, int pictureDp, OnClickListener click) {
        ImageButton button = Ui.iconButton(getContext(), icon, label);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setBackground(Ui.dockControl(getContext()));
        button.setFocusable(true);
        button.setOnClickListener(click);
        pad(button, pictureDp);
        return button;
    }

    /** The cell is the target of the finger. The picture inside keeps its size whatever the bar measures. */
    private void pad(ImageView view, int pictureDp) {
        view.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int picture = dp(pictureDp);
            int x = Math.max(0, (r - l - picture) / 2), y = Math.max(0, (b - t - picture) / 2);
            if (v.getPaddingLeft() != x || v.getPaddingTop() != y) v.post(() -> v.setPadding(x, y, x, y));
        });
        int first = dp((CELL_DP - pictureDp) / 2f);
        view.setPadding(first, first, first, first);
    }

    private LayoutParams cell() {
        int size = dp(CELL_DP);
        return vertical ? new LayoutParams(-1, size) : new LayoutParams(size, -1);
    }

    public void setCatalogAvailable(boolean available, boolean active) { catalogAvailable = available; catalogActive = active; }

    public void setEdgeAvailable(boolean available, boolean active) { edgeAvailable = available; if (edgeMode != active) { edgeMode = active; paintGround(); } }

    public void setWorkspacesAvailable(boolean available) { workspacesAvailable = available; }

    public boolean onEdge() { return edgeMode; }

    public void setVertical(boolean value) {
        if (vertical == value) return;
        vertical = value;
        assemble();
    }

    public void show(EnumSet<Control> controls) {
        offer(back, controls.contains(Control.BACK));
        offer(close, controls.contains(Control.CLOSE));
        Ui.visible(search, controls.contains(Control.SEARCH) && voice.getVisibility() != VISIBLE);
        Ui.visible(split, controls.contains(Control.SPLIT));
        showLines();
    }

    private static void offer(ImageButton button, boolean active) {
        button.setEnabled(active);
        button.setImageAlpha(active ? 255 : IDLE_ALPHA);
    }

    /** The apps that are open, in the order in which they were opened. */
    public void setOpenApps(List<AppEntry> entries) {
        if (sameEntries(entries)) return;
        // An app that stays keeps its button, and with it a finger that is down on it, and its picture.
        java.util.Map<ComponentName, View> before = new java.util.HashMap<>();
        for (int i = 0; i < shown.size(); i++) {
            AppEntry old = shown.get(i);
            if (entries.stream().anyMatch(app -> same(app, old))) before.put(old.component, openApps.getChildAt(i));
        }
        boolean first = shown.isEmpty();
        shown = List.copyOf(entries);
        for (int i = openApps.getChildCount() - 1; i >= 0; i--) if (!before.containsValue(openApps.getChildAt(i))) openApps.removeViewAt(i);
        for (int i = 0; i < shown.size(); i++) {
            View button = before.get(shown.get(i).component);
            if (button == null) {
                button = openApp(shown.get(i));
                openApps.addView(button, i, cell());
                if (!first) appear(button);
            } else if (openApps.getChildAt(i) != button) {
                openApps.removeView(button);
                openApps.addView(button, i);
            }
        }
        showLines();
        markFrontApp();
    }

    private ImageView openApp(AppEntry entry) {
        ImageView button = new ImageView(getContext());
        pad(button, APP_DP);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setBackground(Ui.dockControl(getContext()));
        button.setFocusable(true);
        button.setContentDescription(entry.label);
        button.setTooltipText(entry.label);
        Ui.asButton(button, null);
        button.setOnClickListener(v -> actions.open(entry));
        button.setOnLongClickListener(v -> { actions.holdOpenApp(entry); return true; });
        icons.into(button, entry.component);
        return button;
    }

    private static void appear(View button) {
        if (Ui.motionReduced() || !button.isAttachedToWindow()) return;
        button.setAlpha(0f);
        button.setScaleX(.7f);
        button.setScaleY(.7f);
        button.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160);
    }

    private boolean sameEntries(List<AppEntry> entries) {
        if (shown.size() != entries.size()) return false;
        for (int i = 0; i < shown.size(); i++) if (!same(shown.get(i), entries.get(i))) return false;
        return true;
    }

    private static boolean same(AppEntry one, AppEntry other) { return one.component.equals(other.component) && one.label.equals(other.label); }

    public void showVoice(boolean show) { Ui.visible(voice, show); showLines(); }

    /** Marks the app that covers the launcher; null while the launcher itself is in front. */
    public void setFrontApp(ComponentName component) {
        if (java.util.Objects.equals(frontApp, component)) return;
        frontApp = component;
        markFrontApp();
    }

    private void markFrontApp() {
        for (int i = 0; i < shown.size(); i++) {
            View button = openApps.getChildAt(i);
            boolean front = shown.get(i).component.equals(frontApp);
            button.setSelected(front);
            button.setForeground(front ? new FrontMark(getContext()) : null);
            button.setStateDescription(front ? getContext().getString(R.string.nl_dock_in_front) : null);
            // Seven or eight apps can be wider than a small screen.
            if (front) button.post(() -> button.requestRectangleOnScreen(new android.graphics.Rect(0, 0, button.getWidth(), button.getHeight())));
        }
    }

    public void setSplitState(boolean active, boolean pending) {
        split.setEnabled(!pending);
        Ui.setActive(split, active);
    }

    public void setSearching(boolean active) { Ui.setActive(search, active); }

    public void setClock(CharSequence now, CharSequence day) {
        if (!TextUtils.equals(time.getText(), now)) time.setText(now);
        if (!TextUtils.equals(date.getText(), day)) date.setText(day);
        clock.setContentDescription(now + ", " + day + (notificationsAvailable ? ". " + getContext().getString(
                freshNotifications ? R.string.nl_dock_notifications_new : R.string.nl_dock_notifications) : ""));
    }

    /** Returns true if the menu may have appeared or gone. */
    public boolean setNotifications(boolean available, int count) {
        int normalized = available ? Math.max(0, Math.min(999, count)) : 0;
        if (notificationsAvailable == available && notificationCount == normalized) return false;
        notificationsAvailable = available;
        notificationCount = normalized;
        clock.setClickable(available);
        clock.setFocusable(available);
        more.setContentDescription(getContext().getString(R.string.nl_dock_more)
                + (normalized > 0 ? ", " + normalized + " " + getContext().getString(R.string.nl_dock_notifications) : ""));
        return true;
    }

    /** A dot at the clock: something has come that the driver has not looked at. */
    public void setFreshNotifications(boolean fresh) {
        if (freshNotifications == fresh) return;
        freshNotifications = fresh;
        markClock();
    }

    private void markClock() {
        clock.getOverlay().clear();
        if (!freshNotifications || clock.getWidth() == 0) return;
        int size = dp(9);
        android.graphics.drawable.GradientDrawable dot = new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dot.setColor(Ui.palette().accent());
        int right = clock.getWidth() - dp(5), top = dp(8);
        dot.setBounds(right - size, top, right, top + size);
        clock.getOverlay().add(dot);
    }

    /** A short line on the glass, below the icon of the app in front. */
    private static final class FrontMark extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int width, height, above;
        FrontMark(Context context) {
            paint.setColor(Ui.palette().accent());
            width = Ui.dp(context, 22);
            height = Ui.dp(context, 3);
            above = Ui.dp(context, 7);
        }
        @Override public void draw(Canvas canvas) {
            float left = getBounds().exactCenterX() - width / 2f, bottom = getBounds().bottom - above;
            canvas.drawRoundRect(left, bottom - height, left + width, bottom, height, height, paint);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
