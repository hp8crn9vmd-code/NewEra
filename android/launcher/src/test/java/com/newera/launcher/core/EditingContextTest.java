package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class EditingContextTest {
    @Test public void anUnknownDrivingStateIsNeverTreatedAsParked() {
        assertEquals(EditingContext.DrivingState.UNKNOWN, EditingContext.current());
    }
}
