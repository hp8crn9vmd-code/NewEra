package newera.desk.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchTranslatorTest {
    private var now = 1000L
    private val t = TouchTranslator { now }
    private fun p(id: Int, x: Int, y: Int) = Pointer(id, x.toFloat(), y.toFloat())
    private fun actions(frames: List<PointerFrame>) = frames.map { it.action }

    @Test fun singleFingerDrag() {
        assertEquals(listOf(0), actions(t.translate(0, listOf(p(0, 10, 10)), false)))
        now += 16
        val move = t.translate(2, listOf(p(0, 20, 30)), false).single()
        assertEquals(2, move.action)
        assertEquals(1000L, move.downTime)
        assertEquals(20f, move.pointers.single().x)
        now += 16
        val up = t.translate(1, listOf(p(0, 25, 35)), false).single()
        assertEquals(1, up.action)
        assertEquals(35f, up.pointers.single().y)
    }

    @Test fun secondFingerUsesPointerIndex() {
        t.translate(0, listOf(p(0, 10, 10)), false)
        val add = t.translate(5 or (1 shl 8), listOf(p(0, 10, 10), p(1, 50, 50)), false).single()
        assertEquals(5 or (1 shl 8), add.action)
        assertEquals(2, add.pointers.size)
        val lift = t.translate(6 or (1 shl 8), listOf(p(0, 10, 10), p(1, 50, 50)), false).single()
        assertEquals(6 or (1 shl 8), lift.action)
        assertEquals(2, lift.pointers.size)
        assertEquals(1, t.translate(1, listOf(p(0, 10, 10)), false).single().pointers.size)
    }

    @Test fun upWithTwoFingersLiftsTheSecondFirst() {
        t.translate(0, listOf(p(0, 1, 1), p(1, 9, 9)), false)
        assertEquals(listOf(6 or (1 shl 8), 1), actions(t.translate(1, listOf(p(0, 1, 1)), false)))
    }

    @Test fun strayEventsWithoutDownAreDropped() {
        assertTrue(t.translate(2, listOf(p(0, 1, 1)), false).isEmpty())
        assertTrue(t.translate(1, listOf(p(0, 1, 1)), false).isEmpty())
        assertTrue(t.translate(3, listOf(p(0, 1, 1)), false).isEmpty())
    }

    @Test fun newDownCancelsAnOpenGesture() {
        t.translate(0, listOf(p(0, 1, 1)), false)
        assertEquals(listOf(3, 0), actions(t.translate(0, listOf(p(0, 5, 5)), false)))
    }

    @Test fun gestureClickBecomesTap() {
        val tap = t.translate(3, listOf(p(0, 40, 60)), true)
        assertEquals(listOf(0, 1), actions(tap))
        assertTrue(tap[1].eventTime > tap[0].eventTime)
    }

    @Test fun clickRightAfterRawTapIsNotRepeated() {
        t.translate(0, listOf(p(0, 40, 60)), true)
        t.translate(1, listOf(p(0, 40, 60)), true)
        now += 50
        assertTrue(t.translate(3, listOf(p(0, 40, 60)), true).isEmpty())
        now += 1000
        assertEquals(2, t.translate(3, listOf(p(0, 40, 60)), true).size)
    }

    @Test fun resetCancelsOnlyWhenActive() {
        assertTrue(t.reset().isEmpty())
        t.translate(0, listOf(p(0, 1, 1)), false)
        assertEquals(listOf(3), actions(t.reset()))
        assertTrue(t.reset().isEmpty())
    }
}
