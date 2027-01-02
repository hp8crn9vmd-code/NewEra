package com.headswap.desk

import com.headswap.desk.aa.CallStateSource.Companion.IDLE
import com.headswap.desk.aa.CallStateSource.Companion.OFFHOOK
import com.headswap.desk.aa.CallStateSource.Companion.RINGING
import org.junit.Assert.assertEquals
import org.junit.Test

class CardCallsTest {
    @Test fun twoCardsAreOnePhone() {
        val calls = CardCalls(2)
        assertEquals("the other card has not said anything yet", null, calls.said(0, IDLE))
        assertEquals(IDLE, calls.said(1, IDLE))
        assertEquals(RINGING, calls.said(1, RINGING))
        assertEquals("nothing new", null, calls.said(0, IDLE))
        assertEquals(OFFHOOK, calls.said(1, OFFHOOK))
        assertEquals("a second call while one goes on", RINGING, calls.said(0, RINGING))
        assertEquals(OFFHOOK, calls.said(0, IDLE))
        assertEquals(IDLE, calls.said(1, IDLE))
    }

    /** Another card was unlocked during the call, and all of them are asked anew. */
    @Test fun aCallOutlivesANewCard() {
        val calls = CardCalls(2, last = OFFHOOK)
        assertEquals("the new one knows of no call", null, calls.said(1, IDLE))
        assertEquals(null, calls.said(0, OFFHOOK))
        assertEquals(IDLE, calls.said(0, IDLE))
    }

    @Test fun aCardThatNeverAnswersHoldsNothingUp() {
        val calls = CardCalls(2, last = OFFHOOK)
        assertEquals(null, calls.said(0, IDLE))
        assertEquals("the call is over", IDLE, calls.settle())
        assertEquals("nobody has said anything", null, CardCalls(1).settle())
    }
}
