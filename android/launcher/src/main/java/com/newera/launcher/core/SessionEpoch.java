package com.newera.launcher.core;

/** Atomically published session identity, generation and terminal lifecycle state. */
public final class SessionEpoch<T> {
    public record Snapshot<T>(T session, int generation, boolean closed) {}

    private volatile Snapshot<T> current = new Snapshot<>(null, 0, false);

    public Snapshot<T> snapshot() { return current; }
    public boolean isCurrent(Snapshot<T> expected) {
        Snapshot<T> now = current;
        return now == expected && !now.closed();
    }

    public synchronized int attach(T next) {
        Snapshot<T> before = current;
        if (before.closed()) return before.generation();
        current = new Snapshot<>(next, before.generation() + 1, false);
        return current.generation();
    }

    public synchronized int invalidate() {
        Snapshot<T> before = current;
        if (before.closed()) return before.generation();
        current = new Snapshot<>(before.session(), before.generation() + 1, false);
        return current.generation();
    }

    public synchronized void close() {
        Snapshot<T> before = current;
        if (!before.closed()) current = new Snapshot<>(null, before.generation() + 1, true);
    }
}
