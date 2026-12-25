package com.newera.launcher.core;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Single-worker latest-only queue for replaceable read-only catalog scans.
 * Never use this for mutations or operations requiring every request to execute.
 * The caller still owns result-generation validation.
 */
public final class LatestCatalogWork {
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(1));

    /** At most one running scan and one queued scan; replace only the queued request. */
    public synchronized boolean submit(Runnable scan) {
        if (worker.isShutdown()) return false;
        worker.getQueue().clear();
        worker.execute(scan);
        return true;
    }

    /** A running scan may finish; the caller must reject its stale result. */
    public synchronized void discardPending() { worker.getQueue().clear(); }

    public synchronized void close() { worker.shutdownNow(); }

    public int pending() { return worker.getQueue().size(); }
}
