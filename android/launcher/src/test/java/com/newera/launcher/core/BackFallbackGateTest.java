package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class BackFallbackGateTest {
    @Test public void duplicatePendingBackIsCoalesced(){
        var gate=new BackFallbackGate();
        var ticket=gate.begin(1,2,3);
        assertNotNull(ticket);
        assertNull(gate.begin(1,2,3));
        assertTrue(gate.complete(ticket,1,2,3));
        assertFalse(gate.complete(ticket,1,2,3));
    }
    @Test public void newerUserActionInvalidatesOldFallback(){
        var gate=new BackFallbackGate();
        var old=gate.begin(1,2,3);
        gate.invalidate();
        var fresh=gate.begin(1,2,3);
        assertFalse(gate.complete(old,1,2,3));
        assertTrue(gate.complete(fresh,1,2,3));
    }
    @Test public void ownerChangesRejectFallback(){
        var gate=new BackFallbackGate();
        assertFalse(gate.complete(gate.begin(1,2,3),2,2,3));
        assertFalse(gate.complete(gate.begin(1,2,3),1,4,3));
        assertFalse(gate.complete(gate.begin(1,2,3),1,2,4));
        assertTrue(gate.complete(gate.begin(1,2,3),1,2,3));
    }
}
