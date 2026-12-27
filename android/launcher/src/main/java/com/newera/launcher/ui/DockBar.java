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
 * The bar that never leaves the screen, in three groups with a fine line between them.
 * <ol>
 * <li>Where to go. The first button leads from Home to all apps, and from everywhere else to Home; its picture is the
 * place it leads to. Back beside it goes one step back in the open app, and from a page of the launcher to the app that
 * the driver has left open. Held down, it closes the open app, which the small cross on it tells. Where nothing is to go
 * back to, the first button takes both places, so that no other button ever moves.
 * <li>What to say: the microphone.
 * <li>Apps: the phone, then the open apps that the page itself does not show.
 * </ol>
 * The only clock of the launcher is at the end.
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
        void phone();
        void open(AppEntry app);
        void holdOpenApp(AppEntry app);
    }

    /** A second tap this soon was meant for the picture that the first one saw. */
    private static final long CHANGE_MS = 300;
    private static final int CELL_DP = 72, GLYPH_DP = 28, APP_DP = 46, VOICE_DP = 48,
            LINE_DP = 13, LINE_LENGTH_DP = 34;

    public final ImageButton start, back, voice;
    private final ImageButton search, split, more, phone;
    /** Before the microphone and before the apps. */
    private View[] lines = {};
    private final LinearLayout openApps, clock;
    private final HorizontalScrollView horizontalScroll;
    private final ScrollView verticalScroll;
    private final TextView time, date;
    private final IconCache icons;
    private final Actions actions;
    private boolean vertical, edgeAvailable, edgeMode, catalogAvailable, catalogActive, workspacesAvailable;
    private boolean notificationsAvailable;
    private int notificationCount;
    private List<AppEntry> shown = List.of();
    private ComponentName frontApp;
    private boolean onHome = true, closes;
    private long changed = -CHANGE_MS;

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
        verticalScroll = new ScrollView(context);
        verticalScroll.setVerticalScrollBarEnabled(false);
        verticalScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        phone = control(R.drawable.nl_phone, R.string.nl_phone, v -> actions.phone());
        search = control(R.drawable.nl_search, R.string.nl_apps_search, v -> actions.searchApps());
        back = control(R.drawable.nl_back, R.string.nl_dock_back, v -> actions.back());
        back.setOnLongClickListener(v -> { if (closes) actions.closeApp(); return closes; });
        split = control(R.drawable.nl_split, R.string.nl_dock_split, v -> actions.toggleSplit());
        split.setOnLongClickListener(v -> { actions.configureSplit(); return true; });
        more = control(R.drawable.nl_more, R.string.nl_dock_more, this::openMenu);

        clock = new LinearLayout(context);
        clock.setOrientation(VERTICAL);
        clock.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        clock.setPadding(Ui.dp(context, 12), 0, Ui.dp(context, 14), 0);
        time = Ui.text(context, "", 26, true, R.color.nl_text);
        time.setFontFeatureSettings("tnum");
        time.setSingleLine();
        date = Ui.text(context, "", 15, false, R.color.nl_text_muted);
        date.setSingleLine();
        date.setPadding(0, Ui.dp(context, 3), 0, 0);
        clock.addView(time, new LayoutParams(-2, -2));
        clock.addView(date, new LayoutParams(-2, -2));
        assemble();
        show(EnumSet.noneOf(Control.class));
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
        addView(lines[0]);
        addView(voice, cell());
        addView(search, cell()); // Only where nobody can listen: then it stands in the place of the microphone.
        addView(lines[1]);
        addView(phone, cell());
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
        int thick = Math.max(1, Ui.dp(context, 1)), length = Ui.dp(context, LINE_LENGTH_DP), beside = Ui.dp(context, (LINE_DP - 1) / 2f);
        LayoutParams place = vertical ? new LayoutParams(length, thick) : new LayoutParams(thick, length);
        place.gravity = vertical ? Gravity.CENTER_HORIZONTAL : Gravity.CENTER_VERTICAL;
        if (vertical) { place.topMargin = beside; place.bottomMargin = beside; } else { place.leftMargin = beside; place.rightMargin = beside; }
        line.setLayoutParams(place);
        return line;
    }

    private void showLines() {
        if (lines.length == 0) return;
        Ui.visible(lines[0], voice.getVisibility() == VISIBLE || search.getVisibility() == VISIBLE);
        Ui.visible(lines[1], phone.getVisibility() == VISIBLE || !shown.isEmpty());
        if (vertical) start.getLayoutParams().height = Ui.dp(getContext(), CELL_DP) * (back.getVisibility() == VISIBLE ? 1 : 2);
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
            View[] fixedControls = {start, back, voice, search, phone, split, more};
            int visible = 0;
            for (View control : fixedControls) if (control.getVisibility() != GONE || control == back) visible++;
            int room = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
            for (View line : lines) if (line.getVisibility() != GONE) room -= Ui.dp(getContext(), LINE_DP);
            int openAppRoom = shown.isEmpty() ? 0 : Ui.dp(getContext(), Ui.MIN_TOUCH_DP);
            clock.measure(MeasureSpec.makeMeasureSpec(Math.max(0, room), MeasureSpec.AT_MOST), heightSpec);
            int clockRoom = clock.getMeasuredWidth();
            boolean showClock = room >= visible * Ui.dp(getContext(), 56) + clockRoom + openAppRoom;
            Ui.visible(clock, showClock);
            if (showClock) room -= clockRoom;
            int size = Math.max(Ui.dp(getContext(), Ui.MIN_TOUCH_DP),
                    Math.min(Ui.dp(getContext(), CELL_DP), (room - openAppRoom) / Math.max(1, visible)));
            for (View control : fixedControls) control.getLayoutParams().width = size;
            if (back.getVisibility() == GONE) start.getLayoutParams().width = 2 * size;
        }
        super.onMeasure(widthSpec, heightSpec);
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
            int picture = Ui.dp(getContext(), pictureDp);
            int x = Math.max(0, (r - l - picture) / 2), y = Math.max(0, (b - t - picture) / 2);
            if (v.getPaddingLeft() != x || v.getPaddingTop() != y) v.post(() -> v.setPadding(x, y, x, y));
        });
        int first = Ui.dp(getContext(), (CELL_DP - pictureDp) / 2f);
        view.setPadding(first, first, first, first);
    }

    private LayoutParams cell() {
        int size = Ui.dp(getContext(), CELL_DP);
        return vertical ? new LayoutParams(-1, size) : new LayoutParams(size, -1);
    }

    public void setCatalogAvailable(boolean available, boolean active) { catalogAvailable = available; catalogActive = active; }

    public void setEdgeAvailable(boolean available, boolean active) { edgeAvailable = available; if (edgeMode != active) { edgeMode = active; paintGround(); } }

    public void setWorkspacesAvailable(boolean available) { workspacesAvailable = available; }

    /** Something for the menu: optional abilities that the host announced. */
    public boolean hasExtras() { return notificationsAvailable || edgeAvailable || catalogAvailable || workspacesAvailable; }
    public boolean onEdge() { return edgeMode; }

    public void setVertical(boolean value) {
        if (vertical == value) return;
        vertical = value;
        assemble();
    }

    public void show(EnumSet<Control> controls) {
        closes = controls.contains(Control.CLOSE);
        String label = getContext().getString(closes ? R.string.nl_dock_back_close : R.string.nl_dock_back);
        back.setContentDescription(label);
        back.setTooltipText(closes ? null : label); // A tooltip would take the long press.
        back.setForeground(closes ? new CloseMark(getContext(), GLYPH_DP) : null);
        Ui.visible(search, controls.contains(Control.SEARCH) && voice.getVisibility() != VISIBLE);
        Ui.visible(back, controls.contains(Control.BACK));
        Ui.visible(split, controls.contains(Control.SPLIT));
        Ui.visible(more, controls.contains(Control.MORE));
        showLines();
    }

    /** The apps that are open, in the order in which they were opened. */
    public void setOpenApps(List<AppEntry> entries) {
        if (sameEntries(entries)) return;
        shown = List.copyOf(entries);
        openApps.removeAllViews();
        for (AppEntry entry : shown) {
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
            openApps.addView(button, cell());
        }
        showLines();
        markFrontApp();
    }

    private boolean sameEntries(List<AppEntry> entries) {
        if (shown.size() != entries.size()) return false;
        for (int i = 0; i < shown.size(); i++)
            if (!shown.get(i).component.equals(entries.get(i).component)
                    || !shown.get(i).label.equals(entries.get(i).label)) return false;
        return true;
    }

    public void showPhone(boolean show) { Ui.visible(phone, show); showLines(); }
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
        clock.setContentDescription(now + ", " + day);
    }

    /** Returns true if the menu may have appeared or gone. */
    public boolean setNotifications(boolean available, int count) {
        int normalized = available ? Math.max(0, Math.min(999, count)) : 0;
        if (notificationsAvailable == available && notificationCount == normalized) return false;
        notificationsAvailable = available;
        notificationCount = normalized;
        more.setContentDescription(getContext().getString(R.string.nl_dock_more)
                + (normalized > 0 ? ", " + normalized + " " + getContext().getString(R.string.nl_dock_notifications) : ""));
        return true;
    }

    /** A small cross at the arrow of Back: held down, it closes the app. */
    public static final class CloseMark extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float reach, arm;
        /** @param glyphDp the size of the arrow in the middle of the button */
        public CloseMark(Context context, float glyphDp) {
            float density = context.getResources().getDisplayMetrics().density;
            paint.setColor(com.newera.launcher.core.Palette.DANGER);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Math.max(1.5f, 1.8f * density));
            reach = glyphDp * .56f * density;
            arm = 3.6f * density;
        }
        @Override public void draw(Canvas canvas) {
            float x = getBounds().exactCenterX() + reach, y = getBounds().exactCenterY() - reach;
            canvas.drawLine(x - arm, y - arm, x + arm, y + arm, paint);
            canvas.drawLine(x + arm, y - arm, x - arm, y + arm, paint);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.TRANSLUCENT; }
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
