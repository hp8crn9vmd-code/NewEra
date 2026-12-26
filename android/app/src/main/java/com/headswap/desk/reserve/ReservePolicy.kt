package com.headswap.desk.reserve

import java.util.Locale

/**
 * Drive time: how long NewEra may start a connection. It runs whether or not the phone is in the car, and a video adds
 * to it. Two things matter more than the count: a trip that has begun goes on, and a day without a single video to watch
 * still has hours to drive.
 */
internal object ReservePolicy {
    const val HOUR = 3_600_000L
    const val VIDEO = 6 * HOUR
    const val MAX = 30 * HOUR
    /** What everyone starts with, and what is given once a day while there is no video to watch. */
    const val FREE = 6 * HOUR
    const val FREE_EVERY = 24 * HOUR
    /** Free hours are for those who are about to run out. */
    const val LOW = VIDEO
    /** After a stop this long the same trip still goes on: a petrol station, a loose cable, a car that restarts. */
    const val BREAK = HOUR
    /** A trip whose end was never seen, because Android ended NewEra, counts for no longer than this. */
    const val LONGEST_TRIP = 12 * HOUR

    /** [boot] counts the starts of the phone, [elapsed] runs since the last one, [wall] is the date. */
    data class Moment(val boot: Int, val elapsed: Long, val wall: Long)

    data class Trip(val at: Moment, val open: Boolean)

    /** [balance] was true at [at]; [free] is when hours were last given for want of a video. */
    data class Account(val balance: Long, val at: Moment, val free: Moment? = null)

    /**
     * Until the phone restarts only its own clock counts, so a changed date changes nothing. Across a restart the date is
     * all there is. If it went back, the time since the restart is what has certainly passed.
     */
    fun passed(since: Moment, now: Moment): Long =
        if (since.boot == now.boot && now.elapsed >= since.elapsed) now.elapsed - since.elapsed
        else maxOf(now.wall - since.wall, now.elapsed)

    /** Without an account the time has not begun to run. */
    fun left(account: Account?, now: Moment): Long =
        if (account == null) FREE else (account.balance - passed(account.at, now)).coerceIn(0L, MAX)

    fun hasRoom(left: Long) = left <= MAX - VIDEO

    fun begin(account: Account?, now: Moment) = account ?: Account(FREE, now)

    fun afterVideo(account: Account?, now: Moment) = Account((left(account, now) + VIDEO).coerceAtMost(MAX), now, account?.free)

    /** How long until free hours may be given again; 0 when they are due. */
    fun freeWait(account: Account?, now: Moment): Long =
        account?.free?.let { (FREE_EVERY - passed(it, now)).coerceIn(0L, FREE_EVERY) } ?: 0L

    /** Null when nothing is due. */
    fun afterFree(account: Account?, now: Moment): Account? {
        val left = left(account, now)
        return if (left >= LOW || freeWait(account, now) > 0) null else Account(left + FREE, now, now)
    }

    fun onTheRoad(trip: Trip?, now: Moment) = trip != null && passed(trip.at, now) < if (trip.open) LONGEST_TRIP else BREAK

    fun mayStart(running: Boolean, showing: Boolean, left: Long, onTheRoad: Boolean) = running || !showing && (left > 0 || onTheRoad)

    /** "11:42:07". The last second is still shown as one. */
    fun clock(left: Long): String {
        val seconds = (left + 999) / 1000
        return "%d:%02d:%02d".format(Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)
    }

    /** "11 h 42 min". The last minute is still shown as one. */
    fun text(left: Long): String {
        val minutes = (left + 59_999) / 60_000
        val hours = minutes / 60
        return when {
            hours == 0L -> "$minutes min"
            minutes % 60 == 0L -> "$hours h"
            else -> "$hours h ${minutes % 60} min"
        }
    }
}
