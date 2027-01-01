package com.newera.launcher.settings;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import com.newera.launcher.core.CardGrid;
import com.newera.launcher.core.HomeCards;
import com.newera.launcher.ui.HomePage;

import java.util.ArrayList;
import java.util.List;

/** All user settings. Shared by the head-unit launcher and the phone settings screen. */
public final class Prefs {
    private static final String FILE = "launcher";
    private static final String CLOCK_24H = "clock_24h", NAVIGATION = "navigation_app",
            PHONE = "phone_app", CARDS = "home_cards", FIRST = "first_cards", GAPS = "home_gaps";
    /** Up to 0.0.42: the apps of the dock, which are the cards of Home now. */
    private static final String FAVORITES = "favorites";
    private static final int OLD_WIDGET_HOST = 0x0db10;

    private final SharedPreferences prefs;
    private final Context context;

    public Prefs(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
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

    public com.newera.launcher.core.Palette palette() { return com.newera.launcher.core.Palette.of(prefs.getString("theme", null)); }
    public void setPalette(com.newera.launcher.core.Palette value) { prefs.edit().putString("theme", value.id()).apply(); }

    public boolean reduceMotion() { return prefs.getBoolean("reduce_motion", com.newera.launcher.core.MotionPolicy.DEFAULT_REDUCED); }
    public void setReduceMotion(boolean value) { prefs.edit().putBoolean("reduce_motion", value).apply(); }

    public boolean clock24h() { return prefs.getBoolean(CLOCK_24H, false); }
    public void setClock24h(boolean value) { prefs.edit().putBoolean(CLOCK_24H, value).apply(); }

    // ---------------------------------------------------------------- the nine cards of Home

    public ComponentName navigationApp() { return component(NAVIGATION); }
    public ComponentName phoneApp() { return component(PHONE); }

    private ComponentName component(String key) {
        String value = prefs.getString(key, null);
        return value == null ? null : ComponentName.unflattenFromString(value);
    }

    /** An empty card is a choice too, and is kept. */
    public boolean navigationChosen() { return prefs.contains(NAVIGATION); }
    public boolean phoneChosen() { return prefs.contains(PHONE); }

    /** The app of a card, counted as on {@link HomePage}: at first the map, the phone, then the seven of the user. */
    public String card(int card) {
        if (card >= HomePage.FIRST_FREE) return cards().get(card - HomePage.FIRST_FREE);
        ComponentName app = card == HomePage.MAP ? navigationApp() : phoneApp();
        return app == null ? null : app.flattenToString();
    }

    /** Null empties the card. An app that stands on another card moves here. */
    public void setCard(int card, String app) {
        HomeCards cards = cards();
        SharedPreferences.Editor edit = prefs.edit();
        for (int other = HomePage.MAP; other <= HomePage.PHONE; other++)
            if (other != card && app != null && app.equals(card(other))) edit.putString(role(other), "");
        if (card >= HomePage.FIRST_FREE) cards.set(card - HomePage.FIRST_FREE, app);
        else {
            for (int free = 0; free < HomeCards.SIZE; free++) if (app != null && app.equals(cards.get(free))) cards.set(free, null);
            edit.putString(role(card), app == null ? "" : app);
        }
        edit.putString(CARDS, cards.encode()).apply();
    }

    private com.newera.launcher.core.HomeOrder home() {
        List<String> places = new ArrayList<>();
        for (int place = 0; place < CardGrid.CARDS; place++) places.add(card(CardGrid.at(place)));
        return new com.newera.launcher.core.HomeOrder(places);
    }

    /** @param wanted a free place between two apps is there because the person wants it */
    private void store(com.newera.launcher.core.HomeOrder home, boolean wanted) {
        if (!wanted) home.closeGaps();
        HomeCards cards = new HomeCards();
        SharedPreferences.Editor edit = prefs.edit().putBoolean(GAPS, wanted && home.gaps());
        for (int place = 0; place < CardGrid.CARDS; place++) {
            int card = CardGrid.at(place);
            String app = home.at(place);
            if (card >= HomePage.FIRST_FREE) cards.set(card - HomePage.FIRST_FREE, app);
            else if (!java.util.Objects.equals(app, card(card))) edit.putString(role(card), app == null ? "" : app);
        }
        edit.putString(CARDS, cards.encode()).apply();
    }

    private boolean gapsWanted() { return prefs.getBoolean(GAPS, false); }

    /** The driver has put the app there with their own hand, so it stays there, also beside a free place. */
    public void dropOnHome(String app, int card) {
        var home = home();
        home.drop(app, CardGrid.place(card));
        store(home, true);
    }

    /** On the first free place. False if there is none. */
    public boolean addToHome(String app) {
        var home = home();
        if (!home.add(app)) return false;
        store(home, gapsWanted());
        return true;
    }

    /** This app, or null for none, instead of what stands there. */
    public void chooseForHome(String app, int card) {
        var home = home();
        int place = CardGrid.place(card);
        boolean wasFree = home.at(place) == null;
        home.set(place, app);
        store(home, gapsWanted() || app != null && wasFree && home.gaps());
    }

    public void takeFromHome(String app) {
        var home = home();
        home.remove(app);
        store(home, gapsWanted());
    }

    /** Nobody has asked for the free places between the apps: they come from an earlier version, or an app is gone. */
    public void closeGaps() {
        if (!gapsWanted() && home().gaps()) store(home(), false);
    }

    /** True once, on a phone that never had the launcher: then a few apps of the phone get a card. */
    boolean takeFirstChoice() {
        if (!prefs.contains(FIRST)) return false;
        prefs.edit().remove(FIRST).apply();
        return true;
    }

    private static String role(int card) { return card == HomePage.MAP ? NAVIGATION : PHONE; }

    private HomeCards cards() {
        String stored = prefs.getString(CARDS, null);
        if (stored != null) return HomeCards.decode(stored);
        // The first start after 0.0.42: the apps that stood in the dock are not lost.
        List<String> taken = new ArrayList<>();
        for (int card = HomePage.MAP; card <= HomePage.PHONE; card++) if (card(card) != null) taken.add(card(card));
        return HomeCards.of(List.of(prefs.getString(FAVORITES, "").split("\n")), taken);
    }

    /** Removes what earlier versions stored for parts that are gone: music, weather, widgets, the list of opened apps. */
    public void tidy() {
        // Up to 0.0.54: connecting opened the map, or the last pair of apps.
        if (prefs.contains("auto_map") || prefs.contains("resume_first")) prefs.edit().remove("auto_map").remove("resume_first")
                .remove("resume_second").remove("resume_ratio").remove("resume_observed_at").apply();
        if (prefs.contains(CARDS)) return;
        SharedPreferences.Editor edit = prefs.edit().putString(CARDS, cards().encode());
        if (!prefs.contains(FAVORITES) && !navigationChosen() && !phoneChosen()) edit.putBoolean(FIRST, true);
        for (String old : new String[]{FAVORITES, "music_visible", "music_right", "voice_app", "weather", "weather_place",
                "home_widget_layout", "home_widget_presets", "home_width_dp", "native_widgets"}) edit.remove(old);
        edit.apply();
        context.deleteSharedPreferences("launcher_usage");
        // Android keeps the widgets of a host until the host gives them back.
        try { new android.appwidget.AppWidgetHost(context, OLD_WIDGET_HOST).deleteHost(); } catch (RuntimeException unavailable) { }
    }

    // ---------------------------------------------------------------- window layouts

    public int splitRatio() {
        return Math.max(250, Math.min(750, prefs.getInt("split_ratio", 500)));
    }
    public void setSplitRatio(int ratio) { prefs.edit().putInt("split_ratio", Math.max(250, Math.min(750, ratio))).apply(); }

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
}
