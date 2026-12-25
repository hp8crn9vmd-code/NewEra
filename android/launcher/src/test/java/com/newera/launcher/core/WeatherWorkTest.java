package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class WeatherWorkTest {
    @Test public void onlyOnePhysicalFetchAtATime(){
        var gate=new WeatherWork();
        var t=gate.begin();
        assertNotNull(t);
        assertNull(gate.begin());
        assertTrue(gate.complete(t));
        assertNotNull(gate.begin());
    }
    @Test public void invalidationDoesNotPermitOverlappingNetworkWork(){
        var gate=new WeatherWork();
        var old=gate.begin();
        gate.invalidate();
        assertNull(gate.begin());
        assertFalse(gate.complete(old));
        assertNotNull(gate.begin());
    }
    @Test public void duplicateCompletionCannotClearNewRequest(){
        var gate=new WeatherWork();
        var old=gate.begin();
        assertTrue(gate.complete(old));
        var fresh=gate.begin();
        assertFalse(gate.complete(old));
        assertNull(gate.begin());
        assertTrue(gate.complete(fresh));
    }
    @Test public void repeatedVisibilityChangesRejectPreviousResult(){
        var gate=new WeatherWork();
        var old=gate.begin();
        gate.invalidate();
        gate.invalidate();
        assertFalse(gate.complete(old));
        assertTrue(gate.complete(gate.begin()));
    }
}
