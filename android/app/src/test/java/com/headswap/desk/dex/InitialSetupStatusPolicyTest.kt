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
        paired: Boolean = true, setup: Boolean = true, automatic: Boolean = true, open: Boolean = false) =
        AutoReactivationPolicy.eligible(automatic, wifi, paired, setup, ready, running, AutoReactivationPolicy.tried(key, "boot7-v63", open))

    @Test fun wifiIsAskedForOnceAndOnlyWhereNothingElseIsMissing() {
        fun asks(port: Boolean = false, wifi: Boolean = false, may: Boolean = true, open: Boolean = false, asked: Boolean = false) =
            AutoReactivationPolicy.asksForWifi(port, wifi, may, open, asked)
        assertTrue(asks())
        assertFalse(asks(port = true))
        assertFalse(asks(wifi = true))
        assertFalse(asks(may = false))
        assertFalse(asks(open = true))
        assertFalse(asks(asked = true))
    }

    @Test fun aNewCodeIsFetchedOnlyWhereNewEraMaySwitchItsReaderOn() {
        fun gets(needed: Boolean = true, paired: Boolean = false, reads: Boolean = true, permitted: Boolean = true, wifi: Boolean = true, ready: Boolean = false) =
            AutoReactivationPolicy.getsNewCode(needed, paired, reads, permitted, wifi, ready)
        assertTrue(gets())
        assertFalse(gets(needed = false))
        assertFalse(gets(paired = true))
        assertFalse(gets(reads = false))
        assertFalse(gets(permitted = false))
        assertFalse(gets(wifi = false))
        assertFalse(gets(ready = true))
    }

    @Test fun reactivatesOnceAfterRebootOrUpdate() {
        assertTrue(auto())
        assertFalse(auto(key = "boot7-v63"))
        assertTrue(auto(key = "boot6-v63"))
        assertTrue(auto(key = "boot7-v62"))
    }

    @Test fun whatFailedWithNobodyThereIsTriedOnceMoreWhenNewEraIsOpened() {
        val failed = AutoReactivationPolicy.openOnly("boot7-v63")
        assertFalse("not again and again in the background", auto(key = failed))
        assertTrue(auto(key = failed, open = true))
        assertFalse("nor on an open page", auto(key = "boot7-v63", open = true))
        assertTrue("the next restart starts anew", auto(key = AutoReactivationPolicy.openOnly("boot6-v63")))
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
