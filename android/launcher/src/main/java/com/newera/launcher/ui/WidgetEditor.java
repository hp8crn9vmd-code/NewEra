package com.newera.launcher.ui;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.core.WidgetEditHistory;
import com.newera.launcher.core.WidgetLayout;
import com.newera.launcher.core.WidgetPresets;
import com.newera.launcher.settings.Prefs;

import java.util.function.Consumer;

/**
 * Arranges the cards of Home, on the phone and on the car screen. The picture at the top is the page
 * itself: tap a card for another width, hold it to move it. The list below shows and hides cards and
 * does the same without dragging. Nothing is saved before the user says so.
 */
public final class WidgetEditor {
    /** Drags carry their editor and revision, so that a late drop cannot change another draft. */
    private record DragToken(WidgetEditor owner, WidgetLayout.Kind kind, long revision) {}

    private final Context context;
    private final int pageWidthDp;
    private final LinearLayout rows;
    private final WidgetEditHistory history;

    private WidgetEditor(Context context, WidgetLayout current, int pageWidthDp) {
        this.context = context;
        this.pageWidthDp = pageWidthDp;
        history = new WidgetEditHistory(current);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(context, 20);
        rows.setPadding(side, Ui.dp(context, 4), side, 0);
        render();
    }

    /** @param pageWidthDp width of Home on the car screen, which decides how many cards stand side by side */
    public static void open(Context context, WidgetLayout current, int pageWidthDp, Consumer<WidgetLayout> save) {
        WidgetEditor editor = new WidgetEditor(context, current, pageWidthDp);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(editor.rows);
        AlertDialog dialog = new AlertDialog.Builder(context).setTitle(R.string.nl_widget_edit).setView(scroll)
                .setNegativeButton(R.string.nl_action_cancel, null)
                .setNeutralButton(R.string.nl_widget_reset, null)
                .setPositiveButton(R.string.nl_widget_save, (d, which) -> save.accept(editor.history.current())).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                .setOnClickListener(v -> editor.apply(WidgetLayout.defaults())));
        dialog.show();
    }

    private void apply(WidgetLayout next) { if (history.apply(next)) render(); }

    private void render() {
        rows.removeAllViews();
        renderPage();
        rows.addView(Ui.text(context, context.getString(R.string.nl_widget_hint), 14, false, R.color.nl_text_muted), wide(10));
        WidgetLayout draft = history.current();
        long visible = draft.widgets().stream().filter(WidgetLayout.Widget::visible).count();
        for (int i = 0; i < draft.widgets().size(); i++) {
            WidgetLayout.Widget widget = draft.widgets().get(i);
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            CheckBox shown = new CheckBox(context);
            shown.setText(label(widget.kind()));
            shown.setTextSize(16);
            shown.setTextColor(Ui.color(context, R.color.nl_text));
            shown.setMinHeight(Ui.dp(context, 52));
            shown.setPadding(Ui.dp(context, 10), 0, 0, 0);
            shown.setChecked(widget.visible());
            // An empty Home would look like a fault, so the last card stays.
            shown.setEnabled(!widget.visible() || visible > 1);
            shown.setOnCheckedChangeListener((button, on) -> apply(draft.change(widget.kind(), on, widget.span())));
            row.addView(shown, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(arrow(R.drawable.nl_up, R.string.nl_settings_move_up, i > 0, () -> apply(draft.move(widget.kind(), -1))));
            row.addView(arrow(R.drawable.nl_down, R.string.nl_settings_move_down, i + 1 < draft.widgets().size(),
                    () -> apply(draft.move(widget.kind(), 1))));
            rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        if (!history.canUndo()) return;
        Button undo = new Button(context, null, android.R.attr.borderlessButtonStyle);
        undo.setText(R.string.nl_widget_undo);
        undo.setAllCaps(false);
        undo.setOnClickListener(v -> { if (history.undo()) render(); });
        rows.addView(undo, new LinearLayout.LayoutParams(-2, -2));
    }

    private LinearLayout.LayoutParams wide(int topDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = params.bottomMargin = Ui.dp(context, topDp);
        return params;
    }

    private ImageButton arrow(int icon, int label, boolean enabled, Runnable action) {
        ImageButton button = Ui.iconButton(context, icon, label);
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : .3f);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    /** Home in small: the same rows and widths. */
    private void renderPage() {
        LinearLayout page = new LinearLayout(context);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackground(Ui.rounded(Ui.color(context, R.color.nl_bg), Ui.dp(context, 14)));
        int frame = Ui.dp(context, 6), gap = Ui.dp(context, 3);
        page.setPadding(frame, frame, frame, frame);
        WidgetLayout draft = history.current();
        WidgetLayout.RenderPlan plan = draft.renderPlan(pageWidthDp);
        LinearLayout row = null;
        int current = -1;
        for (WidgetLayout.Cell cell : plan.cells()) {
            if (cell.row() != current) {
                current = cell.row();
                row = new LinearLayout(context);
                page.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            String name = context.getString(label(cell.kind()));
            TextView tile = Ui.text(context, name, 14, true, R.color.nl_text);
            tile.setGravity(Gravity.CENTER);
            tile.setMaxLines(2);
            tile.setBackground(Ui.glassPressable(context, 10));
            tile.setPadding(frame, frame, frame, frame);
            Ui.asButton(tile, context.getString(R.string.nl_widget_change_width));
            tile.setOnLongClickListener(v -> v.startDragAndDrop(ClipData.newPlainText("home-card", ""),
                    new View.DragShadowBuilder(v), new DragToken(this, cell.kind(), history.revision()), 0));
            tile.setOnClickListener(v -> {
                for (WidgetLayout.Widget widget : draft.widgets()) if (widget.kind() == cell.kind())
                    apply(draft.change(widget.kind(), true, WidgetLayout.nextSpan(widget.span())));
            });
            acceptDrops(tile, cell.kind(), plan.columns() > 1);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, Ui.dp(context, 68), cell.span());
            params.setMargins(gap, gap, gap, gap);
            row.addView(tile, params);
        }
        rows.addView(page, new LinearLayout.LayoutParams(-1, -2));
    }

    private void acceptDrops(View view, WidgetLayout.Kind target, boolean sideBySide) {
        view.setOnDragListener((v, event) -> {
            if (!(event.getLocalState() instanceof DragToken token) || token.owner() != this) return false;
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_ENTERED -> v.setAlpha(.6f);
                case DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> v.setAlpha(1f);
                case DragEvent.ACTION_DROP -> {
                    v.setAlpha(1f);
                    boolean after = sideBySide ? event.getX() >= v.getWidth() / 2f : event.getY() >= v.getHeight() / 2f;
                    // Rebuild only after Android finishes dispatching the drop.
                    rows.post(() -> { if (rows.isAttachedToWindow() && history.drop(token.revision(), token.kind(), target, after)) render(); });
                }
                default -> { }
            }
            return true;
        });
    }

    // ---------------------------------------------------------------- saved arrangements

    public static int presetLabel(WidgetPresets.Preset preset) {
        return switch (preset) {
            case DAY -> R.string.nl_preset_day;
            case NIGHT -> R.string.nl_preset_night;
            case TRIP -> R.string.nl_preset_trip;
            case COMMUTE -> R.string.nl_preset_commute;
        };
    }

    /** One tap switches between arrangements with fixed names, so nothing is typed on the car screen. */
    public static void choosePreset(Context context, Prefs prefs, Runnable chosen) {
        WidgetPresets.Preset[] presets = WidgetPresets.Preset.values();
        String[] names = new String[presets.length];
        for (int i = 0; i < presets.length; i++) names[i] = context.getString(presetLabel(presets[i]));
        new AlertDialog.Builder(context).setTitle(R.string.nl_widget_preset)
                .setSingleChoiceItems(names, prefs.widgetPresets().active().ordinal(), (dialog, which) -> {
                    dialog.dismiss();
                    prefs.switchWidgetPreset(presets[which]);
                    chosen.run();
                })
                .setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    public static int label(WidgetLayout.Kind kind) {
        return switch (kind) {
            case NAVIGATION -> R.string.nl_role_map;
            case MUSIC -> R.string.nl_card_music;
            case PHONE -> R.string.nl_role_phone;
            case APPS -> R.string.nl_card_apps;
            case WEATHER -> R.string.nl_card_weather;
            case VOICE -> R.string.nl_role_voice;
            case CONNECTION -> R.string.nl_card_connection;
        };
    }
}
