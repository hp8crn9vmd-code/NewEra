package com.headswap.desk.reserve

import java.util.Locale

/** SDK messages are observations, not proof of root cause. No identifiers or raw ad payloads are logged. */
internal object AdIntegrity {
    enum class Failure(val message: String) {
        NETWORK("Video unavailable · check your internet (START-NET)"),
        DNS("Reward service DNS lookup failed · try another trusted network (START-DNS)"),
        NO_FILL("No reward video available · try again later (START-NOFILL)"),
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

    enum class Stage { PREFLIGHT, DNS_CHECK, SDK_INIT, SDK_WAIT, SDK_WAIT_TIMEOUT, SDK_PRIVACY, AD_CREATE, LOAD_REQUEST, LOAD_CALLBACK, SHOW_REQUEST, SHOW_CALLBACK, LOAD_TIMEOUT, SHOW_TIMEOUT }
    enum class Network { VALIDATED, UNVERIFIED, OFFLINE, UNKNOWN }

    data class RequestEvidence(val method: String, val providerHost: String?, val httpStatus: Int?)

    /** Analyze only the SDK's existing error string. Never repeat an ad request or expose URL queries. */
    fun requestEvidence(detail: String?): RequestEvidence? {
        if (detail.isNullOrBlank()) return null
        val method = Regex("(?i)\\b(GET|POST|HEAD)\\s+https?://").find(detail)?.groupValues?.get(1)?.uppercase(Locale.ROOT)
        val url = Regex("(?i)https?://[^\\s<>\"]+").find(detail)?.value
        val host = runCatching { java.net.URI(url.orEmpty()).host?.lowercase(Locale.ROOT) }.getOrNull()
        val providerHost = host?.takeIf { h ->
            listOf("start.io", "startappservice.com", "startapp.com", "startappnetwork.com")
                .any { h == it || h.endsWith(".$it") }
        }
        // Remove URL before looking for codes: query parameters can contain numbers that are not HTTP statuses.
        val withoutUrl = detail.replace(Regex("(?i)https?://\\S+"), " ")
        val status = Regex("(?i)\\b(?:HTTP(?:/\\d(?:\\.\\d)?)?|status(?:\\s*code)?|response\\s*code)\\s*[:=]?\\s*([1-5]\\d{2})\\b")
            .find(withoutUrl)?.groupValues?.get(1)?.toIntOrNull()
            ?: if (method != null) Regex("^\\s*(?:GET|POST|HEAD)\\s+([4-5]\\d{2})\\s*$", RegexOption.IGNORE_CASE)
                .find(withoutUrl)?.groupValues?.get(1)?.toIntOrNull() else null
        if (method == null && status == null) return null
        return RequestEvidence(method ?: "HTTP", providerHost, status)
    }

    fun classify(detail: String?): Failure {
        val reason = detail.orEmpty().lowercase(Locale.ROOT).replace(Regex("[_-]+"), " ")
        // Inspect explicit HTTP status separately: no claim about account approval from HTTP alone.
        val http = requestEvidence(detail)?.httpStatus
        return when {
            http == 401 || http == 403 -> Failure.HTTP_REJECTED
            http == 429 -> Failure.HTTP_LIMIT
            http != null && http in 500..599 -> Failure.HTTP_SERVER
            http != null && http in 400..499 -> Failure.HTTP_ERROR
            listOf("invalid app id", "invalid application id", "app id is invalid", "application not found",
                "not authorized", "unauthorized", "app disabled", "app not approved", "app not found",
                "invalid publisher", "publisher disabled", "account disabled", "account suspended").any { it in reason } -> Failure.CONFIGURATION
            listOf("no fill", "no ad available", "no ads available", "no inventory", "no matching ads",
                "no ads to show", "no ad to show").any { it in reason } -> Failure.NO_FILL
            listOf("unknownhost", "unknown host", "unable to resolve host", "no address associated with hostname", "name or service not known", "getaddrinfo", "eai again", "eai nodata", "eai noname", "dns").any { it in reason } -> Failure.DNS
            listOf("network", "internet", "timeout", "timed out", "connection", "ssl", "socket", "unreachable").any { it in reason } -> Failure.NETWORK
            requestEvidence(detail)?.method?.let { it in listOf("GET", "POST", "HEAD") } == true -> Failure.REQUEST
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
            ?: candidates.firstOrNull { classify(it) !in setOf(Failure.INTERNAL, Failure.REQUEST) }
            ?: candidates.firstOrNull { classify(it) == Failure.REQUEST }
            ?: candidates.firstOrNull()
    }

    /** Correlate only a generic SDK request error to a failed lookup of the same observed host.
     * Never reinterpret explicit no-fill, account, or HTTP status evidence as a DNS problem.
     */
    fun withDnsEvidence(failure: Failure, detail: String?, dns: RewardDnsEvidence?): Failure {
        if (failure !in setOf(Failure.INTERNAL, Failure.REQUEST, Failure.NETWORK)) return failure
        if (requestEvidence(detail)?.providerHost != RewardDnsPolicy.PROVIDER_HOST) return failure
        if (requestEvidence(detail)?.httpStatus != null) return failure
        return if (dns?.provider?.failed == true) Failure.DNS else failure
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
        val exceptionType: String? = null, val sdkHint: String? = null,
        val networkFlags: String = "Unknown", val request: RequestEvidence? = null,
        val dns: RewardDnsEvidence? = null)
}
