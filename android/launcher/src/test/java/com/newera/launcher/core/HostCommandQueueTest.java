package com.newera.launcher.core;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

public class HostCommandQueueTest {
    private static void await(CountDownLatch latch) {
        try { assertTrue("Latch timed out", latch.await(5, TimeUnit.SECONDS)); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
    }

    @Test public void boundedFifoPreservesOrderAndReservesCleanupSlots() {
        HostCommandQueue q = new HostCommandQueue();
        CountDownLatch running = new CountDownLatch(1), release = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(36);
        List<Integer> order = Collections.synchronizedList(new ArrayList<>());
        try {
            assertTrue(q.submit(() -> true, () -> { running.countDown(); await(release); }, false));
            await(running);
            for (int i=0; i<32; i++) {
                final int id=i;
                assertTrue(q.submit(() -> true, () -> { order.add(id); completed.countDown(); }, false));
            }
            assertEquals(32, q.pending());
            assertFalse(q.submit(() -> true, () -> fail("Overload must not run inline"), false));
            for (int i=32; i<36; i++) {
                final int id=i;
                assertTrue(q.submit(() -> true, () -> { order.add(id); completed.countDown(); }, true));
            }
            assertEquals(36, q.pending());
            assertFalse(q.submit(() -> true, () -> fail("Reserve is bounded"), true));
            release.countDown();
            await(completed);
            for (int i=0; i<36; i++) assertEquals(i, order.get(i).intValue());
        } finally { release.countDown(); q.close(); }
    }

    @Test public void invalidatedOrdinaryRequestsArePrunedWithoutDiscardingCleanup() {
        HostCommandQueue q = new HostCommandQueue();
        CountDownLatch running = new CountDownLatch(1), release = new CountDownLatch(1);
        CountDownLatch cleanup = new CountDownLatch(1), next = new CountDownLatch(1);
        AtomicBoolean live = new AtomicBoolean(true), staleRan = new AtomicBoolean(false);
        try {
            assertTrue(q.submit(() -> true, () -> { running.countDown(); await(release); }, false));
            await(running);
            for (int i=0; i<32; i++) assertTrue(q.submit(live::get, () -> staleRan.set(true), false));
            assertTrue(q.submit(() -> true, cleanup::countDown, true));
            live.set(false);
            q.discardStale();
            assertEquals(1, q.pending());
            assertTrue(q.submit(() -> true, next::countDown, false));
            release.countDown();
            await(cleanup);
            await(next);
            assertFalse(staleRan.get());
        } finally { release.countDown(); q.close(); }
    }

    @Test public void rejectAlreadyStaleAndClosedCommands() {
        HostCommandQueue q = new HostCommandQueue();
        try {
            assertFalse(q.submit(() -> false, () -> fail("Stale request"), false));
            q.close();
            assertFalse(q.submit(() -> true, () -> fail("Closed queue"), false));
            assertFalse(q.submit(() -> true, () -> fail("Closed cleanup"), true));
        } finally { q.close(); }
    }

    @Test public void queuedCommandChecksValidityAgainBeforeExecution() {
        HostCommandQueue q = new HostCommandQueue();
        CountDownLatch running = new CountDownLatch(1), release = new CountDownLatch(1);
        CountDownLatch barrier = new CountDownLatch(1);
        AtomicBoolean live = new AtomicBoolean(true), staleRan = new AtomicBoolean(false);
        try {
            assertTrue(q.submit(() -> true, () -> { running.countDown(); await(release); }, false));
            await(running);
            assertTrue(q.submit(live::get, () -> staleRan.set(true), false));
            assertTrue(q.submit(() -> true, barrier::countDown, false));
            live.set(false);
            release.countDown();
            await(barrier);
            assertFalse(staleRan.get());
        } finally { release.countDown(); q.close(); }
    }
}
