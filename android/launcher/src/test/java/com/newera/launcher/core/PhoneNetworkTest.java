package com.newera.launcher.core;

import static com.newera.launcher.core.PhoneNetwork.Transport.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PhoneNetworkTest {
    @Test public void noDefaultNetworkIsNeverValidated() {
        assertEquals(PhoneNetwork.State.NONE, PhoneNetwork.classify(false, true, true, true, true));
        assertFalse(PhoneNetwork.State.NONE.validated());
    }

    @Test public void transportsAreClassified() {
        assertEquals(WIFI, PhoneNetwork.classify(true, true, true, false, true).transport());
        assertEquals(CELLULAR, PhoneNetwork.classify(true, false, true, false, false).transport());
        assertEquals(ETHERNET, PhoneNetwork.classify(true, false, true, true, true).transport());
        assertEquals(OTHER, PhoneNetwork.classify(true, false, false, false, false).transport());
    }

    @Test public void validationIsKeptSeparately() {
        assertTrue(PhoneNetwork.classify(true, true, false, false, true).validated());
        assertFalse(PhoneNetwork.classify(true, true, false, false, false).validated());
    }

    @Test(expected = IllegalArgumentException.class)
    public void anInconsistentStateIsRejected() { new PhoneNetwork.State(NONE, true); }
}
