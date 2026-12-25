package com.newera.launcher.core;

import org.junit.Test;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.Assert.*;

public class HostCallTimingTest {
    @Test public void measuresQueueAndExecutionSeparately() {
        AtomicLong clock = new AtomicLong(100);
        HostCallTiming t = new HostCallTiming(clock::get);
        long submitted = t.submitted();
        clock.set(700);
        long started = t.started();
        clock.set(1900);
        var sample = t.finished(submitted, started, false);
        assertEquals(600, sample.waitMs());
        assertEquals(1200, sample.executionMs());
        assertTrue(sample.warn());
        var s = t.snapshot();
        assertEquals(1, s.completed());
        assertEquals(1, s.slowWaits());
        assertEquals(1, s.slowExecutions());
        assertEquals(600, s.maxWaitMs());
        assertEquals(1200, s.maxExecutionMs());
        assertEquals(0, s.inFlightMs());
    }

    @Test public void recordsRejectionAndExceptionSeparately() {
        AtomicLong clock = new AtomicLong();
        HostCallTiming t = new HostCallTiming(clock::get);
        t.rejected();
        long submitted = t.submitted(), started = t.started();
        clock.set(25);
        assertFalse(t.finished(submitted, started, true).warn());
        var s = t.snapshot();
        assertEquals(1, s.rejected());
        assertEquals(1, s.exceptions());
        assertEquals(1, s.completed());
        assertEquals(0, s.slowWaits());
        assertEquals(0, s.slowExecutions());
    }

    @Test public void reportsInFlightAgeWithoutDeclaringCompletion() {
        AtomicLong clock = new AtomicLong();
        HostCallTiming t = new HostCallTiming(clock::get);
        long submitted = t.submitted(), started = t.started();
        clock.set(4000);
        assertEquals(4000, t.snapshot().inFlightMs());
        assertEquals(0, t.snapshot().completed());
        t.finished(submitted, started, false);
        assertEquals(0, t.snapshot().inFlightMs());
    }

    @Test public void slowWarningsAreRateLimitedButEverySampleCounts() {
        AtomicLong clock = new AtomicLong();
        HostCallTiming t = new HostCallTiming(clock::get);
        for (int i = 0; i < 3; i++) {
            long submitted = t.submitted(), started = t.started();
            clock.addAndGet(1000);
            assertEquals(i == 0, t.finished(submitted, started, false).warn());
        }
        clock.addAndGet(10000);
        long submitted = t.submitted(), started = t.started();
        clock.addAndGet(1000);
        assertTrue(t.finished(submitted, started, false).warn());
        assertEquals(4, t.snapshot().slowExecutions());
        assertEquals(4, t.snapshot().completed());
    }

    @Test public void diagnosticLineContainsOnlyExplicitNumericAggregates() {
        var snapshot = new HostCallTiming.Snapshot(17, 2, 1, 3, 4, 501, 1002, 12);
        assertEquals("completed=17; rejected=2; exceptions=1; slowWaits=3; slowExecutions=4; "
                + "maxWaitMs=501; maxExecutionMs=1002; inFlightMs=12", snapshot.diagnosticLine());
    }

    @Test public void thresholdBoundariesAndMaximaAreExact() {
        AtomicLong clock = new AtomicLong();
        HostCallTiming t = new HostCallTiming(clock::get);
        long submitted = t.submitted();
        clock.addAndGet(499);
        long started = t.started();
        clock.addAndGet(999);
        assertFalse(t.finished(submitted, started, false).warn());
        submitted = t.submitted();
        clock.addAndGet(500);
        started = t.started();
        clock.addAndGet(1000);
        assertTrue(t.finished(submitted, started, false).warn());
        var s = t.snapshot();
        assertEquals(1, s.slowWaits());
        assertEquals(1, s.slowExecutions());
        assertEquals(500, s.maxWaitMs());
        assertEquals(1000, s.maxExecutionMs());
    }
}
