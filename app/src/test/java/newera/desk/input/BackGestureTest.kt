package newera.desk.input

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackGestureTest {
    private var now = 10_000L
    private val g = BackGesture(400) { now }

    @Test fun doublePressWithinWindow() {
        assertFalse(g.press())
        now += 300
        assertTrue(g.press())
    }

    @Test fun slowPressesStaySingle() {
        assertFalse(g.press())
        now += 600
        assertFalse(g.press())
    }

    @Test fun thirdPressStartsOver() {
        g.press(); now += 100; g.press()
        now += 100
        assertFalse(g.press())
    }
}
