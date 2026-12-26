package com.headswap.desk.reserve

import com.headswap.desk.reserve.ReserveOfferPolicy.Act
import com.headswap.desk.reserve.ReservePolicy.HOUR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReserveOfferPolicyTest {
    private fun act(allowed: Boolean = true, video: Video = Video.READY, left: Long = 0, wait: Long = 0) = ReserveOfferPolicy.offer(allowed, video, left, wait).act

    /** Whatever the ad service does, there is a way on. */
    @Test fun nobodyIsLockedOutForWantOfAVideo() {
        assertEquals(Act.WATCH, act())
        assertEquals(Act.FREE, act(video = Video.NONE))
        assertEquals("tomorrow again", Act.AGAIN, act(video = Video.NONE, wait = HOUR))
        assertEquals("not needed yet", Act.AGAIN, act(video = Video.NONE, left = 8 * HOUR))
        assertEquals("nobody was asked", Act.AGAIN, act(video = Video.OFFLINE))
        for (video in listOf(Video.IDLE, Video.LOADING)) assertEquals(Act.WAIT, act(video = video))
    }

    @Test fun nothingIsLoadedBeforeTheUserAgrees() {
        for (video in Video.entries) assertEquals(Act.ALLOW, act(allowed = false, video = video))
        assertEquals(Act.FULL, act(allowed = false, left = 25 * HOUR))
    }

    @Test fun everyButtonHasWords() {
        for (allowed in listOf(true, false)) for (video in Video.entries) for (left in listOf(0L, 8 * HOUR, 29 * HOUR)) for (wait in listOf(0L, 90 * 60_000L)) {
            val offer = ReserveOfferPolicy.offer(allowed, video, left, wait)
            assertTrue(offer.detail.endsWith("."))
            assertEquals(offer.act == Act.FULL, offer.label.isEmpty())
        }
        assertEquals("There is no video right now. Free hours again in 2 h.", ReserveOfferPolicy.offer(true, Video.NONE, 0, 61 * 60_000L).detail)
    }

    @Test fun offlineIsNotTheFaultOfTheAds() {
        assertEquals(Video.OFFLINE, ReserveOfferPolicy.missing(509, online = false))
        assertEquals(Video.OFFLINE, ReserveOfferPolicy.missing(520, online = true))
        for (code in listOf(null, 508, 509, 626, 1024, 1058)) assertEquals(Video.NONE, ReserveOfferPolicy.missing(code, online = true))
    }

    @Test fun theLogHoldsNoIdentifiers() {
        val clean = ReserveOfferPolicy.clean("No fill for 3f2a9c1e-77aa-4c11-9d1e-000011112222 at https://ads.example.com/x?id=1  (509)")
        assertEquals("No fill for … at … (509)", clean)
        assertFalse(ReserveOfferPolicy.clean("x".repeat(500)).length > 120)
    }

    @Test fun aSilentVideoEndsAllTheSame() {
        assertFalse("it is still opening", VideoEndPolicy.over(shownAt = 1_000, resumedAt = 0, now = 10_000))
        assertTrue("it never opened", VideoEndPolicy.over(shownAt = 1_000, resumedAt = 0, now = 21_001))
        assertFalse("its last word may still come", VideoEndPolicy.over(shownAt = 1_000, resumedAt = 40_000, now = 42_000))
        assertTrue(VideoEndPolicy.over(shownAt = 1_000, resumedAt = 40_000, now = 43_001))
    }
}
