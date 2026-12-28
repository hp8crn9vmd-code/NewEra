package com.headswap.desk.dex

import org.junit.Assert.*
import org.junit.Test
import com.headswap.desk.dex.PhoneHomeActionPolicy.Action
import com.headswap.desk.dex.DesktopConnectionButtonPolicy.State

class PhoneHomeActionPolicyTest {
    @Test fun connectionActionsTakePriority() {
        assertEquals(Action.DISCONNECT, PhoneHomeActionPolicy.action(State.CONNECTED, true, false, true))
        assertEquals(Action.CANCEL, PhoneHomeActionPolicy.action(State.CONNECTING, false, false, true))
    }
    @Test fun idleGuidesTheNextAction() {
        assertEquals(Action.ACTIVATING, PhoneHomeActionPolicy.action(State.IDLE, true, false, true))
        assertEquals(Action.FINISH_SETUP, PhoneHomeActionPolicy.action(State.IDLE, false, false, true))
        assertEquals(Action.ACTIVATE, PhoneHomeActionPolicy.action(State.IDLE, false, false, false))
        assertEquals(Action.CONNECT, PhoneHomeActionPolicy.action(State.IDLE, false, true, true))
        assertEquals(Action.ADD_TIME, PhoneHomeActionPolicy.action(State.IDLE, false, true, false, driveTime = false))
        assertEquals("activation comes first", Action.ACTIVATE, PhoneHomeActionPolicy.action(State.IDLE, false, false, false, driveTime = false))
        assertEquals("a running trip can be ended", Action.DISCONNECT, PhoneHomeActionPolicy.action(State.CONNECTED, false, true, false, driveTime = false))
        assertEquals(Action.CONNECT_WIFI, PhoneHomeActionPolicy.action(State.IDLE, false, false, false, wifiMissing = true))
        assertEquals("the first steps have their own page", Action.FINISH_SETUP, PhoneHomeActionPolicy.action(State.IDLE, false, false, true, wifiMissing = true))
        assertEquals("a car needs no Wi-Fi", Action.CONNECT, PhoneHomeActionPolicy.action(State.IDLE, false, true, false, wifiMissing = true))
        assertFalse(Action.ACTIVATING.enabled)
        assertTrue(Action.DISCONNECT.stopsSession)
    }
    /** The page is busy during an activation, and its button used to say Cancel without doing anything. */
    @Test fun anActivationIsEndedByItsOwnButton() {
        for (busy in listOf(State.IDLE, State.CONNECTING)) {
            assertEquals(Action.CANCEL_ACTIVATION, PhoneHomeActionPolicy.action(busy, true, false, false, cancellable = true))
            assertEquals("NewEra restarts for it now", Action.ACTIVATING, PhoneHomeActionPolicy.action(busy, true, false, false, cancellable = false))
        }
        assertTrue(Action.CANCEL_ACTIVATION.enabled)
        assertFalse("there is no session to stop yet", Action.CANCEL_ACTIVATION.stopsSession)
    }
}
