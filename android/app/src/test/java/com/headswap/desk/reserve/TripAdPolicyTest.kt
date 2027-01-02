package com.headswap.desk.reserve

import com.headswap.desk.reserve.ReservePolicy.HOUR
import com.headswap.desk.reserve.ReservePolicy.Moment
import com.headswap.desk.reserve.TripAdPolicy.Drive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripAdPolicyTest {
    private val minute = 60_000L
    private val date = 1_800_000_000_000L
    private fun at(elapsed: Long, boot: Int = 7, wall: Long = date + elapsed) = Moment(boot, elapsed, wall)
    private val home = Drive(at(100 * HOUR), 30 * minute)
    private fun due(after: Long, drive: Drive? = home, last: Moment? = null, video: Long? = null) =
        TripAdPolicy.due(drive, last, video, at(100 * HOUR + after))

    @Test fun itComesSoonAfterADriveAndNotLater() {
        assertFalse("the connection may only have broken", due(0))
        assertFalse(due(TripAdPolicy.STANDS_MS - 1))
        assertTrue(due(TripAdPolicy.STANDS_MS))
        assertTrue(due(TripAdPolicy.SOON_MS - 1))
        assertFalse("the next drive may be about to begin", due(TripAdPolicy.SOON_MS))
    }

    @Test fun withoutADriveThereIsNone() {
        assertFalse(due(10 * minute, drive = null))
        assertFalse("a quick try", due(10 * minute, drive = home.copy(lasted = TripAdPolicy.DRIVE_MS - 1)))
        assertFalse("the phone was restarted", TripAdPolicy.due(home, null, null, at(10 * minute, boot = 8, wall = date + 101 * HOUR)))
    }

    @Test fun atMostOneADay() {
        assertFalse(due(10 * minute, last = at(100 * HOUR - 23 * HOUR)))
        assertTrue(due(10 * minute, last = at(100 * HOUR - 24 * HOUR)))
    }

    @Test fun aRestartOfThePhoneDoesNotBringTheNextOneEarlier() {
        // The phone was started again and runs for 3 hours; the drive has just ended.
        val drive = Drive(at(3 * HOUR, boot = 8, wall = date + 50 * HOUR), 30 * minute)
        val now = at(3 * HOUR + 10 * minute, boot = 8, wall = date + 50 * HOUR + 10 * minute)
        fun after(last: Long) = TripAdPolicy.due(drive, at(500 * HOUR, boot = 7, wall = date + last), null, now)
        assertFalse(after(46 * HOUR))
        assertTrue(after(26 * HOUR))
        // A date that went back: it holds the ad off until the phone has certainly run for a day.
        assertFalse(after(900 * HOUR))
        assertTrue(due(10 * minute, last = at(500 * HOUR, boot = 6, wall = date + 900 * HOUR)))
    }

    @Test fun notRightAfterAVideo() {
        assertFalse(due(10 * minute, video = 5 * minute))
        assertTrue(due(10 * minute, video = TripAdPolicy.AFTER_VIDEO_MS))
    }

    @Test fun neverUnderAFinger() {
        assertFalse(TripAdPolicy.calm(resumedAt = 10_000, touchedAt = 0, now = 12_999))
        assertFalse(TripAdPolicy.calm(resumedAt = 0, touchedAt = 10_000, now = 12_999))
        assertTrue(TripAdPolicy.calm(resumedAt = 5_000, touchedAt = 10_000, now = 13_000))
    }

    @Test fun aShortStopDoesNotMakeTwoDrives() {
        val fuel = TripAdPolicy.ended(home, at(100 * HOUR + 10 * minute), at(100 * HOUR + 14 * minute))
        assertEquals(34 * minute, fuel.lasted)
        val evening = TripAdPolicy.ended(home, at(108 * HOUR), at(108 * HOUR + 4 * minute))
        assertEquals(4 * minute, evening.lasted)
        assertEquals("before the phone was restarted", 4 * minute, TripAdPolicy.ended(home, at(HOUR, boot = 8), at(HOUR + 4 * minute, boot = 8)).lasted)
        assertEquals(4 * minute, TripAdPolicy.ended(null, at(HOUR), at(HOUR + 4 * minute)).lasted)
    }

    @Test fun whatIsKeptIsReadAgainAndNothingElse() {
        assertEquals(home, TripAdPolicy.drive(TripAdPolicy.line(home)))
        assertEquals(at(5), TripAdPolicy.moment(TripAdPolicy.line(at(5))))
        for (line in listOf(null, "", "1_2", "1_2_x", "1_2_3_4_5")) { assertNull(TripAdPolicy.moment(line)); assertNull(TripAdPolicy.drive(line)) }
    }
}
