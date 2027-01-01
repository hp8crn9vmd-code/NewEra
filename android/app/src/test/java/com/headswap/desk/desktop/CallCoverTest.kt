package com.headswap.desk.desktop

import com.headswap.desk.desktop.CallCover.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallCoverTest {
    @Test fun `a page that is gone for another reason stays gone`() {
        val cover = CallCover()
        assertEquals(Step.NOTHING, cover.look(0, call = true))
        cover.begin(1_000)
        assertEquals(Step.LOOK_AGAIN, cover.look(1_000, call = false))
        assertEquals(Step.LOOK_AGAIN, cover.look(4_900, call = false))
        assertEquals(Step.NOTHING, cover.look(5_000, call = false))
        // A call that comes much later has nothing to do with it.
        assertEquals(Step.NOTHING, cover.look(5_300, call = true))
        assertFalse(cover.comesBack)
    }

    @Test fun `the page of a call goes away once, and its intent is known`() {
        val cover = CallCover()
        cover.begin(0)
        assertEquals(Step.LOOK_AGAIN, cover.look(0, call = false))
        assertEquals(Step.COME_BACK, cover.look(300, call = true))
        assertTrue(cover.comesBack)
        assertEquals(Step.NOTHING, cover.look(600, call = true))
        cover.over()
        assertFalse(cover.comesBack)
    }

    @Test fun `a phone that insists wins for a minute`() {
        val cover = CallCover()
        repeat(CallCover.MOST) { cover.begin(it * 1_000L); assertEquals(Step.COME_BACK, cover.look(it * 1_000L, call = true)); cover.over() }
        cover.begin(9_000)
        assertEquals(Step.NOTHING, cover.look(9_000, call = true))
        cover.begin(70_000)
        assertEquals(Step.COME_BACK, cover.look(70_000, call = true))
    }
}
