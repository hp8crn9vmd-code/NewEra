package com.headswap.desk.dex

import com.headswap.desk.dex.InitialSetupStatusPolicy.Item
import com.headswap.desk.dex.PhoneHomeActionPolicy.Action
import com.headswap.desk.dex.PhoneHomeStatusPolicy.Kind
import com.headswap.desk.dex.PhoneHomeStatusPolicy.Message
import com.headswap.desk.link.car.CarLifeConnectionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneHomeStatusPolicyTest {
    private val problem = Message("USB didn't connect", "Replug the cable and tap Connect.")
    private fun view(action: Action, failed: Boolean = false, stopped: Boolean = false, message: Message? = null,
        missing: List<Item> = emptyList(), mode: CarLifeConnectionMode = CarLifeConnectionMode.USB, automatic: Boolean = false) =
        PhoneHomeStatusPolicy.view(action, failed, stopped, message, missing, mode, automatic)

    @Test fun connectedWinsOverStaleFailure() = assertEquals(Kind.CONNECTED, view(Action.DISCONNECT, failed = true).kind)

    @Test fun failureWhileRunningIsAProblemAndOffersTheLog() {
        val shown = view(Action.CANCEL, failed = true, message = problem)
        assertEquals(Kind.PROBLEM, shown.kind)
        assertEquals(problem.heading, shown.heading)
        assertTrue(shown.offersLog)
    }

    @Test fun withoutDriveTimeAnOldFailureIsNotTheReason() {
        val shown = PhoneHomeStatusPolicy.view(Action.ADD_TIME, failed = true, stopped = false, message = problem, missing = emptyList(),
            mode = CarLifeConnectionMode.USB, automatic = true)
        assertEquals(Kind.TIME, shown.kind)
        assertFalse(shown.offersLog)
    }

    @Test fun stoppedFailureIsNotAnError() = assertEquals(Kind.READY, view(Action.CONNECT, failed = true, stopped = true).kind)

    @Test fun logIsOfferedOnlyForProblems() {
        for (action in Action.entries) assertFalse(view(action).offersLog)
    }

    @Test fun setupNamesWhatIsLeft() {
        val both = view(Action.FINISH_SETUP, missing = listOf(Item.NOTIFICATIONS, Item.ACTIVATION))
        assertEquals("Finish setting up", both.heading)
        assertEquals("Allow NewEra notifications, then activate NewEra.", both.detail)
        assertEquals("One step left", view(Action.FINISH_SETUP, missing = listOf(Item.ACTIVATION)).heading)
    }

    /** The state never repeats the word on the button below it. */
    @Test fun headingAndButtonSayDifferentThings() {
        for (action in Action.entries.filter { it != Action.ACTIVATING })
            assertNotEquals(action.label, view(action, missing = listOf(Item.ACTIVATION)).heading)
    }

    @Test fun readyExplainsTheChosenConnection() {
        assertTrue(view(Action.CONNECT, automatic = true).detail.contains("by itself"))
        assertTrue(view(Action.CONNECT, automatic = false).detail.contains("tap Connect"))
        assertTrue(view(Action.CONNECT, mode = CarLifeConnectionMode.WIFI).detail.contains("head unit"))
        assertTrue(view(Action.CONNECT, mode = CarLifeConnectionMode.AUTO).detail.contains("Wi-Fi"))
    }

    @Test fun anAnswerFromTheActivationIsKeptUntilItIsResolved() {
        val failed = Message("Activation not completed", "Try again.")
        assertEquals(failed.heading, view(Action.ACTIVATE, message = failed).heading)
        assertEquals("Activation needed", view(Action.ACTIVATE).heading)
    }

    @Test fun aMissingWifiIsSaidWithItsReason() {
        val shown = view(Action.CONNECT_WIFI)
        assertEquals(Kind.SETUP, shown.kind)
        assertTrue(shown.heading, "Wi-Fi" in shown.heading)
        assertTrue(shown.detail, "without internet" in shown.detail)
        assertEquals(Kind.WORKING, view(Action.CANCEL_ACTIVATION).kind)
    }

    @Test fun onlyARecentFailureOfTheActivationIsStillNews() {
        assertTrue(PhoneHomeStatusPolicy.recent(1_000, 1_000))
        assertTrue(PhoneHomeStatusPolicy.recent(1_000, 600_999))
        assertFalse(PhoneHomeStatusPolicy.recent(1_000, 601_000))
        assertFalse("the phone has restarted since", PhoneHomeStatusPolicy.recent(9_000_000, 60_000))
        assertFalse("no attempt", PhoneHomeStatusPolicy.recent(0, 60_000))
    }

    @Test fun oneNoticeAtATimeAndTheNextOneFollows() {
        assertEquals(PhoneHomeNoticePolicy.Notice.SETUP, PhoneHomeNoticePolicy.shown(setupLeft = true, updateReady = true, grantsLeft = true))
        assertEquals(PhoneHomeNoticePolicy.Notice.UPDATE, PhoneHomeNoticePolicy.shown(setupLeft = false, updateReady = true, grantsLeft = true))
        assertEquals(PhoneHomeNoticePolicy.Notice.GRANTS, PhoneHomeNoticePolicy.shown(setupLeft = false, updateReady = false, grantsLeft = true))
        assertNull(PhoneHomeNoticePolicy.shown(setupLeft = false, updateReady = false, grantsLeft = false))
    }
}
