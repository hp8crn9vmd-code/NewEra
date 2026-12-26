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
        assertFalse(Action.ACTIVATING.enabled)
        assertTrue(Action.DISCONNECT.stopsSession)
    }
}
