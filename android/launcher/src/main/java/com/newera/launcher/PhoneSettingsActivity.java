package com.newera.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;

import com.newera.launcher.apps.AppCatalog;
import com.newera.launcher.apps.AppEntry;
import com.newera.launcher.apps.IconCache;
import com.newera.launcher.core.WeatherPlace;
import com.newera.launcher.settings.Prefs;
import com.newera.launcher.settings.Weather;
import com.newera.launcher.ui.SettingsPanel;
import com.newera.launcher.ui.Ui;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Phone-side settings. The same values drive the car screen through shared preferences. */
public final class PhoneSettingsActivity extends Activity {
    private final ExecutorService background = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private IconCache icons;
    private SettingsPanel panel;
    private List<AppEntry> apps = new ArrayList<>();
    private Prefs prefs;
    private com.newera.launcher.settings.NativeWidgetFlow nativeWidgetFlow;

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (nativeWidgetFlow != null) nativeWidgetFlow.onActivityResult(requestCode, resultCode);
    }

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(com.newera.launcher.ui.EnglishUi.wrap(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        icons = new IconCache(this);
        prefs = new Prefs(this);
        Ui.setPalette(prefs.palette());
        Ui.applyWindow(getWindow());
        nativeWidgetFlow = new com.newera.launcher.settings.NativeWidgetFlow(this, prefs, () -> { if (panel != null) panel.rebuild(); });

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.color(this, R.color.nl_bg));
        root.setFitsSystemWindows(true);
        panel = new SettingsPanel(this, prefs, icons, () -> apps, new SettingsPanel.Hooks() {
            @Override public Runnable phoneScreen() { return null; }
            @Override public void changeWeatherPlace(Runnable changed) { chooseWeatherPlace(ok -> { if (ok) changed.run(); }); }
            @Override public com.newera.launcher.settings.NativeWidgetFlow nativeWidgets() { return nativeWidgetFlow; }
            @Override public void weatherEnabled(Consumer<Boolean> granted) {
                if (prefs.weatherPlace() != null) granted.accept(true);
                else chooseWeatherPlace(granted);
            }
        }, true);
        root.addView(panel, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        background.execute(() -> {
            List<AppEntry> loaded = AppCatalog.load(this);
            main.post(() -> {
                if (isDestroyed()) return;
                apps = loaded;
                com.newera.launcher.settings.FirstChoices.apply(this, prefs, loaded);
                panel.rebuild();
            });
        });
    }

    /** Asks for a town, looks it up and lets the user tell towns with the same name apart. */
    private void chooseWeatherPlace(Consumer<Boolean> done) {
        android.widget.EditText town = new android.widget.EditText(this);
        town.setHint(R.string.nl_weather_town_hint);
        town.setSingleLine();
        town.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        new android.app.AlertDialog.Builder(this).setTitle(R.string.nl_weather_town).setView(town)
                .setMessage(R.string.nl_weather_town_note)
                .setPositiveButton(R.string.nl_action_search, (dialog, which) -> {
                    String name = town.getText().toString().trim();
                    if (name.isEmpty()) { done.accept(false); return; }
                    background.execute(() -> {
                        List<WeatherPlace> found = Weather.search(name);
                        main.post(() -> { if (!isDestroyed() && !isFinishing()) offerWeatherPlaces(found, done); });
                    });
                })
                .setNegativeButton(R.string.nl_action_cancel, (dialog, which) -> done.accept(false))
                .setOnCancelListener(dialog -> done.accept(false)).show();
    }

    private void offerWeatherPlaces(List<WeatherPlace> found, Consumer<Boolean> done) {
        if (found == null || found.isEmpty()) {
            android.widget.Toast.makeText(this, found == null ? R.string.nl_weather_offline : R.string.nl_weather_not_found,
                    android.widget.Toast.LENGTH_LONG).show();
            done.accept(false);
            return;
        }
        String[] names = found.stream().map(WeatherPlace::name).toArray(String[]::new);
        new android.app.AlertDialog.Builder(this).setTitle(R.string.nl_weather_town)
                .setItems(names, (dialog, which) -> { prefs.setWeatherPlace(found.get(which)); done.accept(true); })
                .setNegativeButton(R.string.nl_action_cancel, (dialog, which) -> done.accept(false))
                .setOnCancelListener(dialog -> done.accept(false)).show();
    }

    @Override protected void onStart() {
        super.onStart();
        icons.foreground(true);
    }

    @Override protected void onStop() {
        icons.foreground(false);
        super.onStop();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (icons != null) icons.trimMemory(level);
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        background.shutdownNow();
        icons.shutdown();
        super.onDestroy();
    }
}
