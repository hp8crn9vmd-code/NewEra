package com.headswap.desk.reserve

import java.util.Locale

/** SDK messages are observations, not proof of root cause. No identifiers or raw ad payloads are logged. */
internal object AdIntegrity {
    enum class Failure(val message: String) {
        NETWORK("Video unavailable · check your internet (START-NET)"),
        TRANSPORT("Could not reach the reward service · try another connection (START-TRANSPORT)"),
        NO_FILL("No reward video available · try again later (START-NOFILL)"),
        SERVING_DISABLED("Reward videos are disabled by the ad service (START-DISABLED)"),
        CONFIGURATION("Reward service configuration unavailable (START-CONFIG)"),
        INITIALIZATION("Reward service could not start · restart app (START-INIT)"),
        INIT_TIMEOUT("Reward service did not become ready (START-INIT-TIMEOUT)"),
        HTTP_REJECTED("Reward request rejected by HTTP service (START-HTTP)"),
        HTTP_LIMIT("Reward requests temporarily limited (START-HTTP-LIMIT)"),
        HTTP_SERVER("Reward service temporarily unavailable (START-HTTP-SERVER)"),
        HTTP_ERROR("Reward request returned an HTTP error (START-HTTP)"),
        PRIVACY("Reward service privacy setup failed (START-PRIVACY)"),
        REQUEST("Reward video request failed (START-REQUEST)"),
        EMPTY_CALLBACK("Reward service returned no error details (START-EMPTY)"),
        INTERNAL("Video temporarily unavailable (START-CALLBACK)"),
        SHOW("Video could not be displayed (START-SHOW)"),
        TIMEOUT("Reward service timed out (START-TIMEOUT)")
    }

    enum class Stage { PREFLIGHT, SDK_INIT, SDK_WAIT, SDK_WAIT_TIMEOUT, SDK_PRIVACY, AD_CREATE, LOAD_REQUEST, LOAD_CALLBACK, SHOW_REQUEST, SHOW_CALLBACK, LOAD_TIMEOUT, SHOW_TIMEOUT }
    enum class Network { VALIDATED, UNVERIFIED, OFFLINE, UNKNOWN }

    data class RequestEvidence(val method: String, val providerHost: String?, val httpStatus: Int?)

    // Start.io 5.5.2 formats failures as "GET <uri>[, status <code>][, retry]".
    private val sdkRequest = Regex("""(?i)\b(GET|POST|HEAD)\s+(https?://\S+)""")
    private val requestUrl = Regex("""(?i)https?://\S+""")
    private val explicitStatus = Regex(
        """(?i)\b(?:HTTP(?:/\d(?:\.\d)?)?|status(?:\s*code)?|response\s*code)\s*[:=]?\s*([1-5]\d{2})\b"""
    )
    private val trailingStatus = Regex("""(?i)^\s*(GET|POST|HEAD)\s+([45]\d{2})\s*$""")

    /** Read the SDK error without exposing request paths or query strings. */
    fun requestEvidence(detail: String?): RequestEvidence? {
        if (detail.isNullOrBlank()) return null
        val request = sdkRequest.find(detail)
        val method = request?.groupValues?.get(1)?.uppercase(Locale.ROOT)
        val url = (request?.groupValues?.get(2) ?: requestUrl.find(detail)?.value)?.trimEnd(',')
        val host = runCatching { java.net.URI(url.orEmpty()).host?.lowercase(Locale.ROOT) }.getOrNull()
        val providerHost = host?.takeIf { h ->
            listOf("start.io", "startappservice.com", "startapp.com", "startappnetwork.com")
                .any { h == it || h.endsWith(".$it") }
        }
        // Remove URL before looking for codes: query parameters can contain numbers that are not HTTP statuses.
        val withoutUrl = detail.replace(requestUrl, " ")
        val status = explicitStatus.find(withoutUrl)?.groupValues?.get(1)?.toIntOrNull()
            ?: trailingStatus.matchEntire(withoutUrl)?.groupValues?.get(2)?.toIntOrNull()?.takeIf { method != null }
        if (method == null && status == null) return null
        return RequestEvidence(method ?: "HTTP", providerHost, status)
    }

