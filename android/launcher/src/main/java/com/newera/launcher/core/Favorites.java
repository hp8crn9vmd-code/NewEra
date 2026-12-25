package com.newera.launcher.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ordered, duplicate-free list of favorite app components, stored as flattened
 * component strings ("package/class"). Pure Java so it can be unit tested on the JVM.
 */
public final class Favorites {
    public static final int MAX = 6;
    private static final char SEPARATOR = '\n';

    private final List<String> items = new ArrayList<>();

    public static Favorites decode(String stored) {
        Favorites favorites = new Favorites();
        if (stored == null || stored.isEmpty()) return favorites;
        for (String line : stored.split(String.valueOf(SEPARATOR))) {
            String item = line.trim();
            if (isComponent(item) && !favorites.items.contains(item) && favorites.items.size() < MAX)
                favorites.items.add(item);
        }
        return favorites;
    }

    public String encode() {
        return String.join(String.valueOf(SEPARATOR), items);
    }

    public List<String> items() { return Collections.unmodifiableList(items); }
    /** Immutable membership snapshot for repeated UI binding without decoding preferences. */
    public java.util.Set<String> membershipSnapshot() { return java.util.Set.copyOf(items); }
    public int size() { return items.size(); }
    public boolean isFull() { return items.size() >= MAX; }
    public boolean contains(String component) { return items.contains(component); }

    /** Returns false if the component is invalid, already present, or the list is full. */
    public boolean add(String component) {
        if (!isComponent(component) || items.contains(component) || isFull()) return false;
        items.add(component);
        return true;
    }

    public boolean remove(String component) { return items.remove(component); }

    /** Moves an item by delta positions (negative = towards the front). Out-of-range moves are clamped. */
    public boolean move(String component, int delta) {
        int from = items.indexOf(component);
        if (from < 0 || delta == 0) return false;
        int to = (int) Math.max(0L, Math.min(items.size() - 1L, (long) from + delta));
        if (to == from) return false;
        items.add(to, items.remove(from));
        return true;
    }

    /** Drops entries whose app is no longer installed. Returns true if anything changed. */
    public boolean retainInstalled(java.util.Set<String> installed) {
        return items.removeIf(item -> !installed.contains(item));
    }

    /** Accepts "package/class" where both parts are non-empty and contain no whitespace or separators. */
    public static boolean isComponent(String value) {
        if (value == null) return false;
        int slash = value.indexOf('/');
        if (slash <= 0 || slash != value.lastIndexOf('/') || slash == value.length() - 1) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c)) return false;
        }
        return true;
    }
}
