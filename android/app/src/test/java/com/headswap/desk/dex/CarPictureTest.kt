package com.headswap.desk.dex

import com.headswap.desk.dex.CarPicture.*
import com.headswap.desk.dex.PictureTrial.Step
import org.junit.Assert.*
import org.junit.Test

class CarPictureTest {
    /** Looks every 300 ms from [from] on until something is decided, for [forMs] at most. */
    private fun PictureTrial.watch(from: Long, forMs: Long, picture: (Long) -> CarPicture): Pair<Long, Step>? {
        var now = from
        while (now <= from + forMs) {
            seen(now, picture(now)).let { if (it != Step.WATCH) return now to it }
            now += PictureTrial.QUICK_MS
        }
        return null
    }

    @Test fun thePictureItselfSaysWhetherTheCarShowsSomething() {
        assertEquals(DARK, CarPicture.of(10, 12, true, 0))
        assertEquals("a dark page still has words", GOES_ON, CarPicture.of(10, 12, true, 0x30))
        assertEquals("drawn again, but nothing came", STILL, CarPicture.of(10, 10, true, 200))
        assertEquals("a page of another app may rest", GOES_ON, CarPicture.of(10, 10, false, 200))
        assertEquals(UNKNOWN, CarPicture.of(10, 10, true, -1))
    }

    @Test fun aCarThatGoesDarkWithThePhoneIsBroughtBackWithinASecond() {
        val trial = PictureTrial()
        trial.begins(1_000)
        val undo = checkNotNull(trial.watch(1_600, 5_000) { DARK })
        assertEquals(Step.UNDO, undo.second)
        assertTrue("after ${undo.first - 1_000} ms", undo.first - 1_000 <= 1_300)
        assertTrue(trial.trying)
        trial.ends() // The phone is awake again: that is what the trial did itself.
        assertEquals(Step.WATCH, trial.seen(undo.first + 300, DARK))
        assertEquals(Step.PROVEN, trial.seen(undo.first + 600, GOES_ON))
        assertTrue(trial.over)
        assertFalse(trial.trying)
    }

    /** Seen on Android 13: 4 s from the power button to sleep, and then the car stayed dark for 10 s more. */
    @Test fun aPhoneThatFallsAsleepSlowlyDoesNotKeepTheCarWaiting() {
        val trial = PictureTrial()
        assertTrue(trial.begins(0))
        assertFalse("it goes on", trial.begins(300))
        val due = 4_200 + trial.pause(4_200)
        assertEquals("a picture that goes on would be looked at again much later", 4_200 + PictureTrial.CALM_MS, due)
        assertEquals(Step.WATCH, trial.seen(4_250, DARK))
        assertEquals(4_250 + PictureTrial.QUICK_MS, trial.next(4_250, due))
        assertEquals(Step.WATCH, trial.seen(4_550, DARK))
        assertEquals("it has not been seen going on since the button", Step.UNDO, trial.seen(4_850, DARK))
    }

    @Test fun aPhoneIsWatchedCloselyUntilItsScreenIsOff() {
        val trial = PictureTrial()
        trial.begins(0)
        for (now in 300L..4_500L step 300) { trial.onItsWay(now); assertEquals(Step.WATCH, trial.seen(now, GOES_ON)) }
        assertEquals("the screen went off just now", PictureTrial.QUICK_MS, trial.pause(5_000))
        assertEquals(Step.WATCH, trial.seen(5_000, DARK))
        assertEquals("that was the phone, not a video", Step.UNDO, trial.seen(5_600, DARK))
        val never = PictureTrial()
        never.begins(0)
        for (now in 300L..20_000L step 300) { never.onItsWay(now); never.seen(now, GOES_ON) }
        assertEquals("a phone whose screen stays on is left alone", PictureTrial.CALM_MS, never.pause(20_000))
    }

    @Test fun aLookThatFindsThePictureLeavesTheNextOneWhereItWas() {
        val trial = PictureTrial()
        trial.begins(0)
        trial.seen(4_250, GOES_ON)
        assertEquals(14_200L, trial.next(4_250, 14_200))
        assertEquals("dark later: this may be a video", Step.WATCH, trial.seen(14_200, DARK))
        assertEquals(14_500L, trial.next(14_200, 24_200))
        assertEquals(Step.WATCH, trial.seen(14_800, DARK))
        assertEquals(Step.UNDO, trial.seen(18_200, DARK))
    }

    @Test fun aPictureThatStandsStillCountsAsWell() {
        val trial = PictureTrial()
        trial.begins(0)
        assertEquals(Step.UNDO, trial.watch(600, 3_000) { STILL }?.second)
    }

    @Test fun ifTheDarknessStaysThePhoneWasNotTheCause() {
        val trial = PictureTrial()
        trial.begins(0)
        val undo = checkNotNull(trial.watch(600, 3_000) { DARK }).first
        assertEquals(Step.MISTAKEN, trial.watch(undo + 300, 10_000) { DARK }?.second)
        trial.ends()
        trial.begins(60_000)
        assertNull("the phone is not woken again in this connection", trial.watch(60_600, 20_000) { DARK })
    }

    @Test fun theDarkSceneOfAVideoWakesNoPhone() {
        val trial = PictureTrial()
        trial.begins(0)
        assertNull(trial.watch(600, 60_000) { if (it % 10_000 in 5_000..7_000) DARK else GOES_ON })
        assertEquals("but a car that stays dark later is helped too", Step.UNDO, trial.watch(61_000, 6_000) { DARK }?.second)
    }

    @Test fun nothingIsDecidedWithoutAPicture() {
        val trial = PictureTrial()
        trial.begins(0)
        assertNull(trial.watch(600, 30_000) { UNKNOWN })
        assertFalse(trial.trying)
        val other = PictureTrial()
        assertNull("the phone did nothing", other.watch(0, 30_000) { DARK })
    }

    @Test fun aPictureThatGoesOnIsRarelyLookedAt() {
        val trial = PictureTrial()
        trial.begins(0)
        assertEquals(PictureTrial.QUICK_MS, trial.pause(1_000))
        assertEquals(PictureTrial.CALM_MS, trial.pause(PictureTrial.EARLY_MS))
        trial.seen(20_000, DARK)
        assertEquals(PictureTrial.QUICK_MS, trial.pause(20_000))
    }

    @Test fun aSecondLockStartsFromTheBeginning() {
        val trial = PictureTrial()
        trial.begins(0)
        trial.seen(600, DARK)
        trial.ends()
        trial.begins(50_000)
        assertEquals("one dark look is not enough", Step.WATCH, trial.seen(50_600, DARK))
        assertEquals(Step.WATCH, trial.seen(50_900, DARK))
        assertEquals(Step.UNDO, trial.seen(51_200, DARK))
    }
}
