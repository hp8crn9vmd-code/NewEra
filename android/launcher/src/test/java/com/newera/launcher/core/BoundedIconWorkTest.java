package com.newera.launcher.core;

import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class BoundedIconWorkTest {
    @Test public void saturationIsBoundedAndRejectedWorkNeverRunsOnCaller() throws Exception {
        var work = new BoundedIconWork();
        var running = new CountDownLatch(BoundedIconWork.WORKERS);
        var release = new CountDownLatch(1);
        var drained = new CountDownLatch(BoundedIconWork.QUEUE_LIMIT);
        var rejected = new AtomicInteger();
        try {
            for (int i = 0; i < BoundedIconWork.WORKERS; i++) {
                assertTrue(work.submit(() -> {
                    running.countDown();
                    try { release.await(); }
                    catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
                }));
            }
            assertTrue(running.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < BoundedIconWork.QUEUE_LIMIT; i++) {
                assertTrue(work.submit(drained::countDown));
            }
            assertEquals(BoundedIconWork.QUEUE_LIMIT, work.pending());
            for (int i = 0; i < 1000; i++) assertFalse(work.submit(rejected::incrementAndGet));
            assertEquals(0, rejected.get());
            assertEquals(BoundedIconWork.QUEUE_LIMIT, work.pending());
            release.countDown();
            assertTrue(drained.await(5, TimeUnit.SECONDS));
            var next = new CountDownLatch(1);
            assertTrue(work.submit(next::countDown));
            assertTrue(next.await(5, TimeUnit.SECONDS));
            assertEquals(0, rejected.get());
        } finally { release.countDown(); work.close(); }
    }

    @Test public void closedWorkerRejectsWithoutExecutingTask() {
        var work = new BoundedIconWork();
        work.close();
        assertFalse(work.submit(() -> fail("closed worker executed")));
        assertEquals(0, work.pending());
    }
}
