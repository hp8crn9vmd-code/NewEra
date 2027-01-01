package com.headswap.desk.dex

import android.view.Display
import com.headswap.desk.dex.PhoneSleepPolicy.Action
import org.junit.Assert.*
import org.junit.Test

class PhoneSleepPolicyTest {
    @Test fun thePowerButtonDarkensThePhoneAndTheNextPressShowsIt() {
        val policy = PhoneSleepPolicy()
        assertEquals(Action.COVER, policy.slept(1_000, covered = false))
        assertEquals(Action.SHOW_PHONE, policy.slept(60_000, covered = true))
        assertEquals(Action.COVER, policy.slept(120_000, covered = false))
    }

    @Test fun aPhoneThatIsSentToSleepAgainAndAgainIsLeftAlone() {
        val policy = PhoneSleepPolicy()
        repeat(6) { assertNotEquals(Action.GIVE_UP, policy.slept(1_000L + it * 500, covered = it % 2 == 1)) }
        assertEquals(Action.GIVE_UP, policy.slept(4_500, covered = false))
        assertEquals(Action.NONE, policy.slept(30_000, covered = false))
        assertEquals("later it is tried again", Action.COVER, policy.slept(70_000, covered = false))
    }

    @Test fun slowPressesAreNeverTooMany() {
        val policy = PhoneSleepPolicy()
        repeat(40) { assertNotEquals(Action.GIVE_UP, policy.slept(it * 3_000L, covered = it % 2 == 1)) }
    }

    @Test fun whatTheCarDisplayDoesCountsMoreThanItsFlags() {
        assertFalse(PhoneSleepPolicy.shared(true, seenAsleep = false))
        assertFalse("unknown is watched, not treated", PhoneSleepPolicy.shared(null, seenAsleep = false))
        assertTrue(PhoneSleepPolicy.shared(false, seenAsleep = false))
        assertTrue(PhoneSleepPolicy.shared(true, seenAsleep = true))
    }

    @Test fun onlyADisplayThatStaysDarkIsAsleep() {
        assertFalse("on its way", PhoneSleepPolicy.asleep(200, listOf(Display.STATE_OFF)))
        assertTrue(PhoneSleepPolicy.asleep(700, listOf(Display.STATE_ON, Display.STATE_OFF)))
        assertTrue(PhoneSleepPolicy.asleep(700, listOf(Display.STATE_DOZE_SUSPEND)))
        assertFalse(PhoneSleepPolicy.asleep(700, listOf(Display.STATE_ON, Display.STATE_UNKNOWN)))
        assertFalse(PhoneSleepPolicy.asleep(700, emptyList()))
    }

    @Test fun thePowerGroupOfItsOwnIsGivenUpLast() {
        val group = DesktopModePolicy.VIRTUAL_DISPLAY_OWN_DISPLAY_GROUP
        val unlocked = DesktopModePolicy.VIRTUAL_DISPLAY_ALWAYS_UNLOCKED
        val plain = DesktopModePolicy.displayFlags(DesktopModePolicy.ANDROID_DESKTOP, 33)
        assertEquals(listOf(plain or group or unlocked, plain or group, plain or unlocked, plain),
            DesktopModePolicy.isolationAttempts(DesktopModePolicy.displayFlags(DesktopModePolicy.ANDROID_DESKTOP, 33, true)))
        assertEquals("a refusal of something else is not tried again", listOf(plain), DesktopModePolicy.isolationAttempts(plain))
    }

    @Test fun thePageAlwaysSaysWhatThisPhoneDoes() {
        val texts = (listOf(null) + CarLock.entries).map { PhoneSleepText.of(it) }
        assertTrue(texts.all { it.title == "The car screen stays on" })
        assertEquals(4, texts.map { it.detail }.toSet().size)
        assertTrue("double tap" in PhoneSleepText.of(CarLock.TOGETHER).detail)
        assertTrue("no promise that Android does not keep", "until you unlock it" in PhoneSleepText.of(CarLock.LOCKS).detail)
        for (sdk in 33..35) assertTrue("only the clock" in PhoneSleepText.of(CarLock.LOCKS, sdk).detail)
        for (sdk in 36..37) assertTrue("the page of NewEra with the clock" in PhoneSleepText.of(CarLock.LOCKS, sdk).detail)
        // Without a PIN, or with a car screen of its own, no app waits and nothing has to be changed.
        assertEquals(listOf(CarLock.TOGETHER, CarLock.LOCKS), CarLock.entries.filter { PhoneSleepText.appsWait(it, secure = true) })
        assertFalse(PhoneSleepText.appsWait(null, secure = true) || CarLock.entries.any { PhoneSleepText.appsWait(it, secure = false) })
        assertTrue("what it costs is said", "without the PIN" in PhoneSleepText.LATER)
    }
}
