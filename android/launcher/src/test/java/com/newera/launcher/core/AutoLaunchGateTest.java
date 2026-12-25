package com.newera.launcher.core;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AutoLaunchGateTest {
    @Test public void firesOnceAfterAcceptedLayoutWhileResumed() {
        AutoLaunchGate gate = new AutoLaunchGate();
        gate.arm(1, true, true);
        assertFalse(gate.shouldFire(1, false, true));
        assertFalse(gate.shouldFire(1, true, false));
        assertTrue(gate.shouldFire(1, true, true));
        assertFalse(gate.shouldFire(1, true, true));
    }

    @Test public void userActionCancels() {
        AutoLaunchGate gate = new AutoLaunchGate();
        gate.arm(1, true, true);
        gate.cancel();
        assertFalse(gate.shouldFire(1, true, true));
    }

    @Test public void staleSessionOrDisabledNeverFires() {
        AutoLaunchGate gate = new AutoLaunchGate();
        gate.arm(1, true, true);
        assertFalse(gate.shouldFire(2, true, true));
        gate.arm(3, false, true);
        assertFalse(gate.shouldFire(3, true, true));
        gate.arm(4, true, false);
        assertFalse(gate.shouldFire(4, true, true));
    }
}
