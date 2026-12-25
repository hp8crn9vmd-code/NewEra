package com.newera.launcher.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Native Android widgets hosted on the home page: a bounded, versioned list of bound
 * widget IDs with their provider component. It holds only what the system bound with the
 * user's consent, never a placeholder. Pure Java.
 *
 * <p>Stored form: {@code v1}, then {@code id\tprovider} per line. Invalid, duplicate or
 * excess lines are dropped.
 */
public final class NativeWidgets {
    public static final int MAX = 4;
    static final String VERSION = "v1";

    public record Entry(int id, String provider) {
        public Entry {
            if (id <= 0 || !Favorites.isComponent(provider)) throw new IllegalArgumentException("Invalid native widget");
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    public List<Entry> entries() { return Collections.unmodifiableList(entries); }
    public boolean isFull() { return entries.size() >= MAX; }

    /** Adds a bound widget; false if invalid, already present or full (the caller then frees the ID). */
    public boolean add(int id, String provider) {
        if (id <= 0 || !Favorites.isComponent(provider) || isFull() || indexOf(id) >= 0) return false;
        entries.add(new Entry(id, provider));
        return true;
    }

    public boolean remove(int id) {
        int index = indexOf(id);
        if (index < 0) return false;
        entries.remove(index);
        return true;
    }

    public String encode() {
        StringBuilder out = new StringBuilder(VERSION);
        for (Entry e : entries) out.append('\n').append(e.id()).append('\t').append(e.provider());
        return out.toString();
    }

    public static NativeWidgets decode(String stored) {
        NativeWidgets widgets = new NativeWidgets();
        if (stored == null || stored.length() > 4096) return widgets;
        String[] lines = stored.split("\n", -1);
        if (!VERSION.equals(lines[0])) return widgets;
        for (int i = 1; i < lines.length; i++) {
            String[] f = lines[i].split("\t", -1);
            if (f.length != 2) continue;
            try { widgets.add(Integer.parseInt(f[0]), f[1]); } catch (NumberFormatException ignored) { }
        }
        return widgets;
    }

    /**
     * Height for a hosted widget: the provider's minimum, bounded so one widget cannot take
     * the whole home page or collapse below a touchable size.
     */
    public static int heightDp(int providerMinHeightDp) {
        return Math.max(72, Math.min(240, providerMinHeightDp));
    }

    private int indexOf(int id) {
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).id() == id) return i;
        return -1;
    }

    @Override public boolean equals(Object o) { return o instanceof NativeWidgets n && n.entries.equals(entries); }
    @Override public int hashCode() { return Objects.hash(entries); }
}
