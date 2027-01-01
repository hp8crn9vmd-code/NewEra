package com.headswap.desk.dex

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopActivationSetupPolicyTest {
    private val readyHostWithPendingRecovery = DesktopReadinessPolicy.Facts(
        grants = true, audio = true, panel = true, panelUnsupported = false,
        hostRequired = true, host = true, modePending = true, recoveryNeedsVerification = true)
    private val needs = DesktopReadinessPolicy.Requirements(audio = true, panel = true)

    @Test fun currentDesktopCanConnectWhileOptionalRecoveryNeedsPreparationOrVerification() {
        assertTrue(ready())
        assertTrue(ready(facts = readyHostWithPendingRecovery.copy(modePending = false)))
    }

    @Test fun stillRequiresALiveHostWhenAndroidNeedsOne() {
        assertFalse(ready(facts = readyHostWithPendingRecovery.copy(host = false)))
        assertTrue(ready(facts = readyHostWithPendingRecovery.copy(hostRequired = false, host = false)))
    }

    @Test fun aHostThatComesBackByItselfSendsNobodyToAnActivation() {
        val between = readyHostWithPendingRecovery.copy(host = false, hostReturns = true)
        assertTrue(ready(facts = between))
        assertFalse(ready(facts = between.copy(grants = false)))
        assertFalse(ready(facts = between, blocked = true))
        // The drive itself still has to get it.
        assertEquals(DesktopReadinessPolicy.Step.RECOVER_HOST, DesktopReadinessPolicy.next(
            between.copy(modePending = false, recoveryNeedsVerification = false), needs, explicit = false))
    }

    @Test fun liveHostRequiresTheActualPermissions() {
        assertFalse(ready(facts = readyHostWithPendingRecovery.copy(grants = false)))
        assertFalse(ready(facts = readyHostWithPendingRecovery.copy(audio = false)))
        assertFalse(ready(facts = readyHostWithPendingRecovery.copy(panel = false)))
        assertTrue(ready(facts = readyHostWithPendingRecovery.copy(panel = false, panelUnsupported = true)))
    }

    @Test fun stillRequiresUsbDebuggingWhenAndroidNeedsIt() {
        assertFalse(ready(facts = readyHostWithPendingRecovery.copy(usbDebuggingMissing = true)))
    }

    @Test fun incompletePhoneBootstrapStillBlocksProjection() {
        assertFalse(ready(blocked = true))
        assertFalse(ready(facts = readyHostWithPendingRecovery.copy(modePending = false, recoveryNeedsVerification = false),
            blocked = true))
    }

    private fun ready(facts: DesktopReadinessPolicy.Facts = readyHostWithPendingRecovery,
        blocked: Boolean = false): Boolean = DesktopActivationSetupPolicy.isReady(facts, needs, blocked)
}
