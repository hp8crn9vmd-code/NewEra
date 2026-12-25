package com.newera.launcher.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Bounded, versioned list of user-saved app pairs (). Each pair names the first and
 * second window component and the first window's share in thousandths (250..750). The most
 * recently confirmed pair comes first. Pure Java so it can be unit tested on the JVM.
 *
 * <p>Stored form: the line {@code v1}, then one line per pair, {@code first\tsecond\tratio}.
 * Unknown versions, malformed lines, same-package pairs, out-of-range ratios and duplicates
 * are dropped instead of failing, so corrupt preferences can never block the split dialog.
 */
public final class SavedPairs {
    public static final int MAX = 8;
    public static final int MIN_RATIO = 250, MAX_RATIO = 750;
    static final String VERSION = "v1";

    public static final class Pair {
        public final String first, second;
        public final int ratio;
        private Pair(String first, String second, int ratio) {
            this.first = first;
            this.second = second;
            this.ratio = ratio;
        }
        public boolean sameApps(String first, String second) {
            return this.first.equals(first) && this.second.equals(second);
        }
        @Override public boolean equals(Object o) {
            return o instanceof Pair && ((Pair) o).sameApps(first, second) && ((Pair) o).ratio == ratio;
        }
        @Override public int hashCode() { return (first.hashCode() * 31 + second.hashCode()) * 31 + ratio; }
    }

    private final List<Pair> pairs = new ArrayList<>();

    public static SavedPairs decode(String stored) {
        SavedPairs saved = new SavedPairs();
        if (stored == null || stored.isEmpty()) return saved;
        String[] lines = stored.split("\n", -1);
        if (!VERSION.equals(lines[0])) return saved;
        for (int i = 1; i < lines.length && saved.pairs.size() < MAX; i++) {
            String[] fields = lines[i].split("\t", -1);
            if (fields.length != 3) continue;
            int ratio;
            try { ratio = Integer.parseInt(fields[2]); } catch (NumberFormatException e) { continue; }
            if (valid(fields[0], fields[1], ratio) && saved.indexOf(fields[0], fields[1]) < 0)
                saved.pairs.add(new Pair(fields[0], fields[1], ratio));
        }
        return saved;
    }

    public String encode() {
        StringBuilder out = new StringBuilder(VERSION);
        for (Pair pair : pairs) out.append('\n').append(pair.first).append('\t').append(pair.second).append('\t').append(pair.ratio);
        return out.toString();
    }

    public static boolean valid(String first, String second, int ratio) {
        return Favorites.isComponent(first) && Favorites.isComponent(second) &&
                ratio >= MIN_RATIO && ratio <= MAX_RATIO && !packageOf(first).equals(packageOf(second));
    }

    public List<Pair> pairs() { return Collections.unmodifiableList(pairs); }
    public int size() { return pairs.size(); }

    /**
     * Records a confirmed pair at the front. The same ordered pair is replaced (its ratio
     * updated); the oldest pair is evicted when the list is full. Returns false if invalid.
     */
    public boolean save(String first, String second, int ratio) {
        if (!valid(first, second, ratio)) return false;
        int existing = indexOf(first, second);
        if (existing >= 0) pairs.remove(existing);
        else if (pairs.size() >= MAX) pairs.remove(pairs.size() - 1);
        pairs.add(0, new Pair(first, second, ratio));
        return true;
    }

    public boolean remove(String first, String second) {
        int index = indexOf(first, second);
        if (index < 0) return false;
        pairs.remove(index);
        return true;
    }

    /** Pairs whose two components are both launchable now, in stored order. Storage is unchanged. */
    public List<Pair> available(Set<String> installed) {
        List<Pair> out = new ArrayList<>();
        for (Pair pair : pairs) if (installed.contains(pair.first) && installed.contains(pair.second)) out.add(pair);
        return out;
    }

    private int indexOf(String first, String second) {
        for (int i = 0; i < pairs.size(); i++) if (pairs.get(i).sameApps(first, second)) return i;
        return -1;
    }

    private static String packageOf(String component) { return component.substring(0, component.indexOf('/')); }
}
