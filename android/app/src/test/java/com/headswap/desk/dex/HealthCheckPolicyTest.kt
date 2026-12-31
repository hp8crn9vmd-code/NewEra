package com.headswap.desk.dex

import com.headswap.desk.dex.HealthCheckPolicy.Facts
import com.headswap.desk.dex.HealthCheckPolicy.Group
import com.headswap.desk.dex.HealthCheckPolicy.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthCheckPolicyTest {
    private fun items(facts: Facts) = HealthCheckPolicy.check(facts).map { it.item }

    @Test fun findsNothingWhenEverythingIsReady() {
        assertEquals(emptyList<Item>(), items(Facts()))
        assertEquals("No current issues detected", HealthCheckPolicy.title(emptyList()))
    }

    @Test fun faultsComeBeforeSuggestions() {
        val all = HealthCheckPolicy.check(Facts(activated = false, noDriveTime = true, notifications = false, usbDebuggingMissing = true, wirelessNotSetUp = true,
            wirelessPermissionMissing = true, soundError = "Sound stopped",
            lastDrive = com.headswap.desk.diag.ConnectionDiagnosis.Result(com.headswap.desk.diag.ConnectionDiagnosis.Cause.UNSTABLE, "Breaks", "3 times", listOf("Cable")), mayStayActivated = true, directionsWithoutAccess = true,
            darkWithoutOverlay = true, unrestrictedBattery = false, batterySaver = true, update = "0.0.47"))
        assertEquals(all.sortedBy { it.item.group }, all)
        assertEquals("6 issues to check", HealthCheckPolicy.title(all))
        assertEquals("Version 0.0.47 is available", all.single { it.item == Item.UPDATE }.title)
        assertTrue(all.none { it.title.isBlank() || it.detail.isBlank() })
    }

    @Test fun suggestionsAreNotFaults() {
        val tips = HealthCheckPolicy.check(Facts(unrestrictedBattery = false, batterySaver = true))
        assertEquals("No current issues detected", HealthCheckPolicy.title(tips))
        assertTrue(tips.all { it.item.group == Group.SUGGESTION })
        assertEquals("sound can't start before the activation", listOf(Item.ACTIVATION), items(Facts(activated = false, soundNextTime = true)))
        assertEquals("One issue to check", HealthCheckPolicy.title(HealthCheckPolicy.check(Facts(activated = false, batterySaver = true))))
    }

    @Test fun pastDriveAndManualPairingDoNotCountAsCurrentIssues() {
        val lastDrive = com.headswap.desk.diag.ConnectionDiagnosis.Result(
            com.headswap.desk.diag.ConnectionDiagnosis.Cause.UNSTABLE, "USB interrupted", "Three times", listOf("Try another cable"))
        val findings = HealthCheckPolicy.check(Facts(lastDrive = lastDrive, notifications = false))
        assertEquals(listOf(Item.NOTIFICATIONS, Item.LAST_DRIVE), findings.map { it.item })
        assertEquals("No current issues detected", HealthCheckPolicy.title(findings))
    }

    @Test fun wifiBlockerGivesASpecificNextStepWithoutRepeatingActivation() {
        assertEquals(listOf(Item.ACTIVATION_WIFI), items(Facts(activated = false, activationNeedsWifi = true)))
        assertTrue(items(Facts(activated = true, activationNeedsWifi = true)).isEmpty())
    }

    @Test fun aCurrentFailureUsesTheMessageFromTheHomeScreen() {
        val failure = PhoneHomeStatusPolicy.Message("Couldn't connect", "Try a different USB port")
        val finding = HealthCheckPolicy.check(Facts(connectionFailure = failure)).single()
        assertEquals(Item.RETRY, finding.item)
        assertEquals(failure.heading, finding.title)
        assertEquals(failure.detail, finding.detail)
    }
}
