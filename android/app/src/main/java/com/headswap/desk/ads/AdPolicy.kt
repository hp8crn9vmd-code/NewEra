package com.headswap.desk.ads

/**
 * When ads may appear. Safety first: never while a car session runs or is being set up, never during
 * initial setup, and only after the app has proven useful for a while.
 */
object AdPolicy {
    const val DAY_MS = 24L * 60 * 60 * 1000

    class Context(
        /** CarLife is running or starting: the user is in or at the car. */
        val carActive: Boolean,
        /** The home page is on screen (not settings, not the setup wizard). */
        val homeVisible: Boolean,
        /** The "Setup incomplete" card is shown. */
        val setupIncomplete: Boolean,
        val installedAtMs: Long,
        val nowMs: Long,
        val today: String,
    ) {
        val daysSinceInstall: Long get() = ((nowMs - installedAtMs).coerceAtLeast(0)) / DAY_MS
    }

    /** Home slots to fill now, in screen order. */
    fun homeSlots(cfg: AdConfig?, c: Context): List<AdSlot> {
        if (cfg == null || !cfg.enabled || c.carActive || !c.homeVisible || c.setupIncomplete) return emptyList()
        val days = c.daysSinceInstall
        if (days < cfg.quietDays) return emptyList()
        val allowed = if (days < cfg.fullDays) listOf(AdSlot.HERO) else listOf(AdSlot.HERO, AdSlot.BOTTOM)
        return allowed.filter { cfg.unitFor(it, c.today) != null }
    }

    /** Whether to show the full-screen ad after the user turned on "Connect automatically". */
    fun fullscreen(cfg: AdConfig?, c: Context, lastShownMs: Long): Boolean {
        if (cfg == null || !cfg.enabled || c.carActive || c.setupIncomplete) return false
        if (c.daysSinceInstall < cfg.quietDays) return false
        if (cfg.unitFor(AdSlot.FULLSCREEN, c.today) == null) return false
        return c.nowMs - lastShownMs >= cfg.fullscreenEveryHours * 60L * 60 * 1000
    }

    const val UNLOCK_MS = 7 * DAY_MS

    /**
     * Whether turning on "Connect automatically" first asks for the sponsor screen. Never when ads are off,
     * during the quiet days, in the car or during setup, or while an earlier unlock is still running.
     */
    fun autoConnectNeedsUnlock(cfg: AdConfig?, c: Context, unlockedUntilMs: Long): Boolean {
        if (cfg == null || !cfg.enabled || c.carActive || c.setupIncomplete) return false
        if (c.daysSinceInstall < cfg.quietDays) return false
        if (cfg.unitFor(AdSlot.FULLSCREEN, c.today) == null) return false
        // An unlock that ends more than 7 days from now means the phone's clock was set back: not valid.
        return c.nowMs >= unlockedUntilMs || unlockedUntilMs - c.nowMs > UNLOCK_MS
    }
}
