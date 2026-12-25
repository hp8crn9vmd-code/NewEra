package com.newera.launcher.core;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Bounded FIFO for host calls. Cleanup has reserved capacity; no caller runs Binder inline. */
public final class HostCommandQueue {
    public static final int NORMAL_LIMIT = 32;
    public static final int CLEANUP_RESERVE = 4;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0L,
            TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(NORMAL_LIMIT + CLEANUP_RESERVE));

    private record Entry(BooleanSupplier valid, Runnable action, boolean cleanup) implements Runnable {
        @Override public void run() { if (valid.getAsBoolean()) action.run(); }
    }

    /** False means not admitted. The caller must surface its existing failure/fallback result. */
    public synchronized boolean submit(BooleanSupplier valid, Runnable action, boolean cleanup) {
        if (worker.isShutdown() || !valid.getAsBoolean()) return false;
        discardStale();
        if (!cleanup && worker.getQueue().size() >= NORMAL_LIMIT) return false;
        try {
            worker.execute(new Entry(valid, action, cleanup));
            return true;
        } catch (RejectedExecutionException rejected) {
            return false;
        }
    }

    /** Invalidated ordinary tasks need not occupy queue slots until the worker becomes free. */
    public synchronized void discardStale() {
        worker.getQueue().removeIf(r -> r instanceof Entry e && !e.cleanup() && !e.valid().getAsBoolean());
    }

    public synchronized void close() { worker.shutdownNow(); }
    public int pending() { return worker.getQueue().size(); }
}
