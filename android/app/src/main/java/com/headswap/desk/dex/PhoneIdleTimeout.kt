package com.headswap.desk.dex

/** Only used while the desktop is actively delivered to CarLife. */
internal enum class PhoneIdleTimeout(val label: String) {
    TEN_SECONDS("10 seconds"),
    THIRTY_SECONDS("30 seconds"),
    ONE_MINUTE("1 minute"),
    FIVE_MINUTES("5 minutes"),
    SYSTEM("Same as phone");

    fun effectiveMs(systemTimeoutMs: Long): Long = when (this) {
        TEN_SECONDS -> 10_000L
        THIRTY_SECONDS -> 30_000L
        ONE_MINUTE -> 60_000L
        FIVE_MINUTES -> 300_000L
        SYSTEM -> systemTimeoutMs
    }

    companion object {
        fun restore(saved: String?): PhoneIdleTimeout = entries.firstOrNull { it.name == saved } ?: TEN_SECONDS
    }
}
