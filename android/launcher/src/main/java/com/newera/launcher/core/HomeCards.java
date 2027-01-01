package com.newera.launcher.core;

import java.util.Arrays;
import java.util.List;

/**
 * The seven cards of Home beside the map and the phone. A card keeps its place: taking one app away does not
 * move the others, so the driver finds them where they were. No app has two cards. Up to 0.0.66 there were four; they
 * are the first four here.
 */
public final class HomeCards {
    public static final int SIZE = CardGrid.CARDS - 2;
    private final String[] apps = new String[SIZE];

    /** One line per card, an empty line for an empty card. Anything unreadable is an empty card. */
    public static HomeCards decode(String stored) {
        HomeCards cards = new HomeCards();
        if (stored == null) return cards;
        String[] lines = stored.split("\n", -1);
        for (int i = 0; i < SIZE && i < lines.length; i++) cards.set(i, lines[i]);
        return cards;
    }

    /** The first apps of a list, without those that have a card already. */
    public static HomeCards of(List<String> list, List<String> elsewhere) {
        HomeCards cards = new HomeCards();
        int next = 0;
        for (String app : list)
            if (next < SIZE && AppKey.valid(app) && !elsewhere.contains(app) && !cards.contains(app)) cards.apps[next++] = app;
        return cards;
    }

    public String encode() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < SIZE; i++) out.append(i == 0 ? "" : "\n").append(apps[i] == null ? "" : apps[i]);
        return out.toString();
    }

    /** Null for an empty card. */
    public String get(int card) { return apps[card]; }

    /** Null empties the card. An app that stands on another card moves here. */
    public void set(int card, String app) {
        String next = AppKey.valid(app) ? app : null;
        for (int i = 0; i < SIZE; i++) if (next != null && next.equals(apps[i])) apps[i] = null;
        apps[card] = next;
    }

    public boolean contains(String app) { return app != null && Arrays.asList(apps).contains(app); }
}
