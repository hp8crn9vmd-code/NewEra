package com.headswap.desk.dex

/** The current desktop can be ready while its optional recovery route still needs work. */
internal object DesktopActivationSetupPolicy {
    fun isReady(facts: DesktopReadinessPolicy.Facts, needs: DesktopReadinessPolicy.Requirements,
        committedPhoneActivationBlocked: Boolean): Boolean {
        if (committedPhoneActivationBlocked) return false
        val requiredFacts = facts.copy(modePending = false, recoveryNeedsVerification = false, host = facts.host || facts.hostReturns)
        return DesktopReadinessPolicy.next(requiredFacts, needs, explicit = true) == DesktopReadinessPolicy.Step.READY
    }
}
