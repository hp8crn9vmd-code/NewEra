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
        assertEquals(Look(PairingStage.OPEN_CODE, changed = true, alert = true), tracker.look(true, null, 600))
        assertEquals(Look(PairingStage.OPEN_CODE, changed = false, alert = false), tracker.look(true, null, 900))
        assertEquals(Look(PairingStage.ENTER_CODE, changed = true, alert = true), tracker.look(true, 40_001, 1200))
        repeat(20) { assertEquals(Look(PairingStage.ENTER_CODE, changed = false, alert = false), tracker.look(true, 40_001, 1500L + it * 300)) }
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
}
