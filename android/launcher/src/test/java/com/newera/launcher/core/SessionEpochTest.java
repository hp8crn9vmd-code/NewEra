package com.newera.launcher.core;

import org.junit.Test;
import java.util.concurrent.*;
import static org.junit.Assert.*;

public class SessionEpochTest {
    @Test public void detachedThenAttachInvalidatesOldSnapshot() {
        SessionEpoch<Object> e = new SessionEpoch<>();
        var detached = e.snapshot();
        assertNull(detached.session());
        assertTrue(e.isCurrent(detached));
        Object session = new Object();
        assertEquals(1, e.attach(session));
        assertFalse(e.isCurrent(detached));
        assertSame(session, e.snapshot().session());
        assertTrue(e.isCurrent(e.snapshot()));
    }

    @Test public void sameSessionReattachStillRejectsOldResults() {
        SessionEpoch<Object> e = new SessionEpoch<>();
        Object session = new Object();
        e.attach(session);
        var first = e.snapshot();
        e.attach(session);
        assertFalse(e.isCurrent(first));
        assertSame(session, e.snapshot().session());
        assertEquals(2, e.snapshot().generation());
    }

    @Test public void invalidatePreservesSessionButRejectsPendingResults() {
        SessionEpoch<Object> e = new SessionEpoch<>();
        Object session = new Object();
        e.attach(session);
        var first = e.snapshot();
        assertEquals(2, e.invalidate());
        assertFalse(e.isCurrent(first));
        assertSame(session, e.snapshot().session());
        assertTrue(e.isCurrent(e.snapshot()));
        e.attach(null);
        assertNull(e.snapshot().session());
    }

    @Test public void closeIsTerminalAndIdempotent() {
        SessionEpoch<Object> e = new SessionEpoch<>();
        e.attach(new Object());
        var old = e.snapshot();
        e.close();
        var closed = e.snapshot();
        assertTrue(closed.closed());
        assertNull(closed.session());
        assertFalse(e.isCurrent(old));
        assertFalse(e.isCurrent(closed));
        assertEquals(closed.generation(), e.attach(new Object()));
        assertEquals(closed.generation(), e.invalidate());
        e.close();
        assertSame(closed, e.snapshot());
    }

    @Test public void concurrentReaderObservesCoherentSnapshots() throws Exception {
        SessionEpoch<Integer> e = new SessionEpoch<>();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> writer = executor.submit(() -> {
                start.await();
                for (int i = 1; i <= 10000; i++) e.attach(i);
                return null;
            });
            Future<?> reader = executor.submit(() -> {
                start.await();
                for (int i = 0; i < 10000; i++) {
                    var s = e.snapshot();
                    if (s.generation() == 0) assertNull(s.session());
                    else assertEquals(s.generation(), s.session().intValue());
                    assertFalse(s.closed());
                }
                return null;
            });
            start.countDown();
            writer.get(10, TimeUnit.SECONDS);
            reader.get(10, TimeUnit.SECONDS);
            assertEquals(10000, e.snapshot().generation());
        } finally { executor.shutdownNow(); }
    }
}