    fun classify(detail: String?): Failure {
        val reason = detail.orEmpty().replace(requestUrl, " ").lowercase(Locale.ROOT).replace(Regex("[_-]+"), " ")
        // Inspect explicit HTTP status separately: no claim about account approval from HTTP alone.
        val request = requestEvidence(detail)
        val http = request?.httpStatus
        return when {
            http == 204 -> Failure.NO_FILL
            http == 401 || http == 403 -> Failure.HTTP_REJECTED
            http == 429 -> Failure.HTTP_LIMIT
            http != null && http in 500..599 -> Failure.HTTP_SERVER
            http != null && http in 400..499 -> Failure.HTTP_ERROR
            "serving ads disabled" in reason -> Failure.SERVING_DISABLED
            listOf("invalid app id", "invalid application id", "app id is invalid", "application not found",
                "not authorized", "unauthorized", "app disabled", "app not approved", "app not found",
                "invalid publisher", "publisher disabled", "account disabled", "account suspended").any { it in reason } -> Failure.CONFIGURATION
            listOf("no fill", "no ad available", "no ads available", "no inventory", "no matching ads",
                "no ads to show", "no ad to show").any { it in reason } -> Failure.NO_FILL
            listOf("network", "internet", "timeout", "timed out", "connection", "unknown host", "dns",
                "ssl", "socket", "unreachable").any { it in reason } -> Failure.NETWORK
            request?.method == "GET" && http == null && request.providerHost != null -> Failure.TRANSPORT
            else -> Failure.INTERNAL
        }
    }

    /** Some SDK versions provide the error on the request object rather than the callback object. */
    fun callback(primary: String?, fallback: String?): Failure {
        val hint = bestHint(primary, fallback)
        return if (hint.isNullOrBlank()) Failure.EMPTY_CALLBACK else classify(hint)
    }

    /** Prefer the callback carrying observable HTTP status or a classified error. */
    fun bestHint(primary: String?, fallback: String?): String? {
        val candidates = listOfNotNull(primary?.takeIf { it.isNotBlank() }, fallback?.takeIf { it.isNotBlank() })
        return candidates.firstOrNull { requestEvidence(it)?.httpStatus != null }
            ?: candidates.firstOrNull { classify(it).let { failure -> failure != Failure.INTERNAL && failure != Failure.TRANSPORT } }
            ?: candidates.firstOrNull { classify(it) == Failure.TRANSPORT }
            ?: candidates.firstOrNull()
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

    /** One ad type of the fill test. [received] is null when the SDK never answered. */
    data class FillResult(val label: String, val rewarded: Boolean, val received: Boolean?, val detail: String)

    /**
     * What a load-only fill test shows. All types use the same SDK session, app ID, consent and
     * network path, so another type arriving clears those; only reward video demand is missing.
     */
    fun fillVerdict(results: List<FillResult>): String {
        val rewarded = results.filter { it.rewarded }
        val others = results.filter { !it.rewarded }
        return when {
            results.isEmpty() -> "Fill test did not run"
            results.all { it.received == null } -> "No ad type answered: the SDK or connection did not respond"
            rewarded.any { it.received == true } -> "A reward video was received: reward demand is available now"
            others.any { it.received == true } -> "Other ad types were received with the same SDK session, app ID, " +
                "consent and connection, so these work. Start.io has no reward video for this request"
            else -> "No ad type was received: the block applies to every ad type, not only reward videos"
        }
    }

    data class Diagnostic(val stage: Stage, val failure: Failure, val network: Network,
        val exceptionType: String? = null, val sdkHint: String? = null,
        val networkFlags: String = "Unknown", val request: RequestEvidence? = null,
        val probe: TransportProbe.Result? = null)
}
