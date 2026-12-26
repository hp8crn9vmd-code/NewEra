package com.headswap.desk.reserve

import com.headswap.desk.reserve.ReservePolicy.Account
import com.headswap.desk.reserve.ReservePolicy.BREAK
import com.headswap.desk.reserve.ReservePolicy.FREE
import com.headswap.desk.reserve.ReservePolicy.HOUR
import com.headswap.desk.reserve.ReservePolicy.LONGEST_TRIP
import com.headswap.desk.reserve.ReservePolicy.MAX
import com.headswap.desk.reserve.ReservePolicy.Moment
import com.headswap.desk.reserve.ReservePolicy.Trip
import com.headswap.desk.reserve.ReservePolicy.VIDEO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReservePolicyTest {
    private val start = Moment(5, HOUR, 1_000 * HOUR)
    private fun after(time: Long, m: Moment = start) = m.copy(elapsed = m.elapsed + time, wall = m.wall + time)
    /** The phone was off for a moment and has run for [up] since. */
    private fun restarted(time: Long, up: Long = 0) = Moment(6, up, start.wall + time)

    @Test fun theCountBeginsWithTheFirstTrip() {
        assertEquals(FREE, ReservePolicy.left(null, start))
        assertEquals(FREE, ReservePolicy.left(null, after(1_000 * HOUR)))
        val begun = ReservePolicy.begin(null, start)
        assertEquals(FREE - 2 * HOUR, ReservePolicy.left(begun, after(2 * HOUR)))
        assertEquals("a later trip starts nothing anew", begun, ReservePolicy.begin(begun, after(HOUR)))
    }

    @Test fun fiveVideosFillIt() {
        var account = Account(0, start)
        repeat(5) { assertTrue(ReservePolicy.hasRoom(ReservePolicy.left(account, start))); account = ReservePolicy.afterVideo(account, start) }
        assertEquals(MAX, account.balance)
        assertFalse(ReservePolicy.hasRoom(account.balance))
        assertFalse(ReservePolicy.hasRoom(MAX - VIDEO + 1))
        assertEquals("a video that was begun in time is never lost, and never more than full", MAX, ReservePolicy.afterVideo(account, after(HOUR)).balance)
    }

    @Test fun aChangedDateChangesNothingUntilTheRestart() {
        val account = Account(MAX, start)
        assertEquals(MAX - HOUR, ReservePolicy.left(account, after(HOUR).copy(wall = 0)))
        assertEquals(MAX - HOUR, ReservePolicy.left(account, after(HOUR).copy(wall = 9_000 * HOUR)))
    }

    @Test fun aRestartCountsTheTimeInBetween() {
        val account = Account(MAX, start)
        assertEquals(MAX - 3 * HOUR, ReservePolicy.left(account, restarted(3 * HOUR)))
        assertEquals("the date went back", MAX - HOUR, ReservePolicy.left(account, restarted(-50 * HOUR, up = HOUR)))
        assertEquals("a phone that does not count its starts", MAX - 3 * HOUR,
            ReservePolicy.left(Account(MAX, start.copy(boot = -1)), restarted(3 * HOUR).copy(boot = -1)))
        assertEquals(0L, ReservePolicy.left(account, restarted(31 * HOUR)))
    }

    @Test fun freeHoursOnceADayAndOnlyWhenTheyAreNeeded() {
        assertNull(ReservePolicy.afterFree(null, start))
        assertNull("enough left", ReservePolicy.afterFree(Account(VIDEO, start), start))
        val given = ReservePolicy.afterFree(Account(HOUR, start), start)!!
        assertEquals(HOUR + FREE, given.balance)
        val empty = after(20 * HOUR)
        assertEquals(0L, ReservePolicy.left(given, empty))
        assertNull(ReservePolicy.afterFree(given, empty))
        assertEquals(4 * HOUR, ReservePolicy.freeWait(given, empty))
        val video = ReservePolicy.afterVideo(given, empty)
        assertEquals("a video does not move the day", 4 * HOUR, ReservePolicy.freeWait(video, empty))
        assertEquals(FREE, ReservePolicy.afterFree(given, after(24 * HOUR))!!.balance)
    }

    @Test fun aTripIsNeverCutOff() {
        assertTrue("while it runs", ReservePolicy.mayStart(running = true, showing = false, left = 0, onTheRoad = false))
        assertTrue("after a loose cable", ReservePolicy.mayStart(running = false, showing = false, left = 0, onTheRoad = true))
        assertFalse(ReservePolicy.mayStart(running = false, showing = false, left = 0, onTheRoad = false))
        assertFalse("behind a video", ReservePolicy.mayStart(running = false, showing = true, left = HOUR, onTheRoad = true))

        val ended = Trip(start, open = false)
        assertTrue(ReservePolicy.onTheRoad(ended, after(BREAK - 1)))
        assertFalse(ReservePolicy.onTheRoad(ended, after(BREAK)))
        val lost = Trip(start, open = true)
        assertTrue("Android ended NewEra on the way", ReservePolicy.onTheRoad(lost, restarted(3 * HOUR)))
        assertFalse(ReservePolicy.onTheRoad(lost, after(LONGEST_TRIP)))
        assertFalse(ReservePolicy.onTheRoad(null, start))
    }

    @Test fun timeInWords() {
        assertEquals("11 h 42 min", ReservePolicy.text(11 * HOUR + 42 * 60_000L))
        assertEquals("12 h", ReservePolicy.text(12 * HOUR))
        assertEquals("11:42:07", ReservePolicy.clock(11 * HOUR + 42 * 60_000L + 6_001))
        assertEquals("6:00:00", ReservePolicy.clock(6 * HOUR))
        assertEquals("the last second is still one", "0:00:01", ReservePolicy.clock(1))
        assertEquals("0:00:00", ReservePolicy.clock(0))
        assertEquals("1 h", ReservePolicy.text(HOUR - 1))
        assertEquals("1 min", ReservePolicy.text(1))
        assertEquals("0 min", ReservePolicy.text(0))
    }
}
