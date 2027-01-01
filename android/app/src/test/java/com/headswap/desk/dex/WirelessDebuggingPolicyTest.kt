package com.headswap.desk.dex

import com.headswap.desk.dex.ActivationStepsPolicy.Facts
import com.headswap.desk.dex.ActivationStepsPolicy.State
import com.headswap.desk.dex.ActivationStepsPolicy.Step
import com.headswap.desk.dex.PhoneGrantPolicy.Grant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WirelessDebuggingPolicyTest {
    @Test fun aPhoneThatDoesNotReportDeveloperOptionsIsBelievedOtherwise() {
        assertFalse(DeveloperOptionsPolicy.on(null, null, null, confirmed = false))
        assertFalse(DeveloperOptionsPolicy.on("0", "0", "0", confirmed = false))
        assertTrue(DeveloperOptionsPolicy.on("1", null, null, confirmed = false))
        assertTrue(DeveloperOptionsPolicy.on(null, "1", null, confirmed = false))
        assertTrue(DeveloperOptionsPolicy.on(null, null, "1", confirmed = false))
        assertTrue(DeveloperOptionsPolicy.on(null, null, null, confirmed = true))
    }

    /** Android refuses to open its page then, whatever still runs. */
    @Test fun aPhoneThatSaysTheyAreOffIsBelieved() {
        assertFalse(DeveloperOptionsPolicy.on("0", "1", "1", confirmed = false))
        assertTrue(DeveloperOptionsPolicy.on("0", "1", "1", confirmed = true))
    }

    @Test fun theRowToTapIsNamedAsThePhoneNamesIt() {
        fun where(manufacturer: String) = DeveloperOptionsPolicy.whereToTap(manufacturer)
        assertTrue("Software information" in where("samsung"))
        assertTrue("OS version" in where("Xiaomi"))
        assertEquals(where("OPPO"), where("OnePlus"))
        assertEquals("Tap “Build number” 7 times.", where("Google"))
        for (maker in listOf("samsung", "Xiaomi", "OPPO", "realme", "Google", "HUAWEI", "")) assertTrue(maker, "7 times" in where(maker))
    }

    @Test fun theStepsFollowOneAnother() {
        fun next(developer: Boolean, wifi: Boolean, debugging: Boolean, paired: Boolean) =
            ActivationStepsPolicy.next(Facts(developer, wifi, debugging, paired))
        assertEquals(Step.DEVELOPER_OPTIONS, next(false, false, false, false))
        assertEquals(Step.WIFI, next(true, false, false, false))
        assertEquals(Step.WIRELESS_DEBUGGING, next(true, true, false, false))
        assertEquals(Step.CODE, next(true, true, true, false))
        assertNull(next(true, true, true, true))
    }

    @Test fun onlyOneStepIsNow() {
        val states = ActivationStepsPolicy.states(Facts(true, false, false, true))
        assertEquals(listOf(State.DONE, State.NOW, State.LATER, State.DONE), Step.entries.map(states::get))
    }

    @Test fun runningDebuggingProvesItsDeveloperOptions() {
        assertEquals(Step.CODE, ActivationStepsPolicy.next(Facts(developerOptions = false, wifi = true, debugging = true, paired = false)))
    }

    /** Android 17 leaves the switch on when the phone leaves its network. Nothing answers behind it. */
    @Test fun theSwitchDoesNotReplaceWifi() {
        val away = Facts(developerOptions = true, wifi = false, debugging = true, paired = true, switchesItself = true)
        assertEquals(Step.WIFI, ActivationStepsPolicy.blocker(away))
        assertFalse(ActivationStepsPolicy.oneTap(away))
        assertTrue("without internet" in ActivationStepsPolicy.WHY_WIFI)
    }

    @Test fun withThePermissionOneTapIsEnough() {
        val off = Facts(developerOptions = true, wifi = true, debugging = false, paired = true)
        assertFalse(ActivationStepsPolicy.oneTap(off))
        assertTrue(ActivationStepsPolicy.oneTap(off.copy(switchesItself = true)))
        assertFalse(ActivationStepsPolicy.oneTap(off.copy(switchesItself = true, wifi = false)))
        assertFalse(ActivationStepsPolicy.oneTap(off.copy(switchesItself = true, paired = false)))
        assertEquals("NewEra turns it on", ActivationStepsPolicy.detail(Step.WIRELESS_DEBUGGING, State.DONE, off.copy(switchesItself = true)))
        assertEquals("NewEra turns it on", ActivationStepsPolicy.detail(Step.WIRELESS_DEBUGGING, State.NOW, off.copy(readsCode = true)))
        assertEquals("NewEra reads it from Android and enters it", ActivationStepsPolicy.detail(Step.CODE, State.LATER, off.copy(readsCode = true)))
        assertEquals("Entered. It is not needed again", ActivationStepsPolicy.detail(Step.CODE, State.DONE, off.copy(paired = true, readsCode = true)))
    }

    @Test fun onlyAndroidsOwnPagesStopAnActivationBeforeItBegins() {
        assertEquals(Step.DEVELOPER_OPTIONS, ActivationStepsPolicy.blocker(Facts(false, true, false, false)))
        assertEquals(Step.WIFI, ActivationStepsPolicy.blocker(Facts(true, false, false, true)))
        assertNull(ActivationStepsPolicy.blocker(Facts(true, true, false, false)))
        assertNull(ActivationStepsPolicy.blocker(Facts(true, true, true, false)))
    }

    /** The commands run with the rights of the ADB shell, so none may name another app or carry a shell character. */
    @Test fun everyGrantNamesOnlyThisApp() {
        val harmless = Regex("[A-Za-z0-9 ._+/-]+")
        for (grant in Grant.entries) {
            val commands = PhoneGrantPolicy.commands(grant, 1_010_234)
            assertTrue(grant.name, commands.isNotEmpty())
            if (grant == Grant.USB_DEBUGGING) {
                // The only one that is a switch of the phone, not a permission of an app.
                assertEquals(listOf("settings put global adb_enabled 1"), commands)
                continue
            }
            for (command in commands) {
                assertTrue(command, harmless.matches(command))
                assertTrue(command, command.split(' ').any { it.removePrefix("+").substringBefore('/') == ManualAccessPolicy.PACKAGE })
                assertTrue(command, command.startsWith("pm grant --user 10 ") || command.startsWith("cmd appops set --user 10 ") ||
                    command.startsWith("cmd notification allow_listener ") && command.endsWith(" 10") || command.startsWith("cmd deviceidle whitelist +"))
            }
        }
    }

    @Test(expected = IllegalArgumentException::class) fun aSystemUidIsRefused() { PhoneGrantPolicy.commands(Grant.BATTERY, 1000) }

    @Test fun theLocalNetworkPermissionIsAskedOnlyWhereItExists() {
        assertFalse(Grant.LOCAL_NETWORK in PhoneGrantPolicy.offered(36))
        assertTrue(Grant.LOCAL_NETWORK in PhoneGrantPolicy.offered(37))
    }

    @Test fun aSwitchThisPhoneDoesNotNeedIsNoReasonToAsk() {
        assertFalse(PhoneGrantPolicy.worthAsking(emptyList(), usbDebuggingRequired = true))
        assertFalse(PhoneGrantPolicy.worthAsking(listOf(Grant.USB_DEBUGGING), usbDebuggingRequired = false))
        assertTrue(PhoneGrantPolicy.worthAsking(listOf(Grant.USB_DEBUGGING), usbDebuggingRequired = true))
        assertTrue(PhoneGrantPolicy.worthAsking(listOf(Grant.OVERLAY, Grant.USB_DEBUGGING), usbDebuggingRequired = false))
    }

    @Test fun everyActivationLeavesNewEraAbleToRepeatIt() {
        val missing = listOf(Grant.STAY_ACTIVATED, Grant.OVERLAY, Grant.MICROPHONE, Grant.USB_DEBUGGING)
        assertEquals(listOf(Grant.STAY_ACTIVATED), PhoneGrantPolicy.withActivation(missing, emptySet()))
        assertEquals("only what was agreed to, and never the switch that may end the connection",
            listOf(Grant.STAY_ACTIVATED, Grant.OVERLAY), PhoneGrantPolicy.withActivation(missing, setOf("OVERLAY", "USB_DEBUGGING")))
        assertTrue(PhoneGrantPolicy.withActivation(emptyList(), setOf("OVERLAY")).isEmpty())
    }

    /** Calls need three permissions, and each one alone is no help: a call that is shown has to be answered as well. */
    @Test fun callsAreAllowedAsOne() {
        val commands = PhoneGrantPolicy.commands(Grant.CALLS, 10_123)
        assertEquals(listOf("READ_PHONE_STATE", "CALL_PHONE", "ANSWER_PHONE_CALLS"), commands.dropLast(1).map { it.substringAfterLast('.') })
        assertEquals("mute, hold and the keypad", "cmd appops set --user 0 com.newera.app MANAGE_ONGOING_CALLS allow", commands.last())
        val missing = listOf(Grant.CALLS, Grant.NOTIFICATIONS, Grant.MICROPHONE)
        assertTrue("nobody has agreed yet", PhoneGrantPolicy.withActivation(missing, emptySet()).isEmpty())
        assertEquals(missing, PhoneGrantPolicy.withActivation(missing, missing.map { it.name }.toSet()))
    }

    /** Names and recent calls are more private than a call itself, so they are a question of their own. */
    @Test fun contactsAreNotPartOfTheCalls() {
        val lists = PhoneGrantPolicy.commands(Grant.PHONE_LISTS, 10_123).map { it.substringAfterLast('.') }
        assertTrue("with what the Edit button needs", lists.containsAll(listOf("READ_CONTACTS", "READ_CALL_LOG", "WRITE_CALL_LOG")))
        assertTrue(PhoneGrantPolicy.commands(Grant.CALLS, 10_123).none { "CONTACTS" in it || "CALL_LOG" in it })
        assertTrue("nobody's contacts are changed", Grant.entries.flatMap { PhoneGrantPolicy.commands(it, 10_123) }.none { "WRITE_CONTACTS" in it })
        assertEquals("who has agreed to calls has not agreed to names", listOf(Grant.CALLS),
            PhoneGrantPolicy.withActivation(listOf(Grant.CALLS, Grant.PHONE_LISTS), setOf("CALLS")))
    }

    @Test fun whatIsAllowedIsSaidBefore() {
        Grant.entries.forEach { assertTrue(it.name, it.title.isNotBlank() && it.reason.isNotBlank()) }
        assertTrue("the changed limit of 7 days is part of the question", "7 days" in Grant.STAY_ACTIVATED.reason)
    }
}
