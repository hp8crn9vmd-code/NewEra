package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class IconRetentionTest {
    @Test public void preTrimLoadsCannotRepopulateCache(){
        var policy=new IconRetention();
        long old=policy.generation();
        assertTrue(policy.canRetain(old));
        policy.trim(true);
        assertFalse(policy.canRetain(old));
        assertTrue(policy.canRetain(policy.generation()));
    }
    @Test public void criticalTrimBlocksNewAdmissionUntilForeground(){
        var policy=new IconRetention();
        policy.trim(false);
        assertFalse(policy.canRetain(policy.generation()));
        policy.foreground(true);
        assertTrue(policy.canRetain(policy.generation()));
    }
    @Test public void hiddenActivityCannotRetainIcons(){
        var policy=new IconRetention();
        long old=policy.generation();
        policy.foreground(false);
        assertFalse(policy.canRetain(old));
        assertFalse(policy.canRetain(policy.generation()));
        policy.foreground(true);
        assertFalse(policy.canRetain(old));
        assertTrue(policy.canRetain(policy.generation()));
    }
    @Test public void lowMemoryLimitPersistsForNewLoadsUntilForeground(){
        var policy=new IconRetention();
        assertEquals(160,policy.capacity());
        policy.trim(true);
        assertEquals(40,policy.capacity());
        assertTrue(policy.canRetain(policy.generation()));
        policy.trim(true);
        assertEquals(40,policy.capacity());
        policy.foreground(true);
        assertEquals(160,policy.capacity());
    }
    @Test public void lowerPressureSignalCannotUndoCriticalTrim(){
        var policy=new IconRetention();
        policy.trim(false);
        policy.trim(true);
        assertEquals(0,policy.capacity());
        assertFalse(policy.canRetain(policy.generation()));
        policy.foreground(false);
        assertEquals(0,policy.capacity());
        policy.foreground(true);
        assertEquals(160,policy.capacity());
    }
    @Test public void hiddenActivityCannotIncreaseCapacityOnLowMemory(){
        var policy=new IconRetention();
        policy.foreground(false);
        policy.trim(true);
        assertEquals(0,policy.capacity());
        assertFalse(policy.canRetain(policy.generation()));
        policy.foreground(true);
        assertEquals(160,policy.capacity());
    }
    @Test public void repeatedForegroundDoesNotInvalidateValidLoads(){
        var policy=new IconRetention();
        long old=policy.generation();
        policy.foreground(true);
        assertTrue(policy.canRetain(old));
    }
}
