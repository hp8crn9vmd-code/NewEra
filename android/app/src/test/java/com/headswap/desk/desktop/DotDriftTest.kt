package com.headswap.desk.desktop

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class DotDriftTest {
    private val step = 40f
    private val dots = DotDrift(1000f, 560f, step, 68)
    private val all = 0 until dots.count

    /** A grid would show the same distance and the same rows everywhere. */
    @Test fun theDotsStandInNoOrder() {
        val nearest = all.map { i -> all.filter { it != i }.minOf { hypot(dots.x(i, 0f) - dots.x(it, 0f), dots.y(i, 0f) - dots.y(it, 0f)) } }
        assertTrue("The distances differ: ${nearest.min()}..${nearest.max()}", nearest.max() > 3 * nearest.min())
        for (pixel in 0..560 step 8) assertTrue("A row at $pixel", all.count { abs(dots.y(it, 0f) - pixel) < 1f } < dots.count / 20)
    }

    @Test fun noPartOfTheScreenStaysEmptyOrFull() {
        for (second in 0..1200 step 30) for (x in 0 until 1000 step 200) for (y in 0 until 560 step 140) {
            val here = all.count { dots.x(it, second.toFloat()) in x.toFloat()..x + 200f && dots.y(it, second.toFloat()) in y.toFloat()..y + 140f }
            assertTrue("$here dots at $x,$y after $second s", here in 5..40)
        }
    }

    /** Calm: a dot needs seconds for the width of a finger. And none goes the same way as another. */
    @Test fun eachDotGoesItsOwnWayAndSlowly() {
        val ways = HashSet<Int>()
        for (i in all) {
            var fastest = 0f
            for (second in 0..300) fastest = maxOf(fastest, hypot(dots.x(i, second + 1f) - dots.x(i, second.toFloat()), dots.y(i, second + 1f) - dots.y(i, second.toFloat())))
            assertTrue("Too fast: $fastest", fastest < step / 2)
            assertTrue("It stands still", fastest > step / 40)
            ways += ((dots.x(i, 10f) - dots.x(i, 0f)) * 100).toInt() * 31 + ((dots.y(i, 10f) - dots.y(i, 0f)) * 100).toInt()
        }
        assertTrue("${ways.size} ways of ${dots.count}", ways.size > dots.count * 9 / 10)
    }

    @Test fun mostDotsAreSmallAndTheLightNeverJumps() {
        assertTrue(all.count { dots.size(it) < .35f } > dots.count / 2)
        assertTrue(all.any { dots.size(it) > .8f })
        for (i in all) for (second in 0..60) {
            val light = dots.light(i, second.toFloat())
            assertTrue("$light", light in .15f..1.02f)
            assertTrue(abs(dots.light(i, second + .066f) - light) < .03f)
        }
    }

    @Test fun theSameSkyComesBackAndLargeScreensStayLight() {
        val again = DotDrift(1000f, 560f, step, 68)
        assertEquals(dots.x(7, 3f), again.x(7, 3f), 0f)
        assertEquals(700, DotDrift(8000f, 4000f, step, 1).count)
        assertTrue(DotDrift(1f, 1f, step, 1).count >= 1)
    }
}
