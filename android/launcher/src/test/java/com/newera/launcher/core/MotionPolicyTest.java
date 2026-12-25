package com.newera.launcher.core;

import static org.junit.Assert.*;

import com.newera.launcher.core.EditingContext.DrivingState;
import org.junit.Test;

public class MotionPolicyTest {
    @Test public void defaultIsReducedWhileDrivingStateIsUnknown() {
        assertTrue(MotionPolicy.DEFAULT_REDUCED);
        assertEquals(DrivingState.UNKNOWN, EditingContext.current());
        assertTrue(MotionPolicy.reduced(MotionPolicy.DEFAULT_REDUCED, true, EditingContext.current()));
    }

    @Test public void systemRemoveAnimationsAlwaysWins() {
        for (DrivingState state : DrivingState.values()) {
            assertTrue(MotionPolicy.reduced(false, false, state));
            assertTrue(MotionPolicy.reduced(true, false, state));
        }
    }

    @Test public void movingAlwaysReducesAndOtherStatesFollowTheSetting() {
        assertTrue(MotionPolicy.reduced(false, true, DrivingState.MOVING));
        assertFalse(MotionPolicy.reduced(false, true, DrivingState.UNKNOWN));
        assertFalse(MotionPolicy.reduced(false, true, DrivingState.VERIFIED_PARKED));
        assertTrue(MotionPolicy.reduced(true, true, DrivingState.VERIFIED_PARKED));
    }
}
