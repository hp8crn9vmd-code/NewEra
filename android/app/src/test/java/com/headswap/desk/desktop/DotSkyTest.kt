package com.headswap.desk.desktop

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class DotSkyTest {
    private fun parts(color: Int) = listOf(color shr 16 and 0xff, color shr 8 and 0xff, color and 0xff)

    @Test fun theColorsFollowTheDayWithoutAJump() {
        var before = DotSky.colors(-1)
        for (minute in 0 until 24 * 60) {
            val now = DotSky.colors(minute)
            for (i in 0..1) {
                assertEquals(0xff, now[i] ushr 24)
                assertTrue("A jump at $minute", parts(now[i]).zip(parts(before[i])).all { (a, b) -> abs(a - b) <= 6 })
                // Bright enough for a glance in daylight, and a color, not grey.
                assertTrue("Dark at $minute", parts(now[i]).max() >= 195)
                assertTrue("Grey at $minute", parts(now[i]).max() - parts(now[i]).min() >= 80)
            }
            before = now
        }
        assertArrayEquals(DotSky.colors(0), DotSky.colors(24 * 60))
    }

    @Test fun nightAndNoonAreNotTheSame() {
        assertTrue("Night is blue", parts(DotSky.colors(30)[0]).let { (r, _, b) -> b > r + 60 })
        assertTrue("Noon is green", parts(DotSky.colors(13 * 60 + 30)[0]).let { (r, g, _) -> g > r + 60 })
        assertTrue("Sunset is red", parts(DotSky.colors(18 * 60 + 30)[0]).let { (r, _, b) -> r > b + 100 })
    }

    @Test fun aRingRunsOutAndEnds() {
        assertTrue(DotSky.ring(.3f, .4f) > .6f)
        assertTrue(DotSky.ring(1f, .4f) < .01f)
        assertEquals(0f, DotSky.ring(.1f, DotSky.RING_S), 0f)
        assertEquals(0f, DotSky.ring(0f, -1f), 0f)
    }
}
