package com.headswap.desk.desktop

/**
 * When the bar of NewEra makes room for an app. A film that goes to the whole screen hides the bars of the system, and
 * the bar of the car screen belongs to them. An app that never showed those bars is no such film: a game or a map would
 * take the way back from the driver, so there the bar stays until the driver sends it away by hand.
 */
internal class FullscreenRoom {
    /** The app has the whole car screen. */
    var full = false
        private set
    private var byHand = false
    /** This app showed the bars of the system since it was opened. */
    private var barsSeen = false
    /** The driver took the bar back. It stays until the app itself leaves the whole screen. */
    private var kept = false
    private var looks = 0
    private var changedAt = Long.MIN_VALUE / 2

    /** Another app, or none. */
    fun reset() { full = false; byHand = false; barsSeen = false; kept = false; looks = 0 }

    /** The driver chose. */
    fun choose(on: Boolean, now: Long) {
        full = on; byHand = on; kept = !on; looks = 0; changedAt = now
    }

    /**
     * One look at the page in front. [fullscreen]: it hides the bars of the system, null if Android does not tell.
     * @return whether [full] has changed
     */
    fun look(fullscreen: Boolean?, now: Long): Boolean {
        val before = full
        when (fullscreen) {
            true -> if (++looks >= LOOKS && barsSeen && !kept) full = true
            false -> {
                looks = 0
                // With another size the app builds its page again, and may show the bars for a moment.
                if (now - changedAt >= SETTLE_MS) { barsSeen = true; kept = false; if (!byHand) full = false }
            }
            null -> { looks = 0; if (!byHand) full = false }
        }
        if (full != before) changedAt = now
        return full != before
    }

    companion object {
        const val POLL_MS = 500L
        private const val LOOKS = 2
        private const val SETTLE_MS = 1_500L
    }
}
