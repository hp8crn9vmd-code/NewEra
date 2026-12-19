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
        paired: Boolean = true, setup: Boolean = true, notifications: Boolean = true) =
        AutoReactivationPolicy.shouldStart(wifi, paired, setup, ready, running, notifications, key, "boot7-v63")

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
}
