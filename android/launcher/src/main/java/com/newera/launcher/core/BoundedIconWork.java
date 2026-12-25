package com.newera.launcher.core;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Bounded icon fetches. Saturation never executes package-manager work on the caller. */
public final class BoundedIconWork {
    public static final int WORKERS = 2;
    public static final int QUEUE_LIMIT = 64;
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(
            WORKERS, WORKERS, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(QUEUE_LIMIT));

    public boolean submit(Runnable task) {
        try {
            pool.execute(task);
            return true;
        } catch (RejectedExecutionException unavailable) {
            return false;
        }
    }

    public int pending() { return pool.getQueue().size(); }
    public void close() { pool.shutdownNow(); }
}
