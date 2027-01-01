package com.headswap.desk.desktop

import com.newera.launcher.core.Contrast
import com.newera.launcher.core.Palette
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
            assertTrue("Too fast: $fastest", fastest < step / 4)
            assertTrue("It stands still", fastest > step / 80)
            assertTrue("Not calm: $fastest", fastest < step / 7)
            ways += ((dots.x(i, 10f) - dots.x(i, 0f)) * 100).toInt() * 31 + ((dots.y(i, 10f) - dots.y(i, 0f)) * 100).toInt()
        }
        assertTrue("${ways.size} ways of ${dots.count}", ways.size > dots.count * 9 / 10)
    }

    @Test fun mostDotsAreSmallAndTheLightNeverJumps() {
        assertTrue(all.count { dots.size(it) < .35f } > dots.count / 2)
        assertTrue(all.any { dots.size(it) > .8f })
        for (i in all) for (second in 0..60) {
            val light = dots.light(i, second.toFloat())
            assertTrue("$light", light in .2f..1.02f)
            assertTrue(abs(dots.light(i, second + .066f) - light) < .006f)
        }
    }

    @Test fun theSameSkyComesBackAndLargeScreensStayLight() {
        val again = DotDrift(1000f, 560f, step, 68)
        assertEquals(dots.x(7, 3f), again.x(7, 3f), 0f)
        assertEquals(700, DotDrift(8000f, 4000f, step, 1).count)
        assertTrue(DotDrift(1f, 1f, step, 1).count >= 1)
    }

    @Test fun aRingRunsOutAndEnds() {
        assertTrue(DotDrift.ring(.3f, .4f) > .6f)
        assertTrue(DotDrift.ring(1f, .4f) < .01f)
        assertEquals(0f, DotDrift.ring(.1f, DotDrift.RING_S), 0f)
        assertEquals(0f, DotDrift.ring(0f, -1f), 0f)
    }

    /** The dock stands at the left edge of the desktop, so its glass ends at 0. */
    @Test fun aDotAndItsReflectionInTheDockMeetAtTheEdge() {
        val dock = DotDrift.Mirror.of(-72f, 6f, 72f, 560f, 30f, wall = true)
        assertTrue("Nearer to the edge, nearer in the glass", dock.x(10f) > dock.x(40f))
        assertEquals(72f, dock.x(0f), .01f)
        assertEquals("At the same height", 300f - 6f, dock.y(300f), .01f)
        assertEquals("Far away it is not seen", 0f, dock.light(400f, 300f), 0f)
        assertEquals(1f, dock.light(50f, 300f), .001f)
    }

    @Test fun aPlateShowsWhatIsAroundIt() {
        val plate = DotDrift.Mirror.of(200f, 100f, 180f, 140f, 30f, wall = false)
        assertEquals("The middle stays the middle", 90f, plate.x(290f), .01f)
        assertEquals(70f, plate.y(170f), .01f)
        assertTrue("A dot beside the plate is in it too", plate.light(190f, 170f) > 0f)
        assertTrue("And goes the same way", plate.x(300f) > plate.x(290f))
        for (outside in listOf(160f to 170f, 420f to 170f, 290f to 60f, 290f to 280f)) assertEquals(0f, plate.light(outside.first, outside.second), 0f)
    }

    /** The brightest light in the glass, right behind a letter. */
    @Test fun namesStayReadableAboveTheLights() {
        fun white(over: Int, part: Float) = (over + (255 - over) * part).toInt()
        fun lit(color: Int, part: Float) = (0xff shl 24) or (white(color shr 16 and 255, part) shl 16) or (white(color shr 8 and 255, part) shl 8) or white(color and 255, part)
        for (theme in Palette.ALL) {
            val colors = theme.forProjection()
            val light = DotDrift.GLASS_GLOW * DotDrift.Mirror.WORDS * if (theme === Palette.NIGHT) DotDrift.NIGHT else 1f
            val ratio = Contrast.ratio(colors.text(), lit(colors.surfaceHigh(), light))
            assertTrue("${theme.id()}: $ratio", ratio >= Contrast.AA_TEXT + 1)
        }
        val plate = DotDrift.Mirror.of(0f, 0f, 200f, 200f, 0f, wall = false)
        assertEquals("Bright beside the icon", 1f, plate.light(100f, 60f), 0f)
        for (y in 116..160) assertEquals("Weak behind the name", DotDrift.Mirror.WORDS, plate.light(100f, y.toFloat()), .001f)
        val dock = DotDrift.Mirror.of(-70f, 0f, 70f, 500f, 0f, wall = true)
        assertEquals("And behind the clock", DotDrift.Mirror.WORDS, dock.light(40f, 30f), .001f)
    }
}
