package com.headswap.desk.dex

import com.headswap.desk.dex.HealthCheckPolicy.Facts
import com.headswap.desk.dex.HealthCheckPolicy.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthCheckPolicyTest {
    private fun items(facts: Facts) = HealthCheckPolicy.check(facts).map { it.item }

    @Test fun findsNothingWhenEverythingIsReady() {
        assertEquals(emptyList<Item>(), items(Facts()))
        assertEquals("No faults found", HealthCheckPolicy.title(emptyList()))
    }

    @Test fun faultsComeBeforeSuggestions() {
        val all = HealthCheckPolicy.check(Facts(activated = false, noDriveTime = true, notifications = false, usbDebuggingMissing = true, wirelessNotSetUp = true,
            wirelessPermissionMissing = true, soundError = "Sound stopped",
            lastDrive = com.headswap.desk.diag.ConnectionDiagnosis.Result(com.headswap.desk.diag.ConnectionDiagnosis.Cause.UNSTABLE, "Breaks", "3 times", listOf("Cable")), mayStayActivated = true, directionsWithoutAccess = true,
            darkWithoutOverlay = true, unrestrictedBattery = false, batterySaver = true, update = "0.0.47"))
        assertEquals(all.sortedBy { !it.item.fault }, all)
        assertEquals("8 things to fix", HealthCheckPolicy.title(all))
        assertEquals("Version 0.0.47 is available", all.last().title)
        assertTrue(all.none { it.title.isBlank() || it.detail.isBlank() })
    }

    @Test fun aLostCarScreenIsNotCalledAMissingActivation() {
        val found = HealthCheckPolicy.check(Facts(activated = false, screenLost = true)).single()
        assertEquals(Item.ACTIVATION, found.item)
        assertEquals("The car screen needs Wi-Fi", found.title)
        assertTrue("Drive without Wi-Fi" in found.detail)
        val refused = HealthCheckPolicy.check(Facts(activated = false, screenLost = true, withoutWifiRefused = true)).single()
        assertTrue("What the phone refused is not promised again", "Drive without Wi-Fi" !in refused.detail && "Wi-Fi" in refused.detail)
        assertEquals(emptyList<Item>(), items(Facts(activated = true, screenLost = true)))
    }

    @Test fun suggestionsAreNotFaults() {
        val tips = HealthCheckPolicy.check(Facts(unrestrictedBattery = false, batterySaver = true))
        assertEquals("No faults found", HealthCheckPolicy.title(tips))
        assertEquals("2 suggestions below.", HealthCheckPolicy.detail(tips))
        assertEquals("sound can't start before the activation", listOf(Item.ACTIVATION), items(Facts(activated = false, soundNextTime = true)))
        assertEquals("One thing to fix", HealthCheckPolicy.title(HealthCheckPolicy.check(Facts(activated = false, batterySaver = true))))
    }
}
