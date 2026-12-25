package com.newera.launcher.core;

import static com.newera.launcher.core.EditingContext.Decision.*;
import static com.newera.launcher.core.EditingContext.DrivingState.*;
import static com.newera.launcher.core.EditingContext.Surface.*;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class EditingContextTest {
    @Test public void unknownDrivingStateIsNeverTreatedAsParkedOnTheCarScreen() {
        assertEquals(UNKNOWN, EditingContext.current());
        assertEquals(CONFIRM_PARKED, EditingContext.decide(CAR_SCREEN, UNKNOWN));
    }

    @Test public void reservedVerifiedStatesDecideWithoutAConfirmation() {
        assertEquals(ALLOW, EditingContext.decide(CAR_SCREEN, VERIFIED_PARKED));
        assertEquals(BLOCK, EditingContext.decide(CAR_SCREEN, MOVING));
    }

    @Test public void thePhoneScreenIsOutsideTheProjectedView() {
        for (EditingContext.DrivingState state : EditingContext.DrivingState.values())
            assertEquals(ALLOW, EditingContext.decide(PHONE, state));
    }
}
