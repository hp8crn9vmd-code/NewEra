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
    /** After this long without any time left only a stop up to [LOOSE] is still the same trip. One that is not interrupted never ends. */
    const val GRACE = 3 * HOUR
    const val LOOSE = HOUR / 6
    /** How often it is written down that time has passed. */
    const val CHECK = HOUR / 12

    /** [boot] counts the starts of the phone, [elapsed] runs since the last one, [wall] is the date. It is [sure] if the network said it. */
    data class Moment(val boot: Int, val elapsed: Long, val wall: Long, val sure: Boolean = false)

    /** The last sign of a trip, and how long it has gone on without any time left. */
    data class Trip(val seen: Moment, val over: Long = 0)

    /**
     * [balance] was true at [at]. [owed] was lent and is not paid back, and [wait] is how long from [at] on nothing more is
     * lent. [proven] has certainly passed between [at] and [seen], whatever the date said and however often the phone started.
     */
    data class Account(val balance: Long, val at: Moment, val owed: Long = 0, val wait: Long = 0, val proven: Long = 0, val seen: Moment = at)

    private fun sameRun(since: Moment, now: Moment) = since.boot == now.boot && now.elapsed >= since.elapsed
    /** What the clock of the phone alone can tell. Nobody can change it. */
    private fun ran(since: Moment, now: Moment) = if (sameRun(since, now)) now.elapsed - since.elapsed else now.elapsed

    /** The time that has certainly passed since the account was right. A changed date adds nothing to it. */
    private fun certain(account: Account, now: Moment): Long {
        if (sameRun(account.at, now)) return now.elapsed - account.at.elapsed
        val run = account.proven + ran(account.seen, now)
        return if (account.at.sure && now.sure) maxOf(run, now.wall - account.at.wall) else run
    }

    /**
     * Until the phone restarts only its own clock counts, so a changed date changes nothing. Across a restart the date
     * counts too. If it went back, what has certainly passed is taken off all the same.
     */
    private fun passed(account: Account, now: Moment): Long =
        if (sameRun(account.at, now)) certain(account, now) else maxOf(certain(account, now), now.wall - account.at.wall)

    /** Without an account the time has not begun to run. */
    fun left(account: Account?, now: Moment): Long =
        if (account == null) START else (account.balance - passed(account, now)).coerceIn(0L, MAX)

    fun hasRoom(left: Long) = left <= MAX - VIDEO

    fun begin(account: Account?, now: Moment) = account ?: Account(START, now)

    /** What a video adds. It pays back what is [owed], but it always adds something. */
    fun videoAdds(owed: Long) = VIDEO - owed.coerceIn(0L, VIDEO - ADVANCE)

    fun afterVideo(account: Account?, now: Moment): Account {
        val adds = videoAdds(account?.owed ?: 0L)
        val owed = (account?.owed ?: 0L) - (VIDEO - adds)
        return Account((left(account, now) + adds).coerceAtMost(MAX), now, owed, if (owed > 0) advanceWait(account, now) else 0L)
    }

    /** How long until hours may be lent again; 0 when they are due. Once a video has paid them back, nobody waits. */
    fun advanceWait(account: Account?, now: Moment): Long =
        if (account == null || account.wait == 0L) 0L else (account.wait - certain(account, now)).coerceIn(0L, ADVANCE_EVERY)

    /** Null when nothing is due. */
    fun afterAdvance(account: Account?, now: Moment): Account? {
        val left = left(account, now)
        return if (account == null || left >= LOW || advanceWait(account, now) > 0) null
            else Account(left + ADVANCE, now, account.owed + ADVANCE, ADVANCE_EVERY)
    }

    /**
     * What has to be written down now, or null. The passed time is kept every few minutes and at each start of the phone,
     * so a restart takes nothing back. As soon as the network tells the date, a wrong one in the account is put right.
     */
    fun settled(account: Account, now: Moment): Account? {
        val dated = when {
            !now.sure || account.at.sure -> account
            sameRun(account.at, now) -> account.copy(at = account.at.copy(wall = now.wall - (now.elapsed - account.at.elapsed), sure = true))
            account.at.wall > now.wall -> Account(left(account, now), now, account.owed, advanceWait(account, now))
            else -> account
        }
        val due = !sameRun(dated.seen, now) || now.elapsed - dated.seen.elapsed >= CHECK
        return (if (due) dated.copy(proven = certain(dated, now), seen = now) else dated).takeIf { it != account }
    }

    /** Across a restart only the date tells how long the stop was. One that went back proves nothing, and it does not help for ever. */
    fun onTheRoad(trip: Trip?, now: Moment): Boolean = when {
        trip == null -> false
        sameRun(trip.seen, now) -> now.elapsed - trip.seen.elapsed < if (trip.over < GRACE) BREAK else LOOSE
        else -> trip.over < GRACE && now.wall >= trip.seen.wall && maxOf(now.wall - trip.seen.wall, now.elapsed) < BREAK
    }

    /** The trip begins, goes on or ends now. */
    fun marked(trip: Trip?, left: Long, now: Moment) = if (left > 0 || trip == null) Trip(now) else Trip(now, trip.over + ran(trip.seen, now))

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

    private const val FORM = 1L
    /** One line for the phone's memory: numbers only. */
    fun line(a: Account): String = listOf(FORM, a.balance, a.owed, a.wait, a.proven).plus(numbers(a.at)).plus(numbers(a.seen)).joinToString("_")
    private fun numbers(m: Moment) = listOf(m.boot.toLong(), m.elapsed, m.wall, if (m.sure) 1L else 0L)

    /** Null for anything that [line] did not write. */
    fun account(line: String?): Account? {
        val n = numbers(line)?.takeIf { it.size == 13 && it[0] == FORM } ?: return null
        return Account(n[1].coerceIn(0L, MAX), moment(n, 5), n[2].coerceAtLeast(0L), n[3].coerceIn(0L, ADVANCE_EVERY), n[4].coerceAtLeast(0L), moment(n, 9))
    }

    fun line(t: Trip): String = (listOf(t.over) + numbers(t.seen)).joinToString("_")
    fun trip(line: String?): Trip? = numbers(line)?.takeIf { it.size == 5 }?.let { Trip(moment(it, 1), it[0]) }

    private fun numbers(line: String?) = line?.split('_')?.map { it.toLongOrNull() ?: return null }
    private fun moment(n: List<Long>, at: Int) = Moment(n[at].toInt(), n[at + 1], n[at + 2], n[at + 3] == 1L)

    /**
     * What stands outside NewEra carries a [seal] made with a number only this phone has: a line from another phone, or a
     * changed one, is not taken. It proves only that the first hours were used.
     */
    fun sealed(account: Account, phone: String) = line(account).let { "$it.${seal(it, phone)}" }
    fun unsealed(record: String, phone: String, now: Moment): Account {
        val line = record.substringBeforeLast('.')
        return account(line)?.takeIf { record == "$line.${seal(line, phone)}" } ?: Account(0L, now)
    }
    /** Whether the record outside says something else. That only more time has passed is worth writing now and then. */
    fun behind(record: Account?, account: Account): Boolean = record == null || record.copy(proven = 0, seen = record.at) != account.copy(proven = 0, seen = account.at) ||
        !sameRun(record.seen, account.seen) || ran(record.seen, account.seen) >= HOUR
    private fun seal(line: String, phone: String) = java.security.MessageDigest.getInstance("SHA-256").digest("$line $phone".toByteArray())
        .take(8).joinToString("") { "%02x".format(it) }
}
