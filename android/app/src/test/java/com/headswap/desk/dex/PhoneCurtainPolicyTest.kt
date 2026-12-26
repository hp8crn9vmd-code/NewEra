package com.headswap.desk.dex

import com.headswap.desk.dex.PhoneCurtainPolicy.State
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneCurtainPolicyTest {
    private val waiting = State(watch = true, curtain = false)
    private val dark = State(watch = false, curtain = true)
    private val off = State(watch = false, curtain = false)

    @Test fun darkAfterTheChosenTimeWithoutATouch() {
        val policy = PhoneCurtainPolicy()
        assertEquals(waiting, policy.refresh(ready = true, timed = true, 1_000, 10_000))
        assertEquals(waiting, policy.refresh(ready = true, timed = true, 10_999, 10_000))
        policy.touched(10_999)
        assertEquals(waiting, policy.refresh(ready = true, timed = true, 20_998, 10_000))
        assertEquals(dark, policy.refresh(ready = true, timed = true, 20_999, 10_000))
        policy.touched(21_500) // One tap on the black page is not a wish to wake it.
        assertEquals(dark, policy.refresh(ready = true, timed = true, 22_000, 10_000))
        policy.wake(30_000)
        assertEquals(waiting, policy.refresh(ready = true, timed = true, 39_999, 10_000))
        assertEquals(dark, policy.refresh(ready = true, timed = true, 40_000, 10_000))
    }

    @Test fun endsWithTheSessionACallOrTheLockAndStartsAFullTimeAfterwards() {
        val policy = PhoneCurtainPolicy()
        policy.show()
        assertEquals(dark, policy.refresh(ready = true, timed = true, 0, 10_000))
        assertEquals(off, policy.refresh(ready = false, timed = true, 1_000, 10_000))
        assertEquals(waiting, policy.refresh(ready = true, timed = true, 50_000, 10_000))
        assertEquals(waiting, policy.refresh(ready = true, timed = true, 59_999, 10_000))
    }

    @Test fun onlyByHandNeitherWatchesNorKeepsThePhoneAwake() {
        val policy = PhoneCurtainPolicy()
        assertEquals(off, policy.refresh(ready = true, timed = false, 0, 10_000))
        assertEquals(off, policy.refresh(ready = true, timed = false, 900_000, 10_000))
        policy.show()
        assertEquals(dark, policy.refresh(ready = true, timed = false, 900_001, 10_000))
        policy.wake(900_002)
        assertEquals(off, policy.refresh(ready = true, timed = false, 900_003, 10_000))
        assertEquals("an unreadable time of the phone never darkens it", off, policy.refresh(ready = true, timed = true, 990_000, 0))
    }
}
