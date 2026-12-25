package com.newera.launcher.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/**
 * The apps opened on the car screen since it was connected, for the bar. They stand in the order in
 * which they were opened and keep their place, whichever of them is in front.
 */
public final class OpenApps {
    /** More would not fit beside the clock on most screens. The one not used for the longest time leaves. */
    public static final int MAX = 8;

    private final List<String> places = new ArrayList<>(), used = new ArrayList<>();

    public List<String> items() { return Collections.unmodifiableList(places); }

    public void opened(String app) {
        if (!AppKey.valid(app)) return;
        used.remove(app);
        used.add(app);
        if (places.contains(app)) return;
        places.add(app);
        if (places.size() > MAX) closed(used.get(0));
    }

    /** Also when the user takes it off the bar. */
    public boolean closed(String app) {
        used.remove(app);
        return places.remove(app);
    }

    public boolean removeIf(Predicate<String> gone) {
        used.removeIf(gone);
        return places.removeIf(gone);
    }

    /** A new connection starts with an empty screen. */
    public void clear() {
        places.clear();
        used.clear();
    }
}
