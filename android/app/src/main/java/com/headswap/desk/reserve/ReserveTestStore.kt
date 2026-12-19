package com.headswap.desk.reserve

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/**
 * Sandbox ledger for official test ads only. Never an authorization source for
 * premium features. Production requires a signed server entitlement.
 */
class ReserveTestStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("drive_reserve_test_only", Context.MODE_PRIVATE)

    private fun bootCount(): Int = Settings.Global.getInt(
        app.contentResolver, Settings.Global.BOOT_COUNT, -1
    )

    private fun remainingAt(now: Long, boot: Int): Long {
        if (boot < 0 || prefs.getInt("boot", -1) != boot) return 0
        val balance = prefs.getLong("seconds", 0)
        val anchor = prefs.getLong("anchor", -1)
        if (balance !in 0..ReservePolicy.CAPACITY_SECONDS || anchor < 0) return 0
        return ReservePolicy.offlineRemaining(balance, anchor, now)
    }

    fun remaining(): Long = synchronized(lock) {
        runCatching { remainingAt(SystemClock.elapsedRealtime(), bootCount()) }.getOrDefault(0L)
    }

    /** Distinguish unavailable storage from an empty or full test balance. */
    internal fun rechargeIssue(): String? = synchronized(lock) {
        runCatching {
            val boot = bootCount()
            if (boot < 0) return@runCatching "Reserve storage unavailable (RV-BOOT)"
            if (prefs.getStringSet("seen", emptySet()).orEmpty().size >= 10_000)
                return@runCatching "Reserve reward history is full (RV-HISTORY)"
            val seconds = remainingAt(SystemClock.elapsedRealtime(), boot)
            if (seconds > ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS)
                ReserveBlock.noSpaceMessage(seconds) else null
        }.getOrElse { "Reserve storage unavailable (RV-STORE)" }
    }

    /**
     * Called only by a completed test-ad callback, with a unique request ID
     * generated before showing the ad. Returns false on duplicate or no space.
     */
    internal fun recordTestReward(requestId: String): Boolean = synchronized(lock) {
        require(requestId.length in 1..128)
        val now = SystemClock.elapsedRealtime()
        val boot = bootCount()
        if (boot < 0) return@synchronized false
        val seen = prefs.getStringSet("seen", emptySet()).orEmpty().toMutableSet()
        if (requestId in seen || seen.size >= 10_000) return@synchronized false
        val current = remainingAt(now, boot)
        if (current > ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS) {
            return@synchronized false
        }
        seen.add(requestId)
        prefs.edit().putStringSet("seen", seen)
            .putLong("seconds", current + ReservePolicy.REWARD_SECONDS)
            .putLong("anchor", now).putInt("boot", boot).commit()
    }

    private companion object {
        val lock = Any()
    }
}
