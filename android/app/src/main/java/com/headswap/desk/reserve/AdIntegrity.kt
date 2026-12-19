package com.headswap.desk.reserve

/** Diagnostic hints only; SDK errors cannot prove ad blocking. */
internal object AdIntegrity {
    enum class Failure(val message: String) {
        NETWORK("Video unavailable · check your connection or DNS settings"),
        NO_FILL("No reward video available · try again later"),
        CONFIGURATION("Reward video configuration unavailable"),
        INTERNAL("Video temporarily unavailable")
    }

    fun classify(domain: String, code: Int): Failure {
        if (domain != "com.google.android.gms.ads") return Failure.INTERNAL
        return when (code) {
            2 -> Failure.NETWORK
            3 -> Failure.NO_FILL
            1 -> Failure.CONFIGURATION
            else -> Failure.INTERNAL
        }
    }
}
