package com.newera.launcher.ui;

import android.app.AlertDialog;
import android.content.Context;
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
import com.newera.launcher.settings.Prefs;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Settings shared by the car screen and the phone. Every change is written to {@link Prefs} at once. */
public final class SettingsPanel extends ScrollView {
    public interface Hooks {
        /** Null on the phone: only the car screen can ask the host to switch the phone display. */
        Runnable phoneScreen();
        /** Called when weather is switched on. The phone screen asks for the town there. */
        void weatherEnabled(Consumer<Boolean> granted);
        /** Phone only: choose another town for the weather. */
        default void changeWeatherPlace(Runnable changed) {}
        /** Phone only: native widget flow, or null where binding is not offered. */
        default com.newera.launcher.settings.NativeWidgetFlow nativeWidgets() { return null; }
    }

    private final Prefs prefs;
    private final IconCache icons;
    private final Supplier<List<AppEntry>> apps;
    private final Hooks hooks;
    private final LinearLayout content;
    private final boolean phoneMode;
    public SettingsPanel(Context context, Prefs prefs, IconCache icons, Supplier<List<AppEntry>> apps, Hooks hooks) {
        this(context, prefs, icons, apps, hooks, false);
    }

    public SettingsPanel(Context context, Prefs prefs, IconCache icons, Supplier<List<AppEntry>> apps,
                         Hooks hooks, boolean phoneMode) {
        super(context);
        this.phoneMode = phoneMode;
        this.prefs = prefs;
        this.icons = icons;
        this.apps = apps;
        this.hooks = hooks;
        setBackground(Ui.workspaceBackdrop(context));
        setFillViewport(true);
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(context, 20);
        content.setPadding(pad, pad, pad, pad);
        addView(content, new LayoutParams(-1, -2));
        rebuild();
    }

