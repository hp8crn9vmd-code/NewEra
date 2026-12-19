package com.headswap.desk.dex

/** How often the connection screen re-reads service state. */
internal object DesktopRefreshPolicy {
    const val TRANSITIONAL_MS = 500L
    const val STEADY_MS = 1_000L

    fun delayMs(transitional: Boolean): Long = if (transitional) TRANSITIONAL_MS else STEADY_MS
}
