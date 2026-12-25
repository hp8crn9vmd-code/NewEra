package com.newera.launcher.core;

import java.util.function.LongSupplier;

/** Fixed-size local timing summary. No app identity, payloads or user data are retained. */
public final class HostCallTiming {
    public static final long SLOW_WAIT_MS = 500;
    public static final long SLOW_EXECUTION_MS = 1000;
    public static final long WARNING_INTERVAL_MS = 10000;

    public record Snapshot(long completed, long rejected, long exceptions,
                           long slowWaits, long slowExecutions, long maxWaitMs,
                           long maxExecutionMs, long inFlightMs) {
        /** Numeric aggregates only; no request, package, session or user identity. */
        public String diagnosticLine() {
            return "completed=" + completed + "; rejected=" + rejected + "; exceptions=" + exceptions
                    + "; slowWaits=" + slowWaits + "; slowExecutions=" + slowExecutions
                    + "; maxWaitMs=" + maxWaitMs + "; maxExecutionMs=" + maxExecutionMs
                    + "; inFlightMs=" + inFlightMs;
        }
    }
    public record Sample(long waitMs, long executionMs, boolean warn) {}

    private final LongSupplier clock;
    private long completed, rejected, exceptions, slowWaits, slowExecutions;
    private long maxWait, maxExecution;
    private long activeStart;
    private boolean active, warned;
    private long lastWarning;

    public HostCallTiming(LongSupplier clock) { this.clock = clock; }
    public long submitted() { return clock.getAsLong(); }
    public synchronized long started() {
        activeStart = clock.getAsLong();
        active = true;
        return activeStart;
    }

    /** One worker owns started/finished. A returned result is not proof of host application. */
    public synchronized Sample finished(long submittedAt, long startedAt, boolean exception) {
        long now = clock.getAsLong();
        long wait = Math.max(0, startedAt - submittedAt);
        long execution = Math.max(0, now - startedAt);
        active = false;
        completed++;
        if (exception) exceptions++;
        maxWait = Math.max(maxWait, wait);
        maxExecution = Math.max(maxExecution, execution);
        boolean slowWait = wait >= SLOW_WAIT_MS;
        boolean slowExecution = execution >= SLOW_EXECUTION_MS;
        if (slowWait) slowWaits++;
        if (slowExecution) slowExecutions++;
        boolean warn = (slowWait || slowExecution)
                && (!warned || now - lastWarning >= WARNING_INTERVAL_MS);
        if (warn) { warned = true; lastWarning = now; }
        return new Sample(wait, execution, warn);
    }

    public synchronized void rejected() { rejected++; }

    public synchronized Snapshot snapshot() {
        return new Snapshot(completed, rejected, exceptions, slowWaits, slowExecutions,
                maxWait, maxExecution, active ? Math.max(0, clock.getAsLong() - activeStart) : 0);
    }
}
