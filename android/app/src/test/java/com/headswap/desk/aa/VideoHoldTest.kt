package com.headswap.desk.aa

import org.junit.Assert.*
import org.junit.Test

/** The cases of HeadSwap's VideoHoldTest. */
class VideoHoldTest {
    private fun picture(at: Long) = VideoHold.Picture(ByteArray(1), false, at * 1000, at)

    @Test fun withoutADelayPicturesPassBy() {
        val hold = VideoHold()
        assertFalse(hold.hold(picture(0)))
        assertNull(hold.due(0))
    }

    @Test fun keptPicturesLeaveInTheirOrderAfterTheDelay() {
        val hold = VideoHold().apply { start(500) }
        val first = picture(100); val second = picture(133)
        assertTrue(hold.hold(first)); assertTrue(hold.hold(second))
        assertNull(hold.due(599))
        assertSame(first, hold.due(600)); assertNull(hold.due(600))
        assertSame(second, hold.due(633))
        assertEquals(0, hold.size)
    }

    @Test fun aPictureNeverOvertakesAKeptOne() {
        val hold = VideoHold().apply { start(500) }
        val first = picture(0); val second = picture(10)
        hold.hold(first); hold.start(0)
        assertTrue(hold.hold(second))
        assertSame(first, hold.due(10)); assertSame(second, hold.due(10))
        assertFalse(hold.hold(picture(20)))
    }

    @Test fun droppingEndsTheDelayToo() {
        val hold = VideoHold().apply { start(500) }
        hold.hold(picture(0)); hold.hold(picture(33))
        assertEquals(2, hold.drop())
        assertEquals(0L, hold.delayMs)
        assertNull(hold.due(5000)); assertFalse(hold.hold(picture(50)))
        assertEquals(0, hold.drop())
    }

    @Test fun onlyAVideoOnAnUntouchedScreenWaits() {
        assertEquals(0L, VideoHold.target(0, true, 10_000))
        assertEquals(0L, VideoHold.target(500, false, 10_000))
        assertEquals(0L, VideoHold.target(500, true, 2_000))
        assertEquals(500L, VideoHold.target(500, true, 2_500))
    }
}
