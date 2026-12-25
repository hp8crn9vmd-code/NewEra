package com.newera.launcher.core;

import java.util.Objects;

/** UI-thread gate for launch acknowledgments, not a claim that a host task is visible. */
public final class LaunchRequestGate<T> {
    public record Ticket<T>(int session, long sequence, T app) {}
    private long sequence;
    private Ticket<T> pending;

    public boolean pending() { return pending != null; }

    /** Duplicate taps while the same request is pending do not dispatch another launch. */
    public Ticket<T> begin(int session, T app) {
        Objects.requireNonNull(app);
        if (pending != null && pending.session() == session && pending.app().equals(app)) return null;
        pending = new Ticket<>(session, ++sequence, app);
        return pending;
    }

    /** Only the latest live request may update local UI; consumption is once-only. */
    public boolean complete(Ticket<T> ticket, int session) {
        if (ticket == null || pending != ticket || ticket.session() != session) return false;
        pending = null;
        return true;
    }

    /** Cannot cancel already-issued host work; prevents its stale UI callback. */
    public boolean invalidate() {
        boolean hadPending = pending != null;
        pending = null;
        return hadPending;
    }
}
