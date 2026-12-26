package com.headswap.desk.desktop

import com.headswap.desk.dex.EmbeddedDisplayPolicy
import org.junit.Assert.*
import org.junit.Test

class AppScaleTest {
    @Test fun aSmallerAppGetsMoreRoomAtTheSameDensity() {
        assertArrayEquals(intArrayOf(1829, 1029, 128), AppScale.SMALL.geometry(1280, 720, 128))
        assertArrayEquals(intArrayOf(1506, 847, 128), AppScale.SMALLER.geometry(1280, 720, 128))
    }

    @Test fun aLargerAppGetsMoreDensityInTheSameWindow() {
        assertArrayEquals(intArrayOf(1280, 720, 154), AppScale.LARGER.geometry(1280, 720, 128))
        assertArrayEquals(intArrayOf(1280, 720, 179), AppScale.LARGEST.geometry(1280, 720, 128))
        assertArrayEquals(intArrayOf(1280, 720, 640), AppScale.LARGEST.geometry(1280, 720, 640))
    }

    @Test fun anAppWithoutAChoiceKeepsTheWindow() {
        assertArrayEquals(intArrayOf(1280, 720, 128), AppScale.geometry(null, 1280, 720, 128))
        assertArrayEquals(intArrayOf(2560, 1440, 320), AppScale.FINER.geometry(1280, 720, 160))
    }

    /** Every window of every car screen stays within what the display service accepts, and keeps its shape. */
    @Test fun noSizeLeavesTheLimitsOfTheDisplayService() {
        for (scale in AppScale.entries) for ((w, h) in listOf(1920 to 1080, 1920 to 720, 1280 to 720, 800 to 480, 200 to 900, 60 to 40))
            for (dpi in listOf(96, 128, 192, 320, 640)) {
                val (width, height, density) = scale.geometry(w, h, dpi).toList()
                EmbeddedDisplayPolicy.requireSize(width, height, density)
                val shape = maxOf(w, 128).toDouble() / maxOf(h, 128)
                assertEquals("$scale ${w}x$h", shape, width.toDouble() / height, shape * 0.01)
            }
    }

    @Test fun choicesSurviveAndOneUnreadableLineCostsOnlyItself() {
        val chosen = mapOf("example.maps" to AppScale.FINER, "example.music" to AppScale.LARGER)
        assertEquals(chosen, AppScale.restore(AppScale.store(chosen)))
        assertEquals(mapOf("example.maps" to AppScale.SMALL),
            AppScale.restore(setOf("example.maps|SMALL", "example.other|HUGE", "|SMALL", "example.none", "")))
    }
}
