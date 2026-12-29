package com.headswap.desk.dex

import com.headswap.desk.dex.InitialSetupStatusPolicy.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialSetupStatusPolicyTest {
    @Test fun everythingReadyCompletesSetupWithoutTappingFinish() {
        val missing = InitialSetupStatusPolicy.missing(desktopAvailable = true, activationReady = true)
        assertTrue(missing.isEmpty())
        assertTrue(InitialSetupStatusPolicy.complete(missing))
    }

    @Test fun missingItemsAreListedInFixOrder() {
        assertEquals(listOf(Item.DESKTOP, Item.ACTIVATION),
            InitialSetupStatusPolicy.missing(desktopAvailable = false, activationReady = false))
        assertEquals(listOf(Item.ACTIVATION),
            InitialSetupStatusPolicy.missing(desktopAvailable = true, activationReady = false))
    }

    private fun auto(key: String? = null, ready: Boolean = false, running: Boolean = false, wifi: Boolean = true,
        paired: Boolean = true, setup: Boolean = true, automatic: Boolean = true) =
        AutoReactivationPolicy.eligible(automatic, wifi, paired, setup, ready, running, key, "boot7-v63")

    @Test fun reactivatesOnceAfterRebootOrUpdate() {
        assertTrue(auto())
        assertFalse(auto(key = "boot7-v63"))
        assertTrue(auto(key = "boot6-v63"))
        assertTrue(auto(key = "boot7-v62"))
    }

    @Test fun aWiFiInterruptionReopensExactlyOneAutomaticAttempt() {
        val boot = "boot7-v63"
        val initial = AutoReactivationPolicy.startedKey(null, boot)
        assertFalse(auto(key = initial))
        val waiting = checkNotNull(AutoReactivationPolicy.wifiRetryKey(initial, boot))
        assertTrue(auto(key = waiting))
        assertFalse(auto(key = waiting, running = true))
        assertFalse(auto(key = waiting, paired = false))
        val retried = AutoReactivationPolicy.startedKey(waiting, boot)
        assertFalse(auto(key = retried))
        assertEquals(null, AutoReactivationPolicy.wifiRetryKey(retried, boot))
    }

    @Test fun aStoppedOrStaleAttemptCannotArmARetry() {
        val boot = "boot7-v63"
        assertEquals(null, AutoReactivationPolicy.wifiRetryKey(boot, boot))
        assertEquals(null, AutoReactivationPolicy.wifiRetryKey("boot6-v63:started", boot))
        assertFalse(AutoReactivationPolicy.isWaitingForWifi("boot6-v63:wifi", boot))
    }

    @Test fun neverStartsWhenNotNeededOrNotAllowed() {
        assertFalse(auto(ready = true))
        assertFalse(auto(running = true))
        assertFalse(auto(wifi = false))
        assertFalse(auto(paired = false))
        assertFalse(auto(setup = false))
        assertFalse(auto(automatic = false))
    }

    @Test fun nothingStartsByItselfWithoutAWayToDebugging() {
        fun reachable(local: Boolean = false, wifi: Boolean = false, on: Boolean = false, may: Boolean = false) =
            AutoReactivationPolicy.reachable(local, wifi, on, may)
        assertFalse("the switch may stay on without Wi-Fi", reachable(on = true, may = true))
        assertFalse(reachable(wifi = true))
        assertTrue(reachable(wifi = true, on = true))
        assertTrue(reachable(wifi = true, may = true))
        assertTrue("the port that NewEra keeps", reachable(local = true))
    }
}
