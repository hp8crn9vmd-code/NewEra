package com.headswap.desk.dex

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeySeriesTest {
    private var now = 1_000L
    private val sent = ArrayList<String>()

    private fun series(key: Int, takes: Long = 5, answer: (Int) -> Boolean = { true }) = KeySeries(ChildEditKeys.presses(key), 9_000, { now }) { press, down, wait ->
        assertTrue("a key goes up after it went down", down in 1_000..now)
        sent += (if (press.action == KeyEvent.ACTION_DOWN) "down " else "up ") + press.code + if (wait) "" else " at once"
        if (wait) now += takes
        answer(sent.size)
    }

    @Test fun eachKeyWaitsForTheOneBefore() {
        assertTrue(series(ChildEditKeys.PASTE).run())
        assertEquals(listOf("down 113", "down 50", "up 50", "up 113"), sent)
    }

    @Test fun anAppThatStandsStillGetsNoMoreKeysAndNoneStaysDown() {
        assertFalse(series(ChildEditKeys.PASTE, takes = 6_000).run())
        assertEquals(listOf("down 113", "down 50", "up 50 at once", "up 113 at once"), sent)
    }

    @Test fun aKeyThatNobodyTookEndsTheSeries() {
        assertFalse(series(ChildEditKeys.SELECT_ALL) { it < 2 }.run())
        assertEquals(listOf("down 113", "down 29", "up 29 at once", "up 113 at once"), sent)
        sent.clear()
        assertFalse(series(ChildEditKeys.ENTER) { false }.run())
        assertEquals(listOf("down 66", "up 66 at once"), sent)
    }

    @Test fun aWindowThatIsGoneIsNoReasonToKeepAKeyDown() {
        assertTrue(runCatching { series(ChildEditKeys.PASTE) { if (it == 2) error("closed") else true }.run() }.isFailure)
        assertEquals(listOf("up 50 at once", "up 113 at once"), sent.takeLast(2))
    }
}
