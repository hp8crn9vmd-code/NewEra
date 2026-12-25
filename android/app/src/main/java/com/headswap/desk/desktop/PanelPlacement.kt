package com.headswap.desk.desktop

/** Unknown task state can result from ActivityManager overload. It never grants input, media or
 * foreground authorization; it only keeps a previously observed, still-owned window alive. */
internal object PanelPlacement {
    fun lost(confirmed: Boolean, state: Int?, leaseAlive: Boolean, initialDeadlineReached: Boolean): Boolean {
        if (!leaseAlive) return true
        return if (confirmed) state == 0 else initialDeadlineReached && state != 2
    }

    fun pollDelay(confirmed: Boolean, state: Int?, previous: Long): Long = when {
        !confirmed -> 300L
        state == 1 || state == 2 -> 1_000L
        else -> (previous * 2).coerceIn(1_000L, 5_000L)
    }
}

/** A launch that Android accepted does not prove that the app is on the car screen. */
internal object AppPlacement {
    enum class Step { OPENED, WAIT, OTHER_WAY, FAILED }

    const val POLL_MS = 200L
    const val PATIENCE_MS = 2_500L

    /** [state] of the app on the car screen: 2 in front, 1 under a page of another app (a sign-in, for
     * example), 0 not there, anything else unknown. An unknown state never hides an app that may be there. */
    fun step(state: Int?, waitedMs: Long, lastWay: Boolean): Step = when {
        state == 2 -> Step.OPENED
        waitedMs < PATIENCE_MS -> Step.WAIT
        state != 0 -> Step.OPENED
        lastWay -> Step.FAILED
        else -> Step.OTHER_WAY
    }
}

/** What is in front while a launcher with its own app pages is selected. */
internal object DashboardTarget {
    /**
     * [wanted]: the launcher asked to show the app area. [appOpen]: an app is there, not the app list of
     * Android Desktop. [ownPages]: the launcher has an app list of its own, so the other one would only
     * confuse. [openingBehind]: the new app is not there yet, and the launcher was in front.
     */
    fun visible(wanted: Boolean, appOpen: Boolean, ownPages: Boolean, openingBehind: Boolean): Boolean =
        wanted && !openingBehind && (appOpen || !ownPages)
}
