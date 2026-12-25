package com.newera.launcher.settings;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import com.newera.launcher.core.Favorites;

/** All user settings. Shared by the head-unit launcher and the phone settings screen. */
public final class Prefs {
    private static final String FILE = "launcher";
    /** Its own file, because it goes neither into a backup nor to another phone (data_extraction_rules.xml). */
    private static final String USAGE_FILE = "launcher_usage";
    private static final String MUSIC_VISIBLE = "music_visible", MUSIC_RIGHT = "music_right",
            CLOCK_24H = "clock_24h", AUTO_MAP = "auto_map", NAVIGATION = "navigation_app",
            FAVORITES = "favorites", WEATHER = "weather";

    private final SharedPreferences prefs, usage;
    private final Context context;

    public Prefs(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        this.usage = this.context.getSharedPreferences(USAGE_FILE, Context.MODE_PRIVATE);
    }

    public SharedPreferences raw() { return prefs; }

    /** -1 preserves the legacy bottom layout; 0–3 are confirmed edge workspace preferences. */
    public int dockEdge() {
        int value = prefs.getInt("dock_edge", -1);
        return value >= 0 && value <= 3 ? value : -1;
    }
    public void setDockEdge(int edge) {
        if (edge >= -1 && edge <= 3) prefs.edit().putInt("dock_edge",edge).apply();
    }

    public boolean musicVisible() { return prefs.getBoolean(MUSIC_VISIBLE, false); }
    public void setMusicVisible(boolean value) { prefs.edit().putBoolean(MUSIC_VISIBLE, value).apply(); }

    public boolean musicOnRight() { return prefs.getBoolean(MUSIC_RIGHT, false); }
    public void setMusicOnRight(boolean value) { prefs.edit().putBoolean(MUSIC_RIGHT, value).apply(); }

    public com.newera.launcher.core.Palette palette() { return com.newera.launcher.core.Palette.of(prefs.getString("theme", null)); }
    public void setPalette(com.newera.launcher.core.Palette value) { prefs.edit().putString("theme", value.id()).apply(); }

    public boolean reduceMotion() { return prefs.getBoolean("reduce_motion", com.newera.launcher.core.MotionPolicy.DEFAULT_REDUCED); }
    public void setReduceMotion(boolean value) { prefs.edit().putBoolean("reduce_motion", value).apply(); }

    public boolean clock24h() { return prefs.getBoolean(CLOCK_24H, false); }
    public void setClock24h(boolean value) { prefs.edit().putBoolean(CLOCK_24H, value).apply(); }

    public boolean autoMap() { return prefs.getBoolean(AUTO_MAP, true); }
    public void setAutoMap(boolean value) { prefs.edit().putBoolean(AUTO_MAP, value).apply(); }

    public boolean weather() { return prefs.getBoolean(WEATHER, false); }
    public void setWeather(boolean value) { prefs.edit().putBoolean(WEATHER, value).apply(); }

    public com.newera.launcher.core.WeatherPlace weatherPlace() {
        return com.newera.launcher.core.WeatherPlace.decode(prefs.getString("weather_place", null));
    }
    public void setWeatherPlace(com.newera.launcher.core.WeatherPlace place) {
        prefs.edit().putString("weather_place", place.encode()).apply();
    }

    public ComponentName navigationApp() {
        String value = prefs.getString(NAVIGATION, null);
        return value == null ? null : ComponentName.unflattenFromString(value);
    }

    public void setNavigationApp(ComponentName value) {
        prefs.edit().putString(NAVIGATION, value == null ? "" : value.flattenToString()).apply();
    }
    /** "None" is a choice too. */
    public boolean navigationChosen() { return prefs.contains(NAVIGATION); }
    public boolean phoneChosen() { return prefs.contains("phone_app"); }

    public ComponentName voiceApp() {
        String value = prefs.getString("voice_app", null);
        return value == null ? null : ComponentName.unflattenFromString(value);
    }

    public void setVoiceApp(ComponentName value) {
        if (value == null) prefs.edit().remove("voice_app").apply();
        else prefs.edit().putString("voice_app", value.flattenToString()).apply();
    }

    public ComponentName phoneApp() {
        String value = prefs.getString("phone_app", null);
        return value == null ? null : ComponentName.unflattenFromString(value);
    }

    public void setPhoneApp(ComponentName value) {
        prefs.edit().putString("phone_app", value == null ? "" : value.flattenToString()).apply();
    }

    public int splitRatio() {
        return Math.max(250, Math.min(750, prefs.getInt("split_ratio", 500)));
    }
    public void setSplitRatio(int ratio) { prefs.edit().putInt("split_ratio", Math.max(250, Math.min(750, ratio))).apply(); }

