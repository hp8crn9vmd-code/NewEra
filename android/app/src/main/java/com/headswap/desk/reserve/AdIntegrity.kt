package com.headswap.desk.reserve

/** Diagnostic hints only; SDK text does not establish the underlying cause. */
internal object AdIntegrity {
    enum class Failure(val message: String) {
        NETWORK("Video unavailable · check your internet (START-NET)"),
        NO_FILL("No reward video available · try again later (START-NOFILL)"),
        CONFIGURATION("Reward service configuration unavailable (START-CONFIG)"),
        INTERNAL("Video temporarily unavailable (START-LOAD)")
    }

    fun classify(detail: String?): Failure {
        val reason = detail.orEmpty().lowercase(java.util.Locale.ROOT)
        return when {
            "no fill" in reason || "no ad" in reason || "no inventory" in reason -> Failure.NO_FILL
            "network" in reason || "internet" in reason || "timeout" in reason ||
                "connection" in reason -> Failure.NETWORK
            "invalid app id" in reason || "invalid application id" in reason ||
                "not authorized" in reason -> Failure.CONFIGURATION
            else -> Failure.INTERNAL
        }
    }
}
