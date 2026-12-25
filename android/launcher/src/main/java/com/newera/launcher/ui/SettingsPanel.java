package com.newera.launcher.ui;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.newera.launcher.R;
import com.newera.launcher.apps.AppCatalog;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.Favorites;
import com.newera.launcher.core.Palette;
import com.newera.launcher.settings.Prefs;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Settings on the car screen. Every row says what is set now, and every change is written to
 * {@link Prefs} at once. The phone offers the same settings with its own views.
 */
public final class SettingsPanel extends ScrollView {
    public interface Hooks {
        /** Asks the host to switch the display of the phone. */
        void phoneScreen();
        /** Called when weather is switched on; false when no town is known yet. */
        boolean weatherReady();
        void arrangeHome();
        void chooseLayout();
    }

    private static final int TWO_COLUMNS_DP = 880;

    private final Prefs prefs;
    private final IconCache icons;
    private final Supplier<List<AppEntry>> apps;
    private final Hooks hooks;
    private final LinearLayout content;
    private int columns;

    public SettingsPanel(Context context, Prefs prefs, IconCache icons, Supplier<List<AppEntry>> apps, Hooks hooks) {
        super(context);
        this.prefs = prefs;
        this.icons = icons;
        this.apps = apps;
        this.hooks = hooks;
        setBackground(Ui.workspaceBackdrop(context));
        setFillViewport(true);
        content = new LinearLayout(context);
        int pad = Ui.dp(context, 12);
        content.setPadding(pad, pad, pad, pad);
        content.setBaselineAligned(false);
        addView(content, new LayoutParams(-1, -2));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        int next = w >= Ui.dp(getContext(), TWO_COLUMNS_DP) ? 2 : 1;
        if (next != columns) { columns = next; post(this::rebuild); }
    }

    /** Redraws from the stored values, e.g. after the app list loaded or the phone changed them. */
    public void rebuild() {
        if (columns == 0) return;
        final int scroll = getScrollY();
        content.removeAllViews();
        LinearLayout first = column(), second = columns == 2 ? column() : first;

        LinearLayout chosen = card(first, R.string.nl_settings_apps);
        appRow(chosen, R.string.nl_role_map, R.drawable.nl_map, prefs.navigationApp(), prefs::setNavigationApp);
        appRow(chosen, R.string.nl_role_phone, R.drawable.nl_phone, prefs.phoneApp(), prefs::setPhoneApp);
        appRow(chosen, R.string.nl_role_voice, R.drawable.nl_mic, prefs.voiceApp(), prefs::setVoiceApp);
        toggle(chosen, R.string.nl_settings_auto_map, 0, prefs.autoMap(), prefs::setAutoMap);

        LinearLayout dock = card(first, R.string.nl_settings_dock);
        List<String> ordered = prefs.favorites().items();
        for (int i = 0; i < ordered.size(); i++) {
            AppEntry app = AppCatalog.find(apps.get(), ordered.get(i));
            if (app != null) dockRow(dock, app, i > 0, i + 1 < ordered.size());
        }
        if (ordered.size() < Favorites.MAX) actionRow(dock, R.string.nl_settings_add_app, R.string.nl_settings_add_app_hint,
                R.drawable.nl_plus, () -> choose(R.string.nl_settings_add_app, false, app -> change(all -> all.add(app.key))));

        LinearLayout home = card(second, R.string.nl_settings_home);
        actionRow(home, R.string.nl_widget_edit, 0, 0, hooks::arrangeHome);
        valueRow(home, R.string.nl_widget_preset, WidgetEditor.presetLabel(prefs.widgetPresets().active()), hooks::chooseLayout);

        LinearLayout extras = card(second, R.string.nl_settings_music_weather);
        toggle(extras, R.string.nl_settings_music_panel, 0, prefs.musicVisible(), on -> { prefs.setMusicVisible(on); rebuild(); });
        if (prefs.musicVisible()) toggle(extras, R.string.nl_settings_music_right, 0, prefs.musicOnRight(), prefs::setMusicOnRight);
        toggle(extras, R.string.nl_settings_weather, R.string.nl_settings_weather_source, prefs.weather(), on -> {
            prefs.setWeather(on && hooks.weatherReady());
            rebuild();
        });

        LinearLayout look = card(second, R.string.nl_settings_look);
        valueRow(look, R.string.nl_settings_theme_title, themeLabel(prefs.palette()), this::chooseTheme);
        toggle(look, R.string.nl_settings_clock_24h, 0, prefs.clock24h(), prefs::setClock24h);
        toggle(look, R.string.nl_settings_reduce_motion, 0, prefs.reduceMotion(), prefs::setReduceMotion);
        actionRow(look, R.string.nl_settings_phone_toggle, 0, R.drawable.nl_phone, hooks::phoneScreen);
        if (scroll > 0) post(() -> scrollTo(0, scroll));
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        content.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        return column;
    }

