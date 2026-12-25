package com.newera.launcher.core;

import org.junit.Test;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class LatestCatalogWorkTest {
    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("worker did not progress");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Test public void burstRetainsOnlyLatestQueuedScan() throws Exception {
        var work = new LatestCatalogWork();
        var running = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        var obsolete = new AtomicInteger();
        try {
            assertTrue(work.submit(() -> { running.countDown(); await(release); }));
            assertTrue(running.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < 1000; i++) {
                assertTrue(work.submit(obsolete::incrementAndGet));
                assertEquals(1, work.pending());
            }
            assertTrue(work.submit(finished::countDown));
            assertEquals(1, work.pending());
            release.countDown();
            assertTrue(finished.await(5, TimeUnit.SECONDS));
            assertEquals(0, obsolete.get());
        } finally { release.countDown(); work.close(); }
    }

    @Test public void stopDiscardsQueuedWorkAndLaterScanCanRun() throws Exception {
        var work = new LatestCatalogWork();
        var running = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        var obsolete = new AtomicInteger();
        try {
            work.submit(() -> { running.countDown(); await(release); });
            assertTrue(running.await(5, TimeUnit.SECONDS));
            work.submit(obsolete::incrementAndGet);
            work.discardPending();
            assertEquals(0, work.pending());
            assertTrue(work.submit(finished::countDown));
            release.countDown();
            assertTrue(finished.await(5, TimeUnit.SECONDS));
            assertEquals(0, obsolete.get());
        } finally { release.countDown(); work.close(); }
    }

    @Test public void closedQueueRejectsNewWork() {
        var work = new LatestCatalogWork();
        work.close();
        assertFalse(work.submit(() -> fail("closed work executed")));
        assertEquals(0, work.pending());
        work.discardPending();
        work.close();
    }
}
