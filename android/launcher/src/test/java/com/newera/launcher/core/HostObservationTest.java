package com.newera.launcher.core;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.newera.launcher.core.HostObservation.*;

public class HostObservationTest {
    @Test public void capabilityNeverImpliesAcknowledgment(){
        for(int flags=0;flags<16;flags++){
            boolean started=(flags&1)!=0, envelope=(flags&2)!=0, display=(flags&4)!=0, chrome=(flags&8)!=0;
            var state=HostObservation.classify(started,envelope,display,chrome);
            assertNotEquals(ACCEPTED,state);
            assertEquals(!started?INACTIVE:!envelope||!display?STANDALONE:!chrome?UNSUPPORTED:WAITING,state);
        }
    }
}
