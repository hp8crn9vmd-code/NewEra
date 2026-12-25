package com.newera.launcher.core;

import static org.junit.Assert.*;
import org.junit.Test;

public class LaunchRequestGateTest {
    @Test public void duplicateTapDispatchesOnlyOnce() {
        var gate = new LaunchRequestGate<String>();
        var first = gate.begin(1, "maps");
        assertNotNull(first);
        assertNull(gate.begin(1, "maps"));
        assertTrue(gate.complete(first, 1));
        assertFalse(gate.complete(first, 1));
        assertFalse(gate.pending());
    }

    @Test public void newerChoiceWinsEvenIfOlderCallbackArrivesLater() {
        var gate = new LaunchRequestGate<String>();
        var first = gate.begin(1, "maps");
        var second = gate.begin(1, "music");
        assertFalse(gate.complete(first, 1));
        assertTrue(gate.pending());
        assertTrue(gate.complete(second, 1));
        assertFalse(gate.complete(first, 1));
    }

    @Test public void homeOrSettingsInvalidatesPendingChoice() {
        var gate = new LaunchRequestGate<String>();
        var first = gate.begin(1, "maps");
        assertTrue(gate.invalidate());
        assertFalse(gate.complete(first, 1));
        assertFalse(gate.invalidate());
        var next = gate.begin(1, "maps");
        assertTrue(gate.complete(next, 1));
    }

    @Test public void oldSessionCannotCompleteNewSessionRequest() {
        var gate = new LaunchRequestGate<String>();
        var first = gate.begin(1, "maps");
        assertFalse(gate.complete(first, 2));
        gate.invalidate();
        var next = gate.begin(2, "maps");
        assertFalse(gate.complete(first, 2));
        assertTrue(gate.complete(next, 2));
    }
}
