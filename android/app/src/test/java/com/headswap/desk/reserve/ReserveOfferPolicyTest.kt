package com.headswap.desk.reserve

import com.headswap.desk.reserve.ReserveOfferPolicy.Act
import com.headswap.desk.reserve.ReservePolicy.HOUR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReserveOfferPolicyTest {
    private fun act(allowed: Boolean = true, video: Video = Video.READY, left: Long = 0, wait: Long = 0) = ReserveOfferPolicy.offer(allowed, video, left, 0, wait).act

    /** Whatever the ad service does, there is a way on. */
    @Test fun nobodyIsLockedOutForWantOfAVideo() {
        assertEquals(Act.WATCH, act())
        for (video in listOf(Video.NONE, Video.OFFLINE)) {
            assertEquals(Act.ADVANCE, act(video = video))
            assertEquals("tomorrow again", Act.AGAIN, act(video = video, wait = HOUR))
            assertEquals("not needed yet", Act.AGAIN, act(video = video, left = 2 * HOUR))
        }
        for (video in listOf(Video.IDLE, Video.LOADING)) assertEquals(Act.WAIT, act(video = video))
    }

    @Test fun nothingIsLoadedBeforeTheUserAgrees() {
        for (video in Video.entries) assertEquals(Act.ALLOW, act(allowed = false, video = video))
        assertEquals(Act.FULL, act(allowed = false, left = 25 * HOUR))
    }

    @Test fun everyButtonHasWords() {
        for (allowed in listOf(true, false)) for (video in Video.entries) for (left in listOf(0L, 8 * HOUR, 29 * HOUR)) for (wait in listOf(0L, 90 * 60_000L)) for (owed in listOf(0L, 2 * HOUR, 8 * HOUR)) {
            val offer = ReserveOfferPolicy.offer(allowed, video, left, owed, wait)
            assertTrue(offer.detail.isNotEmpty())
            assertEquals(offer.act == Act.FULL, offer.label.isEmpty())
        }
        assertEquals("There is no video right now.\n2 hours in advance again in 2 h.", ReserveOfferPolicy.offer(true, Video.NONE, 0, 0, 61 * 60_000L).detail)
    }

    /** What the button promises is what the account then gets. */
    @Test fun theButtonSaysWhatItReallyAdds() {
        val now = ReservePolicy.Moment(1, HOUR, HOUR)
        for (owed in listOf(0L, 2 * HOUR, 4 * HOUR, 10 * HOUR)) {
            val account = ReservePolicy.Account(0, now, owed)
            val video = ReserveOfferPolicy.offer(true, Video.READY, 0, owed, 0)
            assertEquals(ReservePolicy.afterVideo(account, now).balance, video.adds)
            assertEquals("Recharge Reserve +${video.adds / HOUR}H", video.label)
            val advance = ReserveOfferPolicy.offer(true, Video.OFFLINE, 0, owed, 0)
            val lent = ReservePolicy.afterAdvance(account, now)!!
            assertEquals(lent.balance, advance.adds)
            assertTrue(advance.detail.endsWith("adds ${ReservePolicy.videoAdds(lent.owed) / HOUR} hours."))
        }
    }

    @Test fun offlineIsNotTheFaultOfTheAds() {
        assertEquals(Video.OFFLINE, ReserveOfferPolicy.missing(509, online = false))
        assertEquals(Video.OFFLINE, ReserveOfferPolicy.missing(520, online = true))
        for (code in listOf(null, 508, 509, 626, 1024, 1058)) assertEquals(Video.NONE, ReserveOfferPolicy.missing(code, online = true))
    }

    /** The sheet begins with what is, and only blames the choice of the person where that can be the reason. */
    @Test fun aMissingAdIsExplained() {
        fun why(video: Video, banner: Banner, personal: Boolean = false) = ReserveOfferPolicy.why(video, banner, personal)
        val none = Banner.NONE
        assertTrue("personal ads" in why(Video.NONE, none))
        assertFalse("personal ads" in why(Video.NONE, none, personal = true))
        assertTrue("online again" in why(Video.OFFLINE, none))
        assertTrue("Everything works" in why(Video.READY, Banner.READY))
        for (video in Video.entries) for (banner in Banner.entries) for (personal in listOf(true, false)) {
            val text = why(video, banner, personal)
            assertTrue(text, text.startsWith(ReserveOfferPolicy.state(video, banner)) && text.endsWith("."))
        }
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