    public void saveObservedSplit(ComponentName first, ComponentName second, int ratio, long observedAt) {
        if (first == null || second == null || !com.newera.launcher.core.SplitResumePolicy.eligible(
                observedAt,observedAt,ratio,first.getPackageName(),second.getPackageName())) return;
        prefs.edit().putString("resume_first", first.flattenToString()).putString("resume_second", second.flattenToString())
                .putInt("resume_ratio", ratio).putLong("resume_observed_at", observedAt).apply();
    }
    public ComponentName resumeFirst() { return resumeComponent("resume_first"); }
    public ComponentName resumeSecond() { return resumeComponent("resume_second"); }
    private ComponentName resumeComponent(String key) {
        String value = prefs.getString(key, null);
        return value == null ? null : ComponentName.unflattenFromString(value);
    }
    public int resumeRatio() { return prefs.getInt("resume_ratio", 500); }
    public long resumeObservedAt() { return prefs.getLong("resume_observed_at", 0L); }
    public void clearSplitResume() {
        prefs.edit().remove("resume_first").remove("resume_second").remove("resume_ratio").remove("resume_observed_at").apply();
    }

    public com.newera.launcher.core.WidgetLayout widgetLayout() {
        return com.newera.launcher.core.WidgetLayout.decode(prefs.getString("home_widget_layout",null));
    }
    public void setWidgetLayout(com.newera.launcher.core.WidgetLayout layout) {
        // The active preset keeps the same layout, written together with it.
        com.newera.launcher.core.WidgetPresets presets = widgetPresets();
        presets.saveActive(layout);
        prefs.edit().putString("home_widget_layout",layout.encode()).putString("home_widget_presets",presets.encode()).apply();
    }

    public com.newera.launcher.core.WidgetPresets widgetPresets() {
        return com.newera.launcher.core.WidgetPresets.decode(prefs.getString("home_widget_presets",null));
    }

    /** Switches the named layout; the current layout is kept for the preset being left. */
    public void switchWidgetPreset(com.newera.launcher.core.WidgetPresets.Preset target) {
        com.newera.launcher.core.WidgetPresets presets = widgetPresets();
        if (presets.active() == target && presets.has(target)) return;
        com.newera.launcher.core.WidgetLayout next = presets.switchTo(target, widgetLayout());
        prefs.edit().putString("home_widget_layout",next.encode()).putString("home_widget_presets",presets.encode()).apply();
    }

    public com.newera.launcher.core.SavedPairs savedPairs() {
        return com.newera.launcher.core.SavedPairs.decode(prefs.getString("saved_split_pairs", null));
    }
    public void setSavedPairs(com.newera.launcher.core.SavedPairs pairs) {
        prefs.edit().putString("saved_split_pairs", pairs.encode()).apply();
    }

    public com.newera.launcher.core.SavedWorkspaces savedWorkspaces() {
        return com.newera.launcher.core.SavedWorkspaces.decode(prefs.getString("saved_workspaces", null));
    }
    public void setSavedWorkspaces(com.newera.launcher.core.SavedWorkspaces workspaces) {
        prefs.edit().putString("saved_workspaces", workspaces.encode()).apply();
    }

    /** Last measured car-screen home width in dp, for the phone editor preview. */
    public int homeWidthDp() { return Math.max(1, Math.min(4096, prefs.getInt("home_width_dp", 720))); }
    public void setHomeWidthDp(int dp) { prefs.edit().putInt("home_width_dp", Math.max(1, Math.min(4096, dp))).apply(); }

    public com.newera.launcher.core.NativeWidgets nativeWidgets() {
        return com.newera.launcher.core.NativeWidgets.decode(prefs.getString("native_widgets", null));
    }
    public void setNativeWidgets(com.newera.launcher.core.NativeWidgets widgets) {
        prefs.edit().putString("native_widgets", widgets.encode()).apply();
    }

    /** Apps opened from the launcher, the latest first. Kept on the phone for the apps card of Home. */
    public java.util.List<String> recentApps() {
        String stored = usage.getString("recent_apps", "");
        return stored.isEmpty() ? java.util.List.of() : java.util.List.of(stored.split("\n"));
    }
    public void rememberOpened(ComponentName app) {
        usage.edit().putString("recent_apps", String.join("\n",
                com.newera.launcher.core.HomeApps.opened(recentApps(), app.flattenToString()))).apply();
    }

    public Favorites favorites() { return Favorites.decode(prefs.getString(FAVORITES, "")); }
    public void setFavorites(Favorites favorites) { prefs.edit().putString(FAVORITES, favorites.encode()).apply(); }
}
