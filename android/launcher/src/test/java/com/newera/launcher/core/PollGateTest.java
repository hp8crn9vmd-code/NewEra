package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class PollGateTest {
    @Test public void oneOutstandingRequestAndExactOwner(){
        var g=new PollGate();
        var t=g.begin(1,0,1000);
        assertNotNull(t);
        assertNull(g.begin(1,2000,1000));
        assertFalse(g.complete(t,2));
        assertTrue(g.complete(t,1));
        assertFalse(g.complete(t,1));
    }
    @Test public void repeatedCallsRespectMinimumInterval(){
        var g=new PollGate();
        assertTrue(g.complete(g.begin(1,10,1000),1));
        assertNull(g.begin(1,500,1000));
        assertEquals(510,g.remainingDelay(500,1000));
        assertNotNull(g.begin(1,1010,1000));
    }
    @Test public void invalidationRejectsStaleResponseAndKeepsRateLimit(){
        var g=new PollGate();
        var old=g.begin(1,100,1000);
        g.invalidate();
        assertNull(g.begin(2,101,1000));
        var fresh=g.begin(2,1100,1000);
        assertNotNull(fresh);
        assertFalse(g.complete(old,2));
        assertTrue(g.complete(fresh,2));
    }
    @Test public void invalidClockAndIntervalCannotStart(){
        var g=new PollGate();
        assertNull(g.begin(1,-1,1000));
        assertNull(g.begin(1,0,0));
        assertNotNull(g.begin(1,0,1000));
    }
}
