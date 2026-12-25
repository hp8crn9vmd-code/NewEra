package com.headswap.desk.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdPolicyTest {
    private val json = """
        {"enabled":true,"quietDays":7,"fullDays":14,"fullscreenEveryHours":24,
         "sponsors":[{"id":"s1","from":"2027-01-01","to":"2027-01-31","title":{"en":"Cable","xx":"Cable (xx)"},"url":"https://example.com"},
                     {"id":"bad","from":"2027-01-01","to":"2027-01-31","title":{"en":"x"},"url":"http://insecure.example"}],
         "web":{"hero":{"id":"w1","height":100,"html":"<b>a</b>"},
                "bottom":{"id":"w2","height":9999,"html":"<b>b</b>"},
                "fullscreen":{"id":"w3","html":"<b>c</b>"}}}
    """.trimIndent()
    private val cfg = AdConfig.parse(json)!!

    private fun ctx(days: Long, car: Boolean = false, home: Boolean = true, setup: Boolean = false, today: String = "2026-12-19") =
        AdPolicy.Context(car, home, setup, installedAtMs = 0, nowMs = days * AdPolicy.DAY_MS, today = today)

    @Test fun nothingInTheFirstWeek() = assertEquals(emptyList<AdSlot>(), AdPolicy.homeSlots(cfg, ctx(6)))

    @Test fun oneSlotInTheSecondWeek() = assertEquals(listOf(AdSlot.HERO), AdPolicy.homeSlots(cfg, ctx(7)))

    @Test fun twoSlotsAfterTwoWeeks() = assertEquals(listOf(AdSlot.HERO, AdSlot.BOTTOM), AdPolicy.homeSlots(cfg, ctx(30)))

    @Test fun neverDuringACarSessionSetupOrOffTheHomePage() {
        assertEquals(emptyList<AdSlot>(), AdPolicy.homeSlots(cfg, ctx(30, car = true)))
        assertEquals(emptyList<AdSlot>(), AdPolicy.homeSlots(cfg, ctx(30, setup = true)))
        assertEquals(emptyList<AdSlot>(), AdPolicy.homeSlots(cfg, ctx(30, home = false)))
    }

    @Test fun killSwitchAndBrokenFileMeanNoAds() {
        assertEquals(emptyList<AdSlot>(), AdPolicy.homeSlots(cfg.copy(enabled = false), ctx(30)))
        assertNull(AdConfig.parse("{not json"))
        assertEquals(emptyList<AdSlot>(), AdPolicy.homeSlots(null, ctx(30)))
    }

    @Test fun liveSponsorTakesTheHeroSlot() {
        assertEquals("s1", cfg.unitFor(AdSlot.HERO, "2027-01-15")?.id)
        assertEquals("w1", cfg.unitFor(AdSlot.HERO, "2027-02-01")?.id)
        assertEquals("w2", cfg.unitFor(AdSlot.BOTTOM, "2027-01-15")?.id)
    }

    @Test fun insecureSponsorLinksAreDroppedAndHeightsClamped() {
        assertEquals(1, cfg.sponsors.size)
        assertEquals(320, (cfg.web[AdSlot.BOTTOM])!!.heightDp)
    }

    @Test fun fullscreenRespectsSafetyAndFrequency() {
        val now = 30 * AdPolicy.DAY_MS
        assertTrue(AdPolicy.fullscreen(cfg, ctx(30), lastShownMs = 0))
        assertFalse(AdPolicy.fullscreen(cfg, ctx(30), lastShownMs = now - 60 * 60 * 1000))
        assertFalse(AdPolicy.fullscreen(cfg, ctx(30, car = true), lastShownMs = 0))
        assertFalse(AdPolicy.fullscreen(cfg, ctx(3), lastShownMs = 0))
    }

    @Test fun textFallsBackToEnglish() {
        assertEquals("Cable (xx)", AdConfig.pick(mapOf("en" to "Cable", "xx" to "Cable (xx)"), "xx"))
        assertEquals("Cable", AdConfig.pick(mapOf("en" to "Cable", "xx" to "Cable (xx)"), "ru"))
    }

    @Test fun autoConnectUnlockLastsSevenDaysAndNeverBlocksInTheCar() {
        val now = ctx(30)
        assertTrue(AdPolicy.autoConnectNeedsUnlock(cfg, now, unlockedUntilMs = 0))
        assertFalse(AdPolicy.autoConnectNeedsUnlock(cfg, now, unlockedUntilMs = now.nowMs + 1))
        assertTrue(AdPolicy.autoConnectNeedsUnlock(cfg, now, unlockedUntilMs = now.nowMs))
        assertFalse(AdPolicy.autoConnectNeedsUnlock(cfg, ctx(30, car = true), 0))
        assertFalse(AdPolicy.autoConnectNeedsUnlock(cfg, ctx(30, setup = true), 0))
        assertFalse(AdPolicy.autoConnectNeedsUnlock(cfg, ctx(3), 0))
        assertFalse(AdPolicy.autoConnectNeedsUnlock(cfg.copy(enabled = false), now, 0))
        assertFalse(AdPolicy.autoConnectNeedsUnlock(null, now, 0))
        assertEquals(7 * AdPolicy.DAY_MS, AdPolicy.UNLOCK_MS)
    }

    @Test fun settingTheClockBackDoesNotExtendTheUnlock() {
        val now = ctx(30)
        assertFalse(AdPolicy.autoConnectNeedsUnlock(cfg, now, now.nowMs + AdPolicy.UNLOCK_MS))
        assertTrue(AdPolicy.autoConnectNeedsUnlock(cfg, now, now.nowMs + AdPolicy.UNLOCK_MS + 1))
    }
}
