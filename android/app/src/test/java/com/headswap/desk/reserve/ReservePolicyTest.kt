package com.headswap.desk.reserve

import com.headswap.desk.reserve.ReservePolicy.ADVANCE
import com.headswap.desk.reserve.ReservePolicy.ADVANCE_EVERY
import com.headswap.desk.reserve.ReservePolicy.Account
import com.headswap.desk.reserve.ReservePolicy.BREAK
import com.headswap.desk.reserve.ReservePolicy.CHECK
import com.headswap.desk.reserve.ReservePolicy.HOUR
import com.headswap.desk.reserve.ReservePolicy.GRACE
import com.headswap.desk.reserve.ReservePolicy.LOOSE
import com.headswap.desk.reserve.ReservePolicy.MAX
import com.headswap.desk.reserve.ReservePolicy.Moment
import com.headswap.desk.reserve.ReservePolicy.START
import com.headswap.desk.reserve.ReservePolicy.Trip
import com.headswap.desk.reserve.ReservePolicy.VIDEO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReservePolicyTest {
    private val start = Moment(5, HOUR, 1_000 * HOUR)
    private fun after(time: Long, m: Moment = start) = m.copy(elapsed = m.elapsed + time, wall = m.wall + time)
    /** The phone was off for a moment and has run for [up] since. */
    private fun restarted(time: Long, up: Long = 0, boot: Int = 6) = Moment(boot, up, start.wall + time)
    /** The network tells the date. */
    private fun Moment.sure() = copy(sure = true)
    private fun kept(account: Account, now: Moment) = ReservePolicy.settled(account, now) ?: account

    @Test fun theCountBeginsWithTheFirstTrip() {
        assertEquals(6 * HOUR, START)
        assertEquals(START, ReservePolicy.left(null, start))
        assertEquals(START, ReservePolicy.left(null, after(1_000 * HOUR)))
        val begun = ReservePolicy.begin(null, start)
        assertEquals(START - 2 * HOUR, ReservePolicy.left(begun, after(2 * HOUR)))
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

    @Test fun noMoreThanTwoHoursInADayBeforeAVideo() {
        assertNull("the first hours are not used yet", ReservePolicy.afterAdvance(null, start))
        assertNull("enough left", ReservePolicy.afterAdvance(Account(ADVANCE, start), start))
        val lent = ReservePolicy.afterAdvance(Account(HOUR, start), start)!!
        assertEquals(HOUR + 2 * HOUR, lent.balance)
        assertEquals(2 * HOUR, lent.owed)
        val empty = after(20 * HOUR)
        assertEquals(0L, ReservePolicy.left(lent, empty))
        assertNull(ReservePolicy.afterAdvance(lent, empty))
        assertEquals(4 * HOUR, ReservePolicy.advanceWait(lent, empty))
        val paid = ReservePolicy.afterVideo(lent, empty)
        assertEquals("paid back by a video", 0L, ReservePolicy.advanceWait(paid, empty))
        assertNull("but not needed yet", ReservePolicy.afterAdvance(paid, empty))
        assertEquals(ADVANCE, ReservePolicy.afterAdvance(paid, after(30 * HOUR))!!.owed)
        val twice = ReservePolicy.afterAdvance(lent, after(24 * HOUR))!!
        assertEquals("the first hours come only once", ADVANCE, twice.balance)
        assertEquals(4 * HOUR, twice.owed)
    }

    @Test fun theNextVideosPayTheAdvanceBack() {
        val lent = Account(0, start, ADVANCE, ADVANCE_EVERY)
        val paid = ReservePolicy.afterVideo(lent, start)
        assertEquals(4 * HOUR, paid.balance)
        assertEquals(0L, paid.owed)
        assertEquals(10 * HOUR, ReservePolicy.afterVideo(paid, start).balance)

        var account = Account(0, start, 3 * ADVANCE, ADVANCE_EVERY)
        val adds = List(3) { val before = account.balance; account = ReservePolicy.afterVideo(account, start); (account.balance - before) / HOUR }
        assertEquals("each one adds something", listOf(2L, 4L, 6L), adds)
        assertEquals(0L, account.owed)
        val part = ReservePolicy.afterVideo(Account(0, start, 3 * ADVANCE, ADVANCE_EVERY), start)
        assertEquals("a part is still owed", 24 * HOUR, ReservePolicy.advanceWait(part, start))
    }

    @Test fun aTripIsNeverCutOff() {
        assertTrue("while it runs", ReservePolicy.mayStart(running = true, showing = false, left = 0, onTheRoad = false))
        assertTrue("after a loose cable", ReservePolicy.mayStart(running = false, showing = false, left = 0, onTheRoad = true))
        assertFalse(ReservePolicy.mayStart(running = false, showing = false, left = 0, onTheRoad = false))
        assertFalse("behind a video", ReservePolicy.mayStart(running = false, showing = true, left = HOUR, onTheRoad = true))

        assertTrue(ReservePolicy.onTheRoad(Trip(start), after(BREAK - 1)))
        assertFalse(ReservePolicy.onTheRoad(Trip(start), after(BREAK)))
        assertTrue("the phone started again on the way", ReservePolicy.onTheRoad(Trip(start), restarted(HOUR / 2)))
        assertFalse(ReservePolicy.onTheRoad(null, start))
    }

    @Test fun shortStopsAreNoWayAroundTheVideo() {
        var now = start
        var trip = ReservePolicy.marked(null, HOUR, now)
        assertEquals(0L, trip.over)
        var trips = 0
        // Without any time left: a trip of a few minutes, and a stop that is just short enough.
        while (ReservePolicy.onTheRoad(trip, after(BREAK - 1, now)) && trips < 99) { trips++; now = after(BREAK - 1, now); trip = ReservePolicy.marked(trip, 0, now) }
        assertEquals("the road ends after the grace", 4, trips)
        assertTrue(trip.over >= GRACE)
        assertTrue("but a loose cable is still no new trip", ReservePolicy.onTheRoad(trip, after(LOOSE - 1, now)))
        assertFalse(ReservePolicy.onTheRoad(trip, after(LOOSE, now)))
        assertFalse("nor does a new start of the phone help", ReservePolicy.onTheRoad(trip, now.copy(boot = 6, elapsed = 0)))
        assertEquals("a video begins it anew", 0L, ReservePolicy.marked(trip, VIDEO, now).over)
        assertFalse("a date that went back proves no short stop", ReservePolicy.onTheRoad(Trip(start), restarted(-1)))
        assertFalse("nor one that was set to the end of the trip", ReservePolicy.onTheRoad(Trip(start), restarted(0, up = BREAK)))
    }

    @Test fun theDateCannotBringTimeBack() {
        // Each evening the date goes back and the phone starts again.
        var account = kept(Account(MAX, start), after(8 * HOUR))
        repeat(3) { day -> account = kept(kept(account, restarted(0, boot = 6 + day)), restarted(8 * HOUR, up = 8 * HOUR, boot = 6 + day).copy(wall = start.wall)) }
        assertEquals(0L, ReservePolicy.left(account, restarted(0, boot = 9)))
        // As soon as the network tells the date, the time in between counts as well.
        val sure = Account(MAX, start.sure())
        assertEquals(MAX - 10 * HOUR, ReservePolicy.left(sure, restarted(10 * HOUR).sure()))
    }

    @Test fun aFalseDateIsPutRight() {
        val early = Account(MAX, start.copy(wall = start.wall + 500 * HOUR))
        val right = kept(early, after(HOUR).sure())
        assertEquals("while the phone still runs", start.wall, right.at.wall)
        assertTrue(right.at.sure)
        assertEquals(MAX - 3 * HOUR, ReservePolicy.left(right, restarted(3 * HOUR).sure()))
        val late = kept(early, restarted(3 * HOUR, up = HOUR).sure())
        assertEquals("after a restart", MAX - HOUR, late.balance)
        assertEquals(MAX - 2 * HOUR, ReservePolicy.left(late, restarted(4 * HOUR).copy(boot = 7).sure()))
        // Someone whose phone had a date far ahead for a while loses nothing.
        val ahead = kept(Account(MAX, start), restarted(900 * HOUR, up = HOUR))
        assertEquals(MAX - 2 * HOUR, ReservePolicy.left(ahead, restarted(2 * HOUR, up = 2 * HOUR)))
    }

    @Test fun theWaitForAnAdvanceCannotBeShortened() {
        val lent = ReservePolicy.afterAdvance(Account(0, start), start)!!
        assertTrue("the date went ahead", ReservePolicy.advanceWait(lent, restarted(900 * HOUR)) == ADVANCE_EVERY)
        assertNull(ReservePolicy.afterAdvance(lent, restarted(900 * HOUR)))
        assertEquals("a date from the network counts", 0L, ReservePolicy.advanceWait(lent.copy(at = start.sure()), restarted(24 * HOUR).sure()))
        val day = kept(kept(lent, after(20 * HOUR)), restarted(0))
        assertEquals("so does the time the phone ran", 0L, ReservePolicy.advanceWait(day, restarted(4 * HOUR, up = 4 * HOUR)))
        // Whatever happens to the clock, there are no more than two hours before a day has passed.
        var account = lent
        var taken = 0
        repeat(12) { hour ->
            val now = restarted(hour * 1_000L * HOUR, up = HOUR, boot = 6 + hour)
            account = kept(account, now)
            ReservePolicy.afterAdvance(account, now)?.let { account = it; taken++ }
        }
        assertEquals(0, taken)
    }

    @Test fun itIsWrittenDownNowAndThen() {
        val account = Account(MAX, start)
        assertNull(ReservePolicy.settled(account, after(CHECK - 1)))
        val later = ReservePolicy.settled(account, after(CHECK))!!
        assertEquals(CHECK, later.proven)
        assertEquals("that changes nothing", MAX - HOUR, ReservePolicy.left(later, after(HOUR)))
        assertEquals("each start of the phone too", 6, ReservePolicy.settled(account, restarted(0))!!.seen.boot)
        assertFalse(ReservePolicy.behind(account, later))
        assertTrue(ReservePolicy.behind(account, kept(account, after(HOUR))))
        assertTrue(ReservePolicy.behind(account, kept(account, restarted(0))))
        assertTrue(ReservePolicy.behind(account, ReservePolicy.afterVideo(account, after(HOUR))))
        assertTrue(ReservePolicy.behind(null, account))
    }

    @Test fun theRecordBelongsToThisPhone() {
        val account = kept(ReservePolicy.afterAdvance(Account(HOUR, start.sure()), after(HOUR).sure())!!, restarted(3 * HOUR, up = 7))
        assertEquals(account, ReservePolicy.account(ReservePolicy.line(account)))
        val trip = Trip(start, 77)
        assertEquals(trip, ReservePolicy.trip(ReservePolicy.line(trip)))
        val record = ReservePolicy.sealed(account, "this phone")
        assertEquals("NewEra was installed again", account, ReservePolicy.unsealed(record, "this phone", after(9 * HOUR)))
        assertFalse("nothing in it names the phone", "this phone" in record)
        val spoiled = listOf(record to "another phone", record.replaceFirst("_${account.balance}_", "_${MAX}_") to "this phone",
            ReservePolicy.line(account) to "this phone", "" to "this phone", "1_2" to "this phone")
        for ((text, phone) in spoiled) assertEquals("$text on $phone", 0L, ReservePolicy.unsealed(text, phone, start).balance)
        assertNotEquals(record, spoiled[1].first)
        for (text in listOf(null, "", "1", "x_1", ReservePolicy.line(account) + "_1", "2" + ReservePolicy.line(account).drop(1))) assertNull(text, ReservePolicy.account(text))
        assertNull(ReservePolicy.trip("1_2"))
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
