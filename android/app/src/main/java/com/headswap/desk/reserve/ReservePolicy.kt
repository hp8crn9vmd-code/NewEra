package com.headswap.desk.reserve

import java.util.Locale

/**
 * Drive time: how long NewEra may start a connection. It runs whether or not the phone is in the car, and a video adds
 * to it. Two things matter more than the count: a trip that has begun goes on, and a day without the internet or without
 * a single video still has hours to drive. Those are lent: the next videos pay them back.
 */
internal object ReservePolicy {
    const val HOUR = 3_600_000L
    const val VIDEO = 6 * HOUR
    const val MAX = 30 * HOUR
    /** What everyone starts with, once. */
    const val START = 6 * HOUR
    /** What is lent while there is no video to watch or no internet. */
    const val ADVANCE = 2 * HOUR
    const val ADVANCE_EVERY = 24 * HOUR
    /** An advance is for those who are about to run out. */
    const val LOW = ADVANCE
    /** After a stop this long the same trip still goes on: a petrol station, a loose cable, a car that restarts. */
    const val BREAK = HOUR
    /** A trip whose end was never seen, because Android ended NewEra, counts for no longer than this. */
    const val LONGEST_TRIP = 12 * HOUR

    /** [boot] counts the starts of the phone, [elapsed] runs since the last one, [wall] is the date. */
    data class Moment(val boot: Int, val elapsed: Long, val wall: Long)

    data class Trip(val at: Moment, val open: Boolean)

    /** [balance] was true at [at]; [advance] is when hours were last lent, [owed] what of them is not paid back. */
    data class Account(val balance: Long, val at: Moment, val advance: Moment? = null, val owed: Long = 0)

    /**
     * Until the phone restarts only its own clock counts, so a changed date changes nothing. Across a restart the date is
     * all there is. If it went back, the time since the restart is what has certainly passed.
     */
    fun passed(since: Moment, now: Moment): Long =
        if (since.boot == now.boot && now.elapsed >= since.elapsed) now.elapsed - since.elapsed
        else maxOf(now.wall - since.wall, now.elapsed)

    /** Without an account the time has not begun to run. */
    fun left(account: Account?, now: Moment): Long =
        if (account == null) START else (account.balance - passed(account.at, now)).coerceIn(0L, MAX)

    fun hasRoom(left: Long) = left <= MAX - VIDEO

    fun begin(account: Account?, now: Moment) = account ?: Account(START, now)

    /** What a video adds. It pays back what is [owed], but it always adds something. */
    fun videoAdds(owed: Long) = VIDEO - owed.coerceIn(0L, VIDEO - ADVANCE)

    fun afterVideo(account: Account?, now: Moment): Account {
        val adds = videoAdds(account?.owed ?: 0L)
        val owed = (account?.owed ?: 0L) - (VIDEO - adds)
        return Account((left(account, now) + adds).coerceAtMost(MAX), now, account?.advance?.takeIf { owed > 0 }, owed)
    }

    /** How long until hours may be lent again; 0 when they are due. Once a video has paid them back, nobody waits. */
    fun advanceWait(account: Account?, now: Moment): Long =
        account?.advance?.let { (ADVANCE_EVERY - passed(it, now)).coerceIn(0L, ADVANCE_EVERY) } ?: 0L

    /** Null when nothing is due. */
    fun afterAdvance(account: Account?, now: Moment): Account? {
        val left = left(account, now)
        return if (account == null || left >= LOW || advanceWait(account, now) > 0) null
            else Account(left + ADVANCE, now, now, account.owed + ADVANCE)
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
