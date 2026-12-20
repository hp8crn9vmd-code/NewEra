package com.headswap.desk.reserve

import java.util.Locale

/** SDK messages are observations, not proof of root cause. No identifiers or raw ad payloads are logged. */
internal object AdIntegrity {
    enum class Failure(val message: String) {
        NETWORK("Video unavailable · check your internet (START-NET)"),
        NO_FILL("No reward video available · try again later (START-NOFILL)"),
        CONFIGURATION("Reward service configuration unavailable (START-CONFIG)"),
        INITIALIZATION("Reward service could not start (START-INIT)"),
        PRIVACY("Reward service privacy setup failed (START-PRIVACY)"),
        REQUEST("Reward video request failed (START-REQUEST)"),
        EMPTY_CALLBACK("Reward service returned no error details (START-EMPTY)"),
        INTERNAL("Video temporarily unavailable (START-CALLBACK)"),
        SHOW("Video could not be displayed (START-SHOW)"),
        TIMEOUT("Reward service timed out (START-TIMEOUT)")
    }

    enum class Stage { PREFLIGHT, SDK_INIT, SDK_PRIVACY, AD_CREATE, LOAD_REQUEST, LOAD_CALLBACK, SHOW_REQUEST, SHOW_CALLBACK, LOAD_TIMEOUT, SHOW_TIMEOUT }
    enum class Network { VALIDATED, UNVERIFIED, OFFLINE, UNKNOWN }

    fun classify(detail: String?): Failure {
        val reason = detail.orEmpty().lowercase(Locale.ROOT).replace(Regex("[_-]+"), " ")
        return when {
            listOf("invalid app id", "invalid application id", "app id is invalid", "application not found",
                "not authorized", "unauthorized", "app disabled", "app not approved", "app not found",
                "invalid publisher", "publisher disabled", "account disabled", "account suspended").any { it in reason } -> Failure.CONFIGURATION
            listOf("no fill", "no ad available", "no ads available", "no inventory", "no matching ads",
                "no ads to show", "no ad to show").any { it in reason } -> Failure.NO_FILL
            listOf("network", "internet", "timeout", "timed out", "connection", "unknown host", "dns",
                "ssl", "socket", "unreachable").any { it in reason } -> Failure.NETWORK
            else -> Failure.INTERNAL
        }
    }

    /** Some SDK versions provide the error on the request object rather than the callback object. */
    fun callback(primary: String?, fallback: String?): Failure {
        val first = classify(primary)
        if (first != Failure.INTERNAL) return first
        val second = classify(fallback)
        if (second != Failure.INTERNAL) return second
        return if (primary.isNullOrBlank() && fallback.isNullOrBlank()) Failure.EMPTY_CALLBACK else Failure.INTERNAL
    }

    /** A bounded, local-only human-readable hint. Redact links, email addresses, long IDs and IPs. */
    fun diagnosticHint(detail: String?): String? {
        if (detail.isNullOrBlank()) return null
        return detail.take(1024)
            .replace(Regex("(?i)https?://\\S+|[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}"), "[redacted]")
            .replace(Regex("(?i)\\b[0-9a-f]{8}-[0-9a-f-]{27,}\\b"), "[redacted]")
            .replace(Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b"), "[redacted]")
            .replace(Regex("(?i)\\b[a-z0-9_+=/-]{16,}\\b"), "[redacted]")
            .replace(Regex("\\d{5,}"), "[redacted]")
            .replace(Regex("[\\p{Cntrl}\\s]+"), " ")
            .trim().take(160).ifBlank { null }
    }

    data class Diagnostic(val stage: Stage, val failure: Failure, val network: Network,
        val exceptionType: String? = null, val sdkHint: String? = null)
}
