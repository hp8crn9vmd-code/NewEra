package com.headswap.desk.dex

import org.junit.Assert.*
import org.junit.Test
import com.headswap.desk.dex.PhoneHomeActionPolicy.Action
import com.headswap.desk.dex.DesktopConnectionButtonPolicy.State

class PhoneHomeActionPolicyTest {
    @Test fun connectionActionsTakePriority() {
        assertEquals(Action.DISCONNECT, PhoneHomeActionPolicy.action(State.CONNECTED, true, true, true, false, true))
        assertEquals(Action.CANCEL, PhoneHomeActionPolicy.action(State.CONNECTING, false, true, true, false, true))
    }
    @Test fun idleGuidesTheNextAction() {
        assertEquals(Action.ACTIVATING, PhoneHomeActionPolicy.action(State.IDLE, true, true, true, false, true))
        assertEquals(Action.RECHARGING, PhoneHomeActionPolicy.action(State.IDLE, false, true, true, false, true))
        assertEquals(Action.CHOOSE_PROFILE, PhoneHomeActionPolicy.action(State.IDLE, false, false, true, false, true))
        assertEquals(Action.FINISH_SETUP, PhoneHomeActionPolicy.action(State.IDLE, false, false, false, false, true))
        assertEquals(Action.ACTIVATE, PhoneHomeActionPolicy.action(State.IDLE, false, false, false, false, false))
        assertEquals(Action.CONNECT, PhoneHomeActionPolicy.action(State.IDLE, false, false, false, true, true))
        assertFalse(Action.RECHARGING.enabled)
        assertTrue(Action.DISCONNECT.stopsSession)
    }
}
