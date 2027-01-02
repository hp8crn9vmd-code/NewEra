package com.headswap.desk.notify

import com.headswap.desk.notify.CarCall.State.RINGING
import com.headswap.desk.notify.CarCall.State.RUNNING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallRulesTest {
    private val messenger = CarCall("m", "chat", "Chat", "Sam", RINGING, canAnswer = true, canEnd = true)
    private val dialer = CarCall("d", "dialer", "Phone", "Alex", RINGING, canAnswer = true, canEnd = true)
    private fun shown(vararg told: CarCall, ringing: Boolean = false, talking: Boolean = false) =
        CallRules.shown(told.toList(), ringing, talking, setOf("dialer"))

    @Test fun androidsOwnFormSaysWhatTheCallDoes() {
        fun state(type: Int) = CallRules.state(CallFacts(CallRules.STYLE, "call", type))
        assertEquals(RINGING, state(1)); assertEquals(RUNNING, state(2)); assertEquals(RINGING, state(3))
    }

    @Test fun anAppWithoutThatFormRingsWithTheWholeScreen() {
        assertEquals(RINGING, CallRules.state(CallFacts(null, "call", fullScreen = true, actions = 2)))
        assertEquals(RUNNING, CallRules.state(CallFacts(null, "call", fullScreen = true, counts = true, ongoing = true)))
        assertEquals(RUNNING, CallRules.state(CallFacts(null, "call", ongoing = true, actions = 1)))
        // "You missed a call" has neither.
        assertNull(CallRules.state(CallFacts(null, "call")))
        assertNull(CallRules.state(CallFacts(null, "msg", fullScreen = true)))
    }

    @Test fun aCallOfThePhoneIsShownAlsoWithoutItsApp() {
        val only = shown(ringing = true).single()
        assertEquals(CarCall.PHONE, only.key)
        assertTrue(only.canAnswer && only.canEnd && only.state == RINGING)
        assertEquals(RUNNING, shown(talking = true).single().state)
        assertTrue(shown().isEmpty())
    }

    @Test fun thePhoneAppsOwnNotificationIsNotShownTwice() {
        assertEquals(listOf("d"), shown(dialer, ringing = true).map { it.key })
        assertEquals(listOf("d"), shown(dialer.copy(state = RUNNING), talking = true).map { it.key })
        // A second call rings while the first one runs, and only the first one has told about itself.
        assertEquals(listOf(CarCall.PHONE, "d"), shown(dialer.copy(state = RUNNING), ringing = true).map { it.key })
    }

    @Test fun whatRingsComesFirst() {
        assertEquals(listOf("m", "d"), shown(dialer.copy(state = RUNNING), messenger, talking = true).map { it.key })
    }

    @Test fun lengths() {
        assertEquals(listOf("0:07", "12:40", "1:02:03", "0:00"), listOf(7_000L, 760_000L, 3_723_000L, -5L).map(CallRules::length))
    }
}