    /** Redraws from the stored values, e.g. after the app list loaded or another screen changed them. */
    public void rebuild() {
        Context context = getContext();
        final int previousScroll = getScrollY();
        content.removeAllViews();
        sections.clear();
        TextView title = Ui.text(context, context.getString(R.string.nl_settings_title), 26, true, R.color.nl_text);
        title.setPadding(0, 0, 0, Ui.dp(context, 12));
        content.addView(title);
        if (phoneMode) {
            LinearLayout intro = group();
            TextView message = Ui.text(context, context.getString(R.string.nl_phone_intro), 14, false, R.color.nl_text_muted);
            message.setLineSpacing(Ui.dp(context, 3), 1f);
            intro.addView(message, new LinearLayout.LayoutParams(-1, -2));
            if (checklistShown()) setupChecklist(context);
        }

        section(R.string.nl_settings_display_group);
        LinearLayout display = group();
        Switch music = toggle(display, R.string.nl_settings_music_panel, prefs.musicVisible(), prefs::setMusicVisible);
        Switch right = toggle(display, R.string.nl_settings_music_right, prefs.musicOnRight(), prefs::setMusicOnRight);
        right.setEnabled(music.isChecked());
        music.setOnCheckedChangeListener((button, checked) -> {
            prefs.setMusicVisible(checked);
            right.setEnabled(checked);
        });
        toggle(display, R.string.nl_settings_clock_24h, prefs.clock24h(), prefs::setClock24h);
        toggle(display, R.string.nl_settings_reduce_motion, prefs.reduceMotion(), prefs::setReduceMotion);
        TextView theme = Ui.pill(context, context.getString(R.string.nl_settings_theme, themeLabel(context, prefs.palette())));
        theme.setOnClickListener(v -> chooseTheme(context));
        LinearLayout.LayoutParams themeParams = new LinearLayout.LayoutParams(-2, -2);
        themeParams.topMargin = Ui.dp(context, 8);
        display.addView(theme, themeParams);

        section(R.string.nl_settings_connection_group);
        LinearLayout connection = group();
        toggle(connection, R.string.nl_settings_auto_map, prefs.autoMap(), prefs::setAutoMap);
        toggle(connection, R.string.nl_settings_weather, prefs.weather(), on -> {
            if (!on) { prefs.setWeather(false); if (checklistShown()) rebuild(); return; }
            hooks.weatherEnabled(granted -> { prefs.setWeather(granted); rebuild(); });
        });
        var town = prefs.weatherPlace();
        if (phoneMode && prefs.weather() && town != null) {
            TextView place = Ui.pill(context, context.getString(R.string.nl_settings_weather_town, town.name()));
            place.setOnClickListener(v -> hooks.changeWeatherPlace(this::rebuild));
            connection.addView(place, new LinearLayout.LayoutParams(-2, -2));
        }

        section(R.string.nl_settings_navigation_app);
        AppEntry nav = AppCatalog.find(apps.get(), prefs.navigationApp() == null ? null : prefs.navigationApp().flattenToString());
        LinearLayout navRow = row(nav, nav == null ? context.getString(R.string.nl_settings_none) : nav.label);
        navRow.setOnClickListener(v -> pick(R.string.nl_settings_pick_navigation, true, choice -> {
            prefs.setNavigationApp(choice == null ? null : choice.component);
            rebuild();
        }));
        content.addView(navRow);

        section(R.string.nl_settings_voice_app);
        var voiceComponent = prefs.voiceApp();
        AppEntry voice = AppCatalog.find(apps.get(), voiceComponent == null ? null : voiceComponent.flattenToString());
        LinearLayout voiceRow = row(voice, voice == null ? context.getString(R.string.nl_settings_none) : voice.label, R.drawable.nl_mic);
        voiceRow.setOnClickListener(v -> pick(R.string.nl_settings_pick_voice, true, choice -> {
            prefs.setVoiceApp(choice == null ? null : choice.component);
            rebuild();
        }));
        content.addView(voiceRow);
        TextView voiceHint = Ui.text(context,context.getString(R.string.nl_settings_voice_hint),13,false,R.color.nl_text_muted);
        content.addView(voiceHint);

        section(R.string.nl_settings_phone_app);
        var phoneComponent = prefs.phoneApp();
        AppEntry phoneApp = AppCatalog.find(apps.get(), phoneComponent == null ? null : phoneComponent.flattenToString());
        LinearLayout phoneRow = row(phoneApp, phoneApp == null ? context.getString(R.string.nl_settings_none) : phoneApp.label, R.drawable.nl_phone);
        phoneRow.setOnClickListener(v -> pick(R.string.nl_settings_pick_phone, true, choice -> {
            prefs.setPhoneApp(choice == null ? null : choice.component);
            rebuild();
        }));
        content.addView(phoneRow);
        content.addView(Ui.text(context,context.getString(R.string.nl_settings_phone_app_hint),13,false,R.color.nl_text_muted));

        section(R.string.nl_settings_favorites);
        TextView hint = Ui.text(context, context.getString(R.string.nl_settings_favorites_hint, Favorites.MAX), 14, false, R.color.nl_text_muted);
        hint.setMaxLines(3);
        hint.setPadding(0, 0, 0, Ui.dp(context, 8));
        content.addView(hint);
        Favorites favorites = prefs.favorites();
        List<String> ordered = favorites.items();
        for (int i = 0; i < ordered.size(); i++) {
            String key = ordered.get(i);
            AppEntry app = AppCatalog.find(apps.get(), key);
            if (app != null) content.addView(favoriteRow(app, i > 0, i + 1 < ordered.size()));
        }
        if (!favorites.isFull()) {
            TextView add = Ui.pill(context, context.getString(R.string.nl_settings_add_favorite));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.topMargin = Ui.dp(context, 8);
            add.setOnClickListener(v -> pick(R.string.nl_settings_add_favorite, false, choice -> {
                Favorites current = prefs.favorites();
                if (choice != null && current.add(choice.key)) prefs.setFavorites(current);
                rebuild();
            }));
            content.addView(add, params);
        }

        if (phoneMode) {
            // The phone screen is outside the projected view, so editing needs no parked statement here.
            section(R.string.nl_widget_edit_phone_section);
            TextView editWidgets = Ui.pill(context, context.getString(R.string.nl_widget_edit));
            editWidgets.setOnClickListener(v -> WidgetEditor.open(context, prefs.widgetLayout(), prefs.homeWidthDp(),
                    prefs::setWidgetLayout, this::phonePreview));
            content.addView(editWidgets, new LinearLayout.LayoutParams(-2, -2));
            TextView preset = Ui.pill(context, context.getString(R.string.nl_widget_preset,
                    context.getString(WidgetEditor.presetLabel(prefs.widgetPresets().active()))));
            preset.setOnClickListener(v -> WidgetEditor.choosePreset(context, prefs, this::rebuild));
            LinearLayout.LayoutParams presetParams = new LinearLayout.LayoutParams(-2, -2);
            presetParams.topMargin = Ui.dp(context, 8);
            content.addView(preset, presetParams);

            var flow = hooks.nativeWidgets();
            if (flow != null && flow.available()) {
                section(R.string.nl_native_widget_section);
                TextView scope = Ui.text(context, context.getString(R.string.nl_native_widget_scope), 13, false, R.color.nl_text_muted);
                content.addView(scope, new LinearLayout.LayoutParams(-1, -2));
                List<String> hosted = flow.hostedLabels();
                for (int i = 0; i < hosted.size(); i++) {
                    final int index = i;
                    TextView row = Ui.pill(context, context.getString(R.string.nl_native_widget_remove, hosted.get(i)));
                    row.setOnClickListener(v -> flow.remove(index));
                    LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
                    rp.topMargin = Ui.dp(context, 8);
                    content.addView(row, rp);
                }
                TextView add = Ui.pill(context, context.getString(R.string.nl_native_widget_add));
                add.setOnClickListener(v -> flow.choose());
                LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-2, -2);
                ap.topMargin = Ui.dp(context, 8);
                content.addView(add, ap);
            }
        }

