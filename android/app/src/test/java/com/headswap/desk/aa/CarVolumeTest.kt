package com.headswap.desk.aa

import org.junit.Assert.*
import org.junit.Test

class CarVolumeTest {
    private val steps = ArrayList<Int>()
    private var cancelled = 0
    private val swipe = VolumeSwipe({ cancelled++ }, { steps += it })
    private fun touch(action: Int, x: Int, y: Int, px: Int = 0, py: Int = 0) = swipe.onTouch(action, x, y, px, py, 1200, 600)
    private val secondDown = AapMessages.TOUCH_POINTER_DOWN or (1 shl 8)
    private val secondUp = AapMessages.TOUCH_POINTER_UP or (1 shl 8)

    @Test fun oneFingerAndTheRestOfTheScreenStayWithTheDesktop() {
        assertFalse(touch(0, 1100, 300))
        assertFalse(touch(2, 1100, 100))
        assertFalse("one finger on the map", touch(secondDown, 600, 300, 1100, 300))
        assertTrue(steps.isEmpty())
        assertEquals(0, cancelled)
    }

    @Test fun eachTwelfthOfTheHeightIsOneStep() {
        assertTrue(touch(secondDown, 900, 300, 1100, 300))
        assertEquals("the touch already given to the desktop ends", 1, cancelled)
        assertTrue(touch(2, 900, 260, 1100, 260))
        assertTrue("40 of 50 pixels", steps.isEmpty())
        assertTrue(touch(2, 900, 195, 1100, 195))
        assertTrue(touch(2, 900, 300, 1100, 300))
        assertEquals(listOf(2, -2), steps)
        assertTrue(touch(secondUp, 900, 300, 1100, 300))
        assertTrue("the finger that is left moves nothing", touch(2, 900, 100))
        assertTrue(touch(1, 900, 100))
        assertFalse("the next touch is an ordinary one", touch(0, 900, 100))
        assertEquals(listOf(2, -2), steps)
    }

    @Test fun aLostEndDoesNotKeepTheNextTouch() {
        assertTrue(touch(secondDown, 900, 300, 1100, 300))
        assertFalse(touch(0, 300, 300))
        assertFalse(touch(2, 300, 200))
    }

    @Test fun theSoundIsFullUntilTheGestureAndNeverStartsSilent() {
        val samples = byteArrayOf(0x00, 0x40, 0x00, 0xC0.toByte())      // 16384, -16384
        val volume = CarVolume()
        assertArrayEquals(samples, samples.clone().also(volume::apply))
        var saved = -1
        val quiet = CarVolume(1) { saved = it }
        assertEquals(3, quiet.level)
        quiet.change(-9)
        assertEquals(0, saved)
        assertArrayEquals(ByteArray(4), samples.clone().also(quiet::apply))
        quiet.change(99)
        assertEquals(CarVolume.MAX, saved)
        val gains = (0..CarVolume.MAX).map(CarVolume::gain)
        assertEquals(gains.sorted(), gains)
        assertEquals(1f, gains.last(), 0f)
        val half = samples.clone().also(CarVolume(CarVolume.MAX).apply { change(-2) }::apply)
        val first = (half[0].toInt() and 0xFF) or (half[1].toInt() shl 8)
        val second = (half[2].toInt() and 0xFF) or (half[3].toInt() shl 8)
        assertTrue("$first", first in 8_000..10_000)
        assertTrue("$second", second in -10_000..-8_000)
    }
}
