package com.headswap.desk.reserve

import java.net.InetAddress

/** A local observation, not a verdict about a publisher account or ad inventory. */
internal enum class RewardDnsState {
    RESOLVED, NXDOMAIN, NO_ADDRESS, LOCAL_ONLY, RCODE_ERROR,
    SYSTEM_ERROR, PARSE_ERROR, TIMEOUT, SKIPPED, NETWORK_CHANGED
}

internal data class RewardDnsAnswer(val state: RewardDnsState, val rcode: Int? = null) {
    val label: String get() = state.name + (rcode?.let { " (rcode=$it)" } ?: "")
    val failed: Boolean get() = state !in setOf(RewardDnsState.RESOLVED, RewardDnsState.SKIPPED, RewardDnsState.NETWORK_CHANGED)
}

internal data class RewardDnsEvidence(
    val provider: RewardDnsAnswer,
    val control: RewardDnsAnswer = RewardDnsAnswer(RewardDnsState.SKIPPED)
) {
    val comparison: String get() = when {
        provider.state == RewardDnsState.NETWORK_CHANGED -> "Network changed during check"
        provider.state == RewardDnsState.SKIPPED -> "DNS check unavailable"
        provider.state == RewardDnsState.RESOLVED -> "Provider address resolved; not an ad response"
        provider.failed && control.state == RewardDnsState.RESOLVED -> "Provider lookup failed while control resolved"
        provider.failed && control.failed -> "Both provider and control lookups failed"
        else -> "Provider lookup did not resolve; control inconclusive"
    }
}

internal object RewardDnsPolicy {
    const val PROVIDER_HOST = "sdk-exchange.startappservice.com"
    const val CONTROL_HOST = "example.com"

    fun answer(addresses: List<InetAddress>, rcode: Int): RewardDnsAnswer {
        if (rcode == 3) return RewardDnsAnswer(RewardDnsState.NXDOMAIN, rcode)
        if (rcode != 0) return RewardDnsAnswer(RewardDnsState.RCODE_ERROR, rcode)
        if (addresses.isEmpty()) return RewardDnsAnswer(RewardDnsState.NO_ADDRESS, rcode)
        if (addresses.all(::local)) return RewardDnsAnswer(RewardDnsState.LOCAL_ONLY, rcode)
        return RewardDnsAnswer(RewardDnsState.RESOLVED, rcode)
    }

    private fun local(ip: InetAddress): Boolean {
        val bytes = ip.address
        val uniqueLocalV6 = bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc
        return ip.isAnyLocalAddress || ip.isLoopbackAddress || ip.isLinkLocalAddress ||
            ip.isSiteLocalAddress || ip.isMulticastAddress || uniqueLocalV6
    }
}
