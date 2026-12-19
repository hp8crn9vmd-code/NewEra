package com.headswap.desk.reserve

/**
 * Pure accounting for a verified entitlement snapshot.
 * All timestamps are trusted server epoch seconds, never device wall time.
 * The backend must atomically deduplicate reward transaction IDs before granting.
 */
object ReservePolicy {
    const val REWARD_SECONDS = 43_200L
    const val CAPACITY_SECONDS = 216_000L

    fun remaining(expiresAt: Long, trustedNow: Long): Long {
        require(trustedNow >= 0 && expiresAt >= 0)
        return if (expiresAt <= trustedNow) 0 else
            (expiresAt - trustedNow).coerceAtMost(CAPACITY_SECONDS)
    }

    fun canRecharge(expiresAt: Long, trustedNow: Long): Boolean =
        remaining(expiresAt, trustedNow) <= CAPACITY_SECONDS - REWARD_SECONDS

    /** Accounting preview only. Never grants or persists a production entitlement. */
    fun previewReward(expiresAt: Long, trustedNow: Long): Long? {
        if (!canRecharge(expiresAt, trustedNow)) return null
        return remaining(expiresAt, trustedNow) + REWARD_SECONDS
    }

    /** Conservative offline countdown within the same monotonic clock epoch. */
    fun offlineRemaining(initialSeconds: Long, anchorElapsedMs: Long, nowElapsedMs: Long): Long {
        require(initialSeconds in 0..CAPACITY_SECONDS && anchorElapsedMs >= 0 && nowElapsedMs >= 0)
        if (nowElapsedMs < anchorElapsedMs) return 0
        val elapsedMs = nowElapsedMs - anchorElapsedMs
        val elapsedSeconds = elapsedMs / 1000 + if (elapsedMs % 1000 == 0L) 0 else 1
        return (initialSeconds - elapsedSeconds).coerceAtLeast(0)
    }
}
