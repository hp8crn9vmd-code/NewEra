package com.newera.launcher.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What stands on the places of Home, in reading order. As on Android's own home screen the driver puts an app where they
 * want it, also beside free places. As long as they have not done that, there is no free place between two apps.
 */
public final class HomeOrder {
    private final String[] places;

    /** @param places an app for each place, null for a free one */
    public HomeOrder(List<String> places) { this.places = places.toArray(new String[0]); }

    public String at(int place) { return places[place]; }
    public int of(String app) { return app == null ? -1 : Arrays.asList(places).indexOf(app); }
    /** -1 if each place has an app. */
    public int firstFree() { return Arrays.asList(places).indexOf(null); }

    /** True if a free place stands before an app. */
    public boolean gaps() {
        int free = firstFree();
        if (free >= 0) for (int place = free; place < places.length; place++) if (places[place] != null) return true;
        return false;
    }

    /**
     * The driver lets go of an app over a place. An app of Home changes places with what stands there. One that comes
     * from the list of apps sends it to the first free place, and only replaces it if there is none.
     */
    public void drop(String app, int place) {
        int from = of(app);
        if (from == place) return;
        String before = places[place];
        places[place] = app;
        if (from >= 0) places[from] = before;
        else if (before != null && firstFree() >= 0) places[firstFree()] = before;
    }

    /** An app, or null for none, instead of whatever stands there. */
    public void set(int place, String app) {
        remove(app);
        places[place] = app;
    }

    /** False if there is no free place. */
    public boolean add(String app) {
        if (of(app) >= 0) return true;
        int free = firstFree();
        if (free >= 0) places[free] = app;
        return free >= 0;
    }

    public void remove(String app) {
        int place = of(app);
        if (place >= 0) places[place] = null;
    }

    /** All apps move up, and keep their order. */
    public void closeGaps() {
        List<String> apps = new ArrayList<>();
        for (String app : places) if (app != null) apps.add(app);
        for (int place = 0; place < places.length; place++) places[place] = place < apps.size() ? apps.get(place) : null;
    }
}
