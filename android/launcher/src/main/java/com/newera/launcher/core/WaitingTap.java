package com.newera.launcher.core;

/** The last app the driver chose while the car screen was still being prepared. Used once, and only while it is fresh. */
public final class WaitingTap<T> {
    public static final long FRESH_MS = 6_000L;
    private T app;
    private long at;

    public void keep(T app, long nowMs) { this.app = app; at = nowMs; }
    public void clear() { app = null; }

    public T take(long nowMs) {
        T chosen = app;
        app = null;
        return chosen != null && nowMs >= at && nowMs - at <= FRESH_MS ? chosen : null;
    }
}
