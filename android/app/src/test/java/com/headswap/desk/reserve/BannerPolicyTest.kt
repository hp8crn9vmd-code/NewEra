package com.headswap.desk.reserve

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BannerPolicyTest {
    @Test fun aServiceThatStaysSilentIsGivenUp() {
        assertFalse(BannerPolicy.silent(shown = false, waited = BannerPolicy.ANSWER_MS))
        assertTrue(BannerPolicy.silent(shown = false, waited = BannerPolicy.ANSWER_MS + 1))
        assertFalse("a banner on the page is not waited for", BannerPolicy.silent(shown = true, waited = 10 * BannerPolicy.ANSWER_MS))
    }

    @Test fun theNextAttemptComesWhileThePageIsStillOpen() {
        for (failures in 1..4) assertTrue(BannerPolicy.again(failures) <= 30_000)
        assertTrue("a service without ads is not asked all day", BannerPolicy.again(5) >= 120_000)
    }

    @Test fun aRefreshWithoutANewAdKeepsTheOneOnThePage() {
        assertTrue(BannerPolicy.stays(shown = true, couldNotBeShown = false))
        assertFalse(BannerPolicy.stays(shown = true, couldNotBeShown = true))
        assertFalse("there is nothing to keep", BannerPolicy.stays(shown = false, couldNotBeShown = false))
    }

    @Test fun theWidthOfTheScreenDecidesAndNotTheMarginsOfThePage() {
        assertTrue(BannerPolicy.fits(320f))
        assertFalse(BannerPolicy.fits(319f))
        assertTrue("not measured yet", BannerPolicy.fits(0f))
    }
}
