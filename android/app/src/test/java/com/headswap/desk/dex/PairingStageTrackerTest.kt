package com.headswap.desk.dex

import com.headswap.desk.dex.PairingStageTracker.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingStageTrackerTest {
    private val tracker = PairingStageTracker()

    @Test fun eachStageComesToTheFrontOnceAsThePersonReachesIt() {
        assertEquals(Look(PairingStage.TURN_ON, changed = true, alert = true), tracker.look(false, null, 0))
        assertEquals(Look(PairingStage.TURN_ON, changed = false, alert = false), tracker.look(false, null, 300))
        assertEquals(Look(PairingStage.TURN_ON, changed = false, alert = false), tracker.look(true, null, 600))
        assertEquals(Look(PairingStage.OPEN_CODE, changed = true, alert = true), tracker.look(true, null, 1_600))
        assertEquals(Look(PairingStage.OPEN_CODE, changed = false, alert = false), tracker.look(true, null, 1_900))
        assertEquals(Look(PairingStage.ENTER_CODE, changed = true, alert = true), tracker.look(true, 40_001, 2_200))
        repeat(20) { assertEquals(Look(PairingStage.ENTER_CODE, changed = false, alert = false), tracker.look(true, 40_001, 2_500L + it * 300)) }
    }

    /** Android asks about the network first and turns the switch back meanwhile. */
    @Test fun aSwitchThatJumpsBackIsNotAnnounced() {
        tracker.look(false, null, 0)
        val unchanged = Look(PairingStage.TURN_ON, changed = false, alert = false)
        for ((on, now) in listOf(true to 300L, true to 600L, false to 900L, true to 5_000L, true to 5_900L)) assertEquals(unchanged, tracker.look(on, null, now))
        assertEquals(Look(PairingStage.OPEN_CODE, changed = true, alert = true), tracker.look(true, null, 6_000))
    }

    @Test fun everyNewWindowIsAnnounced() {
        tracker.look(true, 40_001, 0)
        assertEquals(Look(PairingStage.ENTER_CODE, changed = true, alert = true), tracker.look(true, 40_002, 300))
    }

    @Test fun aPauseInTheAnnouncementDoesNotDisturbTyping() {
        tracker.look(true, 40_001, 0)
        assertEquals(Look(PairingStage.ENTER_CODE, changed = false, alert = false), tracker.look(true, null, 5_000))
        assertEquals(Look(PairingStage.ENTER_CODE, changed = false, alert = false), tracker.look(true, 40_001, 6_000))
        assertFalse(tracker.look(true, null, 13_000).changed)
    }

    @Test fun aClosedWindowLeadsBackWithoutAnAlert() {
        tracker.look(true, 40_001, 0)
        assertEquals(Look(PairingStage.OPEN_CODE, changed = true, alert = false), tracker.look(true, null, 8_000))
        assertEquals(Look(PairingStage.TURN_ON, changed = true, alert = false), tracker.look(false, null, 8_300))
        assertEquals("the same window opened again", Look(PairingStage.ENTER_CODE, changed = true, alert = true), tracker.look(true, 40_003, 9_000))
    }

    @Test fun aRefusedCodeNeedsANewWindow() {
        tracker.look(true, 40_001, 0)
        tracker.windowUsed()
        assertEquals(Look(PairingStage.OPEN_CODE, changed = true, alert = true), tracker.look(true, 40_001, 300))
        assertEquals(Look(PairingStage.ENTER_CODE, changed = true, alert = true), tracker.look(true, 40_002, 600))
    }

    /** Neither the switch nor the window is certain to be reported, so the code can be typed at any time but one. */
    @Test fun aPhoneThatSaysNothingStillTakesTheCode() {
        val look = tracker.look(null, null, 0)
        assertEquals(PairingStage.OPEN_CODE, look.stage)
        assertTrue(look.stage.takesCode)
        assertTrue(PairingStage.ENTER_CODE.takesCode)
        assertFalse(PairingStage.TURN_ON.takesCode)
    }

    @Test fun aSavedPairingDoesNotAskForACodeFirst() {
        assertEquals("Checking the saved pairing", PairingStageText.title(PairingStage.OPEN_CODE, saved = true))
        assertTrue("without a new code" in PairingStageText.text(PairingStage.TURN_ON, saved = true))
        for (stage in PairingStage.entries) {
            assertEquals(stage.title, PairingStageText.title(stage, saved = false))
            assertEquals(stage.text, PairingStageText.text(stage, saved = false))
        }
    }

    /** What is left to the person then is Android's own question, and nobody is told to tap or to type anything else. */
    @Test fun aReaderIsNotExplainedAsWorkForThePerson() {
        assertTrue("Always allow on this network" in PairingStageText.text(PairingStage.TURN_ON, saved = false, reads = true))
        for (stage in listOf(PairingStage.OPEN_CODE, PairingStage.ENTER_CODE)) {
            assertFalse(PairingStageText.title(stage, saved = false, reads = true) == stage.title)
            assertFalse(PairingStageText.text(stage, saved = false, reads = true) == stage.text)
        }
        assertEquals("Checking the saved pairing", PairingStageText.title(PairingStage.OPEN_CODE, saved = true, reads = true))
    }
}