    private LinearLayout card(LinearLayout parent, int heading) {
        Context context = getContext();
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.glass(context, Ui.CARD_RADIUS_DP));
        card.setPadding(0, Ui.dp(context, 16), 0, Ui.dp(context, 6));
        TextView title = Ui.text(context, context.getString(heading), 15, true, R.color.nl_accent);
        title.setPadding(Ui.dp(context, 20), 0, Ui.dp(context, 20), Ui.dp(context, 4));
        title.setAccessibilityHeading(true);
        card.addView(title);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        int gap = Ui.dp(context, 6);
        params.setMargins(gap, gap, gap, gap);
        parent.addView(card, params);
        return card;
    }

    // ---------------------------------------------------------------- rows

    private ImageView picture() {
        ImageView view = new ImageView(getContext());
        view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    private void glyph(ImageView view, int icon) {
        view.setImageResource(icon);
        view.setImageTintList(ColorStateList.valueOf(Ui.color(getContext(), R.color.nl_text_muted)));
        int pad = Ui.dp(getContext(), 6);
        view.setPadding(pad, pad, pad, pad);
    }

    /** Leading picture, a label and one quiet line below it. Null parts are left out. */
    private LinearLayout row(LinearLayout card, ImageView leading, CharSequence label, CharSequence detail, Runnable tap) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(context, 68));
        row.setPadding(Ui.dp(context, 20), Ui.dp(context, 10), Ui.dp(context, 20), Ui.dp(context, 10));
        if (leading != null) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(Ui.dp(context, 40), Ui.dp(context, 40));
            params.rightMargin = Ui.dp(context, 18);
            row.addView(leading, params);
        }
        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.text(context, label, 18, false, R.color.nl_text);
        title.setMaxLines(2);
        texts.addView(title);
        if (detail != null) {
            TextView line = Ui.text(context, detail, 15, false, R.color.nl_text_muted);
            line.setMaxLines(2);
            line.setPadding(0, Ui.dp(context, 4), 0, 0);
            texts.addView(line);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        if (tap != null) {
            row.setBackground(Ui.pressable(context, 0, Ui.dp(context, 12)));
            row.setFocusable(true);
            row.setOnClickListener(v -> tap.run());
            Ui.asButton(row, null);
        }
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private void appRow(LinearLayout card, int role, int unset, ComponentName current, Consumer<ComponentName> save) {
        AppEntry app = current == null ? null : AppCatalog.find(apps.get(), current.flattenToString());
        ImageView icon = picture();
        if (app == null) glyph(icon, unset); else icons.into(icon, app.component);
        String task = getContext().getString(role);
        row(card, icon, task, app == null ? getContext().getString(R.string.nl_settings_none)
                        : app.label.equalsIgnoreCase(task) ? null : app.label,
                () -> choose(role, true, choice -> { save.accept(choice == null ? null : choice.component); rebuild(); }));
    }

    private void actionRow(LinearLayout card, int label, int detail, int icon, Runnable tap) {
        ImageView picture = icon == 0 ? null : picture();
        if (picture != null) glyph(picture, icon);
        row(card, picture, getContext().getString(label), detail == 0 ? null : getContext().getString(detail), tap);
    }

    private void valueRow(LinearLayout card, int label, int value, Runnable tap) {
        row(card, null, getContext().getString(label), getContext().getString(value), tap);
    }

    private void toggle(LinearLayout card, int label, int detail, boolean on, Consumer<Boolean> save) {
        Switch control = new Switch(getContext());
        control.setChecked(on);
        control.setClickable(false);
        control.setFocusable(false);
        control.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        control.setScaleX(1.25f);
        control.setScaleY(1.25f);
        String name = getContext().getString(label);
        // The whole row is the switch, not only the small control at its end.
        LinearLayout row = row(card, null, name, detail == 0 ? null : getContext().getString(detail), () -> {
            control.toggle();
            save.accept(control.isChecked());
        });
        LinearLayout.LayoutParams end = new LinearLayout.LayoutParams(-2, -2);
        end.setMargins(Ui.dp(getContext(), 18), 0, Ui.dp(getContext(), 8), 0);
        row.addView(control, end);
        row.setContentDescription(name);
        row.setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(control.isChecked());
            }
        });
    }

    private void dockRow(LinearLayout card, AppEntry app, boolean canMoveUp, boolean canMoveDown) {
        ImageView icon = picture();
        icons.into(icon, app.component);
        LinearLayout row = row(card, icon, app.label, null, null);
        control(row, R.drawable.nl_up, R.string.nl_settings_move_up, canMoveUp, () -> change(all -> all.move(app.key, -1)));
        control(row, R.drawable.nl_down, R.string.nl_settings_move_down, canMoveDown, () -> change(all -> all.move(app.key, 1)));
        control(row, R.drawable.nl_close, R.string.nl_settings_remove, true, () -> change(all -> all.remove(app.key)));
    }

    private void control(LinearLayout row, int icon, int label, boolean enabled, Runnable action) {
        ImageButton button = Ui.iconButton(getContext(), icon, label);
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : .3f);
        button.setOnClickListener(v -> action.run());
        int size = Ui.dp(getContext(), 56);
        row.addView(button, new LinearLayout.LayoutParams(size, size));
    }

    // ---------------------------------------------------------------- choices

    /** Opened from Home, where the card of an app that is not chosen yet leads here. */
    public void chooseMap() { choose(R.string.nl_role_map, true, app -> { prefs.setNavigationApp(app == null ? null : app.component); rebuild(); }); }
    public void choosePhone() { choose(R.string.nl_role_phone, true, app -> { prefs.setPhoneApp(app == null ? null : app.component); rebuild(); }); }
    public void chooseVoice() { choose(R.string.nl_role_voice, true, app -> { prefs.setVoiceApp(app == null ? null : app.component); rebuild(); }); }

    private void choose(int title, boolean none, Consumer<AppEntry> chosen) {
        AppChooser.show(getContext(), icons, title, List.copyOf(apps.get()), none, chosen);
    }

    private void change(java.util.function.Predicate<Favorites> edit) {
        Favorites favorites = prefs.favorites();
        if (edit.test(favorites)) prefs.setFavorites(favorites);
        rebuild();
    }

    public static int themeLabel(Palette palette) { return palette == Palette.NIGHT ? R.string.nl_theme_night : R.string.nl_theme_dark; }

    /** A fixed choice of palettes. The launcher redraws through the preference listener. */
    private void chooseTheme() {
        Palette[] all = Palette.ALL;
        String[] labels = new String[all.length];
        int checked = 0;
        for (int i = 0; i < all.length; i++) {
            labels[i] = getContext().getString(themeLabel(all[i]));
            if (all[i] == prefs.palette()) checked = i;
        }
        new AlertDialog.Builder(getContext()).setTitle(R.string.nl_settings_theme_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    if (all[which] != prefs.palette()) prefs.setPalette(all[which]);
                })
                .setNegativeButton(R.string.nl_action_cancel, null).show();
    }
}
