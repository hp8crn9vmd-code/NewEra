package com.headswap.desk.reserve

import com.headswap.desk.reserve.ReservePolicy.HOUR
import com.headswap.desk.reserve.ReservePolicy.Moment

/**
 * When an ad may fill the screen of the phone: soon after a drive, when nobody can be driving any more, and at most once a
 * day. Whoever opens NewEra to connect to the car is never stopped by it.
 */
internal object TripAdPolicy {
    /** A loose cable or a quick try in the garage is no drive. */
    const val DRIVE_MS = 10 * 60_000L
    /** A connection that broke on the road is back long before, or the person is looking for it. */
    const val STANDS_MS = 5 * 60_000L
    /** Later the next drive may be the reason why NewEra is opened. */
    const val SOON_MS = 2 * HOUR
    const val EVERY_MS = 24 * HOUR
    /** Whoever has just watched a video has seen enough. */
    const val AFTER_VIDEO_MS = HOUR
    /** An ad that opens under a finger is tapped by mistake. */
    const val CALM_MS = 3_000L

    data class Drive(val ended: Moment, val lasted: Long)

    /** A drive with a short stop in it, for fuel or because of a loose cable, is one drive. */
    fun ended(before: Drive?, began: Moment, now: Moment): Drive {
        val one = before != null && ran(before.ended, began)?.let { it < HOUR } == true
        return Drive(now, (ran(began, now) ?: 0L) + if (one) before!!.lasted else 0L)
    }

    /** [last]: the last ad of this kind. [video]: how long ago a video was watched, null for none. */
    fun due(drive: Drive?, last: Moment?, video: Long?, now: Moment): Boolean {
        val since = drive?.let { ran(it.ended, now) } ?: return false // A phone that was restarted knows of no drive.
        return drive.lasted >= DRIVE_MS && since in STANDS_MS until SOON_MS && (last == null || passed(last, now) >= EVERY_MS) &&
            (video == null || video >= AFTER_VIDEO_MS)
    }

    fun calm(resumedAt: Long, touchedAt: Long, now: Long) = now - maxOf(resumedAt, touchedAt) >= CALM_MS

    /** Null across a restart of the phone. */
    private fun ran(since: Moment, now: Moment) = (now.elapsed - since.elapsed).takeIf { since.boot == now.boot && it >= 0 }
    /** Across a restart the date has to do. One that went back must not hold the ad off for ever. */
    private fun passed(since: Moment, now: Moment) = ran(since, now) ?: maxOf(now.wall - since.wall, now.elapsed)

    /** One line for the phone's memory: numbers only. */
    fun line(m: Moment) = "${m.boot}_${m.elapsed}_${m.wall}"
    fun line(d: Drive) = "${line(d.ended)}_${d.lasted}"
    fun moment(line: String?): Moment? = numbers(line, 3)?.let { Moment(it[0].toInt(), it[1], it[2]) }
    fun drive(line: String?): Drive? = numbers(line, 4)?.let { Drive(Moment(it[0].toInt(), it[1], it[2]), it[3]) }
    private fun numbers(line: String?, size: Int) = line?.split('_')?.map { it.toLongOrNull() ?: return null }?.takeIf { it.size == size }
}