        Runnable phone = hooks.phoneScreen();
        if (phone != null) {
            section(R.string.nl_settings_phone_screen);
            TextView toggle = Ui.pill(context, context.getString(R.string.nl_settings_phone_toggle));
            toggle.setOnClickListener(v -> phone.run());
            content.addView(toggle, new LinearLayout.LayoutParams(-2, -2));
        }

        section(R.string.nl_settings_about);
        TextView about = Ui.text(context, context.getString(R.string.nl_settings_about_text), 14, false, R.color.nl_text_muted);
        LinearLayout aboutCard = group();
        aboutCard.addView(about, new LinearLayout.LayoutParams(-1, -2));
        if (previousScroll > 0) post(() -> scrollTo(0, previousScroll));
    }

    /**
     * Phone editor preview from sources the phone has: time, chosen apps and favorites.
     * Weather, music and connection exist only while the car screen runs, so they show none.
     */
    private String phonePreview(com.newera.launcher.core.WidgetLayout.Kind kind) {
        return switch (kind) {
            case CLOCK -> {
                var value = com.newera.launcher.core.ClockText.format(java.time.Instant.now(),
                        java.time.ZoneId.systemDefault(), prefs.clock24h());
                yield com.newera.launcher.core.WidgetPreviewText.join(value.time(), value.date());
            }
            case NAVIGATION -> appLabel(prefs.navigationApp());
            case VOICE -> appLabel(prefs.voiceApp());
            case PHONE -> appLabel(prefs.phoneApp());
            case FAVORITES -> {
                List<String> labels = new java.util.ArrayList<>();
                for (String key : prefs.favorites().items()) {
                    for (AppEntry app : apps.get()) if (app.key.equals(key)) { labels.add(app.label); break; }
                }
                yield com.newera.launcher.core.WidgetPreviewText.favorites(labels, 2);
            }
            default -> null;
        };
    }

    private String appLabel(android.content.ComponentName component) {
        if (component == null) return null;
        for (AppEntry app : apps.get()) if (app.component.equals(component)) return com.newera.launcher.core.WidgetPreviewText.clip(app.label);
        return null;
    }

    private void section(int label) {
        TextView view = Ui.text(getContext(), getContext().getString(label), 12, true, R.color.nl_accent);
        view.setLetterSpacing(0.08f);
        view.setPadding(0, Ui.dp(getContext(), 24), 0, Ui.dp(getContext(), 8));
        view.setAccessibilityHeading(true);
        sections.put(label, view);
        content.addView(view);
    }

    private static String themeLabel(Context context, com.newera.launcher.core.Palette palette) {
        return context.getString(palette == com.newera.launcher.core.Palette.NIGHT ? R.string.nl_theme_night : R.string.nl_theme_dark);
    }

    /** a fixed choice of palettes. The car screen redraws through the preference listener. */
    private void chooseTheme(Context context) {
        var all = com.newera.launcher.core.Palette.ALL;
        String[] labels = new String[all.length];
        int checked = 0;
        for (int i = 0; i < all.length; i++) {
            labels[i] = themeLabel(context, all[i]);
            if (all[i] == prefs.palette()) checked = i;
        }
        new android.app.AlertDialog.Builder(context).setTitle(R.string.nl_settings_theme_title)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    if (all[which] == prefs.palette()) return;
                    prefs.setPalette(all[which]);
                    if (phoneMode && context instanceof android.app.Activity activity) activity.recreate();
                })
                .setNegativeButton(R.string.nl_action_cancel, null).show();
    }

    private boolean checklistShown() {
        return com.newera.launcher.core.SetupChecklist.show(phoneMode, prefs.setupHidden());
    }

    private final java.util.Map<Integer, View> sections = new java.util.HashMap<>();

    /** first-run checklist: status of existing settings; a tap jumps to that setting. */
    private void setupChecklist(Context context) {
        var p = prefs;
        var items = com.newera.launcher.core.SetupChecklist.items(p.navigationApp() != null, p.favorites().size(),
                p.voiceApp() != null, p.phoneApp() != null, p.weather());
        section(R.string.nl_setup_title);
        LinearLayout card = group();
        int remaining = com.newera.launcher.core.SetupChecklist.remaining(items);
        card.addView(Ui.text(context, remaining == 0 ? context.getString(R.string.nl_setup_ready)
                : context.getResources().getQuantityString(R.plurals.nl_setup_remaining, remaining, remaining),
                14, false, R.color.nl_text_muted));
        for (var item : items) {
            final int label, target;
            switch (item.step()) {
                case NAVIGATION -> { label = R.string.nl_setup_navigation; target = R.string.nl_settings_navigation_app; }
                case FAVORITES -> { label = R.string.nl_setup_favorites; target = R.string.nl_settings_favorites; }
                case VOICE -> { label = R.string.nl_setup_voice; target = R.string.nl_settings_voice_app; }
                case PHONE -> { label = R.string.nl_setup_phone; target = R.string.nl_settings_phone_app; }
                default -> { label = R.string.nl_setup_weather; target = R.string.nl_settings_connection_group; }
            }
            String mark = switch (item.status()) {
                case DONE -> context.getString(R.string.nl_setup_done);
                case OPEN -> context.getString(item.optional() ? R.string.nl_setup_optional : R.string.nl_setup_todo);
            };
            TextView row = Ui.text(context, context.getString(R.string.nl_setup_item, context.getString(label), mark),
                    15, false, item.status() == com.newera.launcher.core.SetupChecklist.Status.DONE ? R.color.nl_text_muted : R.color.nl_text);
            row.setMinHeight(Ui.dp(context, Ui.MIN_TOUCH_DP));
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.pressable(context, 0, Ui.dp(context, 10)));
            Ui.asButton(row, context.getString(R.string.nl_setup_go));
            // Jump without animation: no scroll motion is added.
            row.setOnClickListener(v -> { View header = sections.get(target); if (header != null) scrollTo(0, header.getTop()); });
            card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        TextView hide = Ui.pill(context, context.getString(remaining == 0 ? R.string.nl_setup_finish : R.string.nl_setup_skip));
        hide.setOnClickListener(v -> { prefs.setSetupHidden(true); rebuild(); });
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-2, -2);
        hp.topMargin = Ui.dp(context, 8);
        card.addView(hide, hp);
    }

    private LinearLayout group() {
        Context context = getContext();
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.glass(context, 18));
        int pad = Ui.dp(context, 14);
        card.setPadding(pad, pad, pad, pad);
        content.addView(card, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    private Switch toggle(LinearLayout parent, int label, boolean value, Consumer<Boolean> save) {
        Switch view = new Switch(getContext());
        view.setText(label);
        view.setTextSize(16);
        view.setMinHeight(Ui.dp(getContext(), 48));
        view.setSwitchPadding(Ui.dp(getContext(), 12));
        view.setTextColor(Ui.color(getContext(), R.color.nl_text));
        view.setChecked(value);
        int v = Ui.dp(getContext(), 8);
        view.setPadding(0, v, 0, v);
        view.setOnCheckedChangeListener((button, checked) -> save.accept(checked));
        parent.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return view;
    }

    private LinearLayout row(AppEntry app, String text) { return row(app, text, R.drawable.nl_map); }

    private LinearLayout row(AppEntry app, String text, int unset) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(context, 12);
        row.setPadding(pad, pad, pad, pad);
        row.setBackground(Ui.glassPressable(context, 16));
        ImageView icon = new ImageView(context);
        int size = Ui.dp(context, 36);
        if (app != null) icons.into(icon, app.component);
        else icon.setImageResource(unset);
        row.addView(icon, new LinearLayout.LayoutParams(size, size));
        TextView label = Ui.text(context, text, 17, false, R.color.nl_text);
        label.setMaxLines(2);
        label.setPadding(Ui.dp(context, 14), 0, 0, 0);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = Ui.dp(context, 6);
        row.setLayoutParams(params);
        return row;
    }

    private View favoriteRow(AppEntry app, boolean canMoveUp, boolean canMoveDown) {
        LinearLayout row = row(app, app.label);
        ImageButton up = small(R.drawable.nl_up, R.string.nl_settings_move_up, () -> change(f -> f.move(app.key, -1)));
        ImageButton down = small(R.drawable.nl_down, R.string.nl_settings_move_down, () -> change(f -> f.move(app.key, 1)));
        up.setEnabled(canMoveUp);
        down.setEnabled(canMoveDown);
        up.setAlpha(canMoveUp ? 1f : .35f);
        down.setAlpha(canMoveDown ? 1f : .35f);
        row.addView(up);
        row.addView(down);
        row.addView(small(R.drawable.nl_close, R.string.nl_settings_remove, () -> change(f -> f.remove(app.key))));
        return row;
    }

    private interface Edit { boolean apply(Favorites favorites); }

    private void change(Edit edit) {
        Favorites favorites = prefs.favorites();
        if (edit.apply(favorites)) prefs.setFavorites(favorites);
        rebuild();
    }

    private ImageButton small(int icon, int label, Runnable action) {
        ImageButton button = Ui.iconButton(getContext(), icon, label);
        button.setOnClickListener(v -> action.run());
        int size = Ui.dp(getContext(), 48);
        button.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return button;
    }

    /** Simple app chooser. allowNone adds a "None" entry first. */
    private void pick(int title, boolean allowNone, Consumer<AppEntry> chosen) {
        List<AppEntry> list = new ArrayList<>(apps.get());
        List<String> names = new ArrayList<>();
        if (allowNone) names.add(getContext().getString(R.string.nl_settings_none));
        for (AppEntry app : list) names.add(app.label);
        new AlertDialog.Builder(getContext(), android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(title)
                .setItems(names.toArray(new CharSequence[0]), (dialog, which) -> {
                    int index = allowNone ? which - 1 : which;
                    chosen.accept(index < 0 ? null : list.get(index));
                })
                .setNegativeButton(R.string.nl_action_cancel, null)
                .show();
    }
}
