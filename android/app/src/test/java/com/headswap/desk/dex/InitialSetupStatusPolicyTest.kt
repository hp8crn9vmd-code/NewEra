package com.headswap.desk.dex

import com.headswap.desk.dex.InitialSetupStatusPolicy.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialSetupStatusPolicyTest {
    @Test fun everythingReadyCompletesSetupWithoutTappingFinish() {
        val missing = InitialSetupStatusPolicy.missing(desktopAvailable = true, notificationsAllowed = true, activationReady = true)
        assertTrue(missing.isEmpty())
        assertTrue(InitialSetupStatusPolicy.complete(missing))
    }

    @Test fun missingItemsAreListedInFixOrder() {
        assertEquals(listOf(Item.DESKTOP, Item.NOTIFICATIONS, Item.ACTIVATION),
            InitialSetupStatusPolicy.missing(desktopAvailable = false, notificationsAllowed = false, activationReady = false))
        assertEquals(listOf(Item.ACTIVATION),
            InitialSetupStatusPolicy.missing(desktopAvailable = true, notificationsAllowed = true, activationReady = false))
    }

    private fun auto(key: String? = null, ready: Boolean = false, running: Boolean = false, wifi: Boolean = true,
        paired: Boolean = true, setup: Boolean = true, notifications: Boolean = true, automatic: Boolean = true, reachable: Boolean = true) =
        AutoReactivationPolicy.shouldStart(automatic, reachable, wifi, paired, setup, ready, running, notifications, key, "boot7-v63")

    @Test fun reactivatesOnceAfterRebootOrUpdate() {
        assertTrue(auto())
        assertFalse(auto(key = "boot7-v63"))
        assertTrue(auto(key = "boot6-v63"))
        assertTrue(auto(key = "boot7-v62"))
    }

    @Test fun neverStartsWhenNotNeededOrNotAllowed() {
        assertFalse(auto(ready = true))
        assertFalse(auto(running = true))
        assertFalse(auto(wifi = false))
        assertFalse(auto(paired = false))
        assertFalse(auto(setup = false))
        assertFalse(auto(notifications = false))
    }

    @Test fun openingTheAppNeverStartsWhatNeedsAHandOrWasSwitchedOff() {
        assertFalse(auto(automatic = false))
        assertFalse(auto(reachable = false))
    }

    /** After a restart nobody looks at the phone: every condition has to hold, the user's permission first. */
    @Test fun aRestartActivatesOnlyWithThePermission() {
        fun after(vararg off: Int) = List(6) { it !in off }.let {
            AutoReactivationPolicy.unattended(it[0], it[1], it[2], it[3], accessReady = !it[4], busy = !it[5]) }
        assertTrue(after())
        repeat(6) { assertFalse("condition $it", after(it)) }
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
