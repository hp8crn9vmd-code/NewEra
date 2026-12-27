package com.headswap.desk.dex

import org.junit.Assert.*
import org.junit.Test

class DesktopInputTurnTest {
    private val turn = DesktopInputTurn(20_000)

    @Test fun anInputBehindASlowAppIsLostAndNeverRunsLater() {
        val tap = turn.Ticket()
        assertTrue(tap.giveUp(2_000))
        assertFalse("its turn comes when nobody waits for it", tap.begin())
    }

    @Test fun anInputThatIsRunningCannotBeGivenUp() {
        val tap = turn.Ticket()
        assertTrue(tap.begin())
        assertFalse("the display itself hangs", tap.giveUp(2_000))
    }

    @Test fun aQueueThatNeverMovesIsNotForgivenForever() {
        assertTrue(turn.Ticket().giveUp(2_000))
        assertTrue(turn.Ticket().giveUp(21_999))
        assertFalse(turn.Ticket().giveUp(22_000))
    }

    @Test fun anyWorkThatRanStartsTheWaitAgain() {
        assertTrue(turn.Ticket().giveUp(2_000))
        assertTrue(turn.Ticket().begin())
        assertTrue(turn.Ticket().giveUp(30_000))
        assertTrue(turn.Ticket().giveUp(49_999))
        assertFalse(turn.Ticket().giveUp(50_000))
    }
}
