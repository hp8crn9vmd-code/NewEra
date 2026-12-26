package com.headswap.desk

import android.content.Context

internal object ReservePolicy {
    const val STEP = 6 * 3600000L
    const val MAX = 5 * STEP
    fun balance(until: Long, now: Long) = (until - now).coerceIn(0L, MAX)
    fun room(left: Long) = left in 0..(MAX - STEP)
    fun credit(left: Long) = if (room(left)) left + STEP else left.coerceIn(0L, MAX)
    fun canStart(debug: Boolean, running: Boolean, showing: Boolean, left: Long) =
        debug || running || (!showing && left > 0)
}

internal class VideoReceipt {
    private var consumed = false
    @Synchronized fun claim(): Boolean {
        if (consumed) return false
        consumed = true
        return true
    }
}

internal object DriveReserve {
    @Volatile var showing = false
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("newera_drive_hours", 0)
    fun left(c: Context) = ReservePolicy.balance(prefs(c).getLong("until", 0L), System.currentTimeMillis())
    fun allowed(c: Context) = BuildConfig.DEBUG || ReservePolicy.canStart(false, CarLifeState.running, showing, left(c))
    @Synchronized fun grant(c: Context): Boolean {
        val now = System.currentTimeMillis()
        val p = prefs(c)
        val left = ReservePolicy.balance(p.getLong("until", 0L), now)
        if (!ReservePolicy.room(left)) return false
        return p.edit().putLong("until", now + ReservePolicy.credit(left)).commit()
    }
}
