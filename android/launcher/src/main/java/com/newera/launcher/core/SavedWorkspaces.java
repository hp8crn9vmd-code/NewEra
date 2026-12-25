package com.newera.launcher.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Custom Workspace: a bounded, versioned list of user-saved workspaces. Each one names
 * the dock edge (-1 legacy bottom, 0-3), a presentable mode, its applications and, for two
 * apps or app + catalog, the first area's share (250..750). Most recent first. Pure Java.
 *
 * <p>Stored form: {@code v1}, then {@code edge\tmode\tfirst\tsecond\tratio} per line, with
 * {@code -} for an absent application and 0 for an unused ratio. Invalid lines are dropped.
 */
public final class SavedWorkspaces {
    public static final int MAX = 6;
    static final String VERSION = "v1";
    private static final String NONE = "-";

    public record Workspace(int edge, WorkspaceMode mode, String first, String second, int ratio) {
        public Workspace {
            Objects.requireNonNull(mode);
            if (!valid(edge, mode, first, second, ratio)) throw new IllegalArgumentException("Invalid workspace");
        }
        boolean sameLayout(Workspace other) {
            return edge == other.edge && mode == other.mode && Objects.equals(first, other.first) && Objects.equals(second, other.second);
        }
    }

    /** The modes a workspace can restore. Custom is the saved workspace itself. */
    public static boolean savable(WorkspaceMode mode) { return mode != null && mode != WorkspaceMode.CUSTOM; }

    public static boolean valid(int edge, WorkspaceMode mode, String first, String second, int ratio) {
        if (edge < -1 || edge > 3 || !savable(mode)) return false;
        switch (mode) {
            case MINIMAL: return first == null && second == null && ratio == 0;
            case FULL_APP: case APP_WIDGETS: return Favorites.isComponent(first) && second == null && ratio == 0;
            case APP_CATALOG: return Favorites.isComponent(first) && second == null && ratio >= 250 && ratio <= 750;
            case DUAL_APPS: return SavedPairs.valid(first, second, ratio);
            default: return false;
        }
    }

    private final List<Workspace> items = new ArrayList<>();

    public static SavedWorkspaces decode(String stored) {
        SavedWorkspaces saved = new SavedWorkspaces();
        if (stored == null || stored.isEmpty()) return saved;
        String[] lines = stored.split("\n", -1);
        if (!VERSION.equals(lines[0])) return saved;
        for (int i = 1; i < lines.length && saved.items.size() < MAX; i++) {
            String[] f = lines[i].split("\t", -1);
            if (f.length != 5) continue;
            try {
                WorkspaceMode mode = WorkspaceMode.valueOf(f[1]);
                int edge = Integer.parseInt(f[0]), ratio = Integer.parseInt(f[4]);
                String first = NONE.equals(f[2]) ? null : f[2], second = NONE.equals(f[3]) ? null : f[3];
                if (!valid(edge, mode, first, second, ratio)) continue;
                Workspace w = new Workspace(edge, mode, first, second, ratio);
                if (saved.indexOf(w) < 0) saved.items.add(w);
            } catch (IllegalArgumentException e) {
                // Unknown mode or malformed number: drop the line.
            }
        }
        return saved;
    }

    public String encode() {
        StringBuilder out = new StringBuilder(VERSION);
        for (Workspace w : items) out.append('\n').append(w.edge).append('\t').append(w.mode.name()).append('\t')
                .append(w.first == null ? NONE : w.first).append('\t').append(w.second == null ? NONE : w.second)
                .append('\t').append(w.ratio);
        return out.toString();
    }

    public List<Workspace> items() { return Collections.unmodifiableList(items); }
    public int size() { return items.size(); }

    /** Saves at the front; the same layout is replaced (ratio updated); the oldest is evicted when full. */
    public void save(Workspace workspace) {
        Objects.requireNonNull(workspace);
        int existing = indexOf(workspace);
        if (existing >= 0) items.remove(existing);
        else if (items.size() >= MAX) items.remove(items.size() - 1);
        items.add(0, workspace);
    }

    public boolean remove(Workspace workspace) {
        int index = indexOf(workspace);
        if (index < 0) return false;
        items.remove(index);
        return true;
    }

    private int indexOf(Workspace workspace) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).sameLayout(workspace)) return i;
        return -1;
    }
}
