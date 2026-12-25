package com.newera.launcher.core;

import java.util.ArrayDeque;
import java.util.Objects;

/** Bounded edit transaction with revision-checked deferred drag operations. */
public final class WidgetEditHistory {
    private static final int MAX_UNDO = 20;
    private final ArrayDeque<WidgetLayout> undo = new ArrayDeque<>();
    private WidgetLayout current;
    private long revision;

    public WidgetEditHistory(WidgetLayout initial) {
        current = Objects.requireNonNull(initial);
    }

    public WidgetLayout current() { return current; }
    public long revision() { return revision; }
    public boolean canUndo() { return !undo.isEmpty(); }

    public boolean apply(WidgetLayout next) {
        Objects.requireNonNull(next);
        if (next.widgets().equals(current.widgets())) return false;
        if (undo.size() == MAX_UNDO) undo.removeFirst();
        undo.addLast(current);
        current = next;
        revision++;
        return true;
    }

    public boolean undo() {
        if (!canUndo()) return false;
        current = undo.removeLast();
        revision++;
        return true;
    }

    public boolean drop(long expectedRevision, WidgetLayout.Kind source,
                        WidgetLayout.Kind target, boolean after) {
        return expectedRevision == revision && apply(current.drop(source, target, after));
    }
}
