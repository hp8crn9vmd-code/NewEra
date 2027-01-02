package com.headswap.desk.link.car

import com.headswap.desk.link.car.WaitRoundPolicy.End
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WaitRoundPolicyTest {
    private val round = 600_000L

    @Test fun anAppThatHoldsThePortsForAMomentDoesNotEndTheWait() {
        for (auto in listOf(false, true)) for (tries in 0 until WaitRoundPolicy.QUICK_TRIES)
            assertEquals(WaitRoundPolicy.QUICK_MS, WaitRoundPolicy.portsAgainMs(tries, auto, tries * WaitRoundPolicy.QUICK_MS, round))
    }

    @Test fun whoTappedConnectHearsTheReasonWithinSeconds() {
        var waited = 0L
        var tries = 0
        while (true) waited += WaitRoundPolicy.portsAgainMs(tries++, auto = false, waited, round) ?: break
        assertTrue("$waited ms", waited in 10_000L..20_000L)
        assertEquals(End.PORTS_TAKEN, WaitRoundPolicy.end(auto = false, portsTaken = true, waited, round))
    }

    /** It neither gives up the car nor asks without a pause. */
    @Test fun withACarThatCameByItselfThePortsAreAskedForTheWholeRound() {
        var waited = 0L
        var tries = 0
        while (true) waited += WaitRoundPolicy.portsAgainMs(tries++, auto = true, waited, round) ?: break
        assertTrue("$waited ms", waited in round - WaitRoundPolicy.SLOW_MS until round)
        assertTrue("$tries tries", tries < 50)
        assertEquals(End.NEXT_ROUND, WaitRoundPolicy.end(auto = true, portsTaken = true, waited, round))
    }

    @Test fun eachEndHasItsOwnReason() {
        assertEquals(End.NOBODY_CAME, WaitRoundPolicy.end(auto = false, portsTaken = false, round, round))
        assertEquals(End.NEXT_ROUND, WaitRoundPolicy.end(auto = true, portsTaken = false, round, round))
        // Refused at once: another round would begin and end every second and a half.
        assertEquals(End.FAILED, WaitRoundPolicy.end(auto = true, portsTaken = false, 20, round))
        assertEquals(End.FAILED, WaitRoundPolicy.end(auto = false, portsTaken = false, 20, round))
        assertNull(WaitRoundPolicy.portsAgainMs(0, auto = true, round, round))
    }

    @Test fun onlyAPortInUseCountsAsTaken() {
        assertTrue(WaitRoundPolicy.taken("bind failed: EADDRINUSE (Address already in use)"))
        assertTrue(WaitRoundPolicy.taken("Address already in use (Bind failed)"))
        assertFalse(WaitRoundPolicy.taken("bind failed: EACCES (Permission denied)"))
        assertFalse(WaitRoundPolicy.taken(null))
    }
}
