package com.headswap.desk.cluster

import com.headswap.desk.aa.AaMeta
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Arrows as navigation apps draw them: thin or thick, with a filled or an open head, upright or shifted. */
class ArrowReaderTest {
    private val side = ArrowReader.SIDE

    private class Pen(val side: Int) {
        val picture = IntArray(side * side)
        fun line(x0: Double, y0: Double, x1: Double, y1: Double, width: Double, alpha: Int = 255) = each { x, y ->
            val dx = x1 - x0; val dy = y1 - y0
            val along = (((x - x0) * dx + (y - y0) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            if (hypot(x - x0 - along * dx, y - y0 - along * dy) <= width / 2) alpha else 0
        }
        /** A filled triangle with its tip in the direction [angle], 0 is up, clockwise. */
        fun head(x: Double, y: Double, angle: Double, size: Double) {
            val fx = sin(angle); val fy = -cos(angle)
            each { px, py ->
                val forward = (px - x) * fx + (py - y) * fy
                val aside = kotlin.math.abs((px - x) * -fy + (py - y) * fx)
                if (forward in 0.0..size && aside <= (size - forward) * 0.8) 255 else 0
            }
        }
        fun open(x: Double, y: Double, angle: Double, size: Double, width: Double) {
            for (barb in listOf(2.36, -2.36)) line(x, y, x + sin(angle + barb) * size, y - cos(angle + barb) * size, width)
        }
        private fun each(alpha: (Double, Double) -> Int) {
            for (i in picture.indices) picture[i] = maxOf(picture[i], alpha(i % side + 0.5, i / side + 0.5))
        }
    }

    /** The stem goes up from ([x], 44) to [bend], then in the direction of [degrees]. */
    private fun turn(degrees: Double, width: Double, filled: Boolean, x: Double, bend: Double, length: Double): IntArray {
        val pen = Pen(side)
        val angle = Math.toRadians(degrees)
        val ex = x + sin(angle) * length; val ey = bend - cos(angle) * length
        pen.line(x, 44.0, x, bend, width)
        pen.line(x, bend, ex, ey, width)
        if (filled) pen.head(ex, ey, angle, width * 2.2) else pen.open(ex, ey, angle, width * 2, width)
        return pen.picture
    }

    @Test fun everyTurnIsReadInEveryStyle() {
        for ((degrees, expected) in listOf(0.0 to AaMeta.T_FRONT, 45.0 to AaMeta.T_RIGHT_FRONT, 90.0 to AaMeta.T_RIGHT, 135.0 to AaMeta.T_RIGHT_BACK,
            -45.0 to AaMeta.T_LEFT_FRONT, -90.0 to AaMeta.T_LEFT, -135.0 to AaMeta.T_LEFT_BACK))
            for (width in listOf(4.0, 5.0, 6.0)) for (filled in listOf(true, false)) for (shift in listOf(-2.0, 0.0, 2.0)) {
                if (!filled && width > (if (kotlin.math.abs(degrees) > 90) 4 else 5)) continue // The barbs would touch the stem.
                val x = 24.0 - sin(Math.toRadians(degrees)) * 14 + shift
                assertEquals("$degrees° width $width filled $filled shift $shift", expected,
                    ArrowReader.read(turn(degrees, width, filled, x, if (kotlin.math.abs(degrees) > 90) 14.0 else 24.0, if (degrees == 0.0) 10.0 else 22.0)))
            }
    }

    @Test fun aUTurnIsReadOnBothSides() {
        for (direction in listOf(1, -1)) for (low in listOf(30.0, 36.0)) {
            val pen = Pen(side)
            val x = 24.0 - direction * 9
            val round = (0..12).map { step ->
                val angle = Math.PI * step / 12
                x + direction * 9 * (1 - cos(angle)) to 16 - 9 * sin(angle)
            }
            pen.line(x, 44.0, x, 16.0, 4.0)
            round.zipWithNext { (ax, ay), (bx, by) -> pen.line(ax, ay, bx, by, 4.0) }
            pen.line(x + direction * 18, 16.0, x + direction * 18, low, 4.0)
            pen.head(x + direction * 18, low, Math.PI, 8.0)
            assertEquals("direction $direction down to $low", AaMeta.T_BACK, ArrowReader.read(pen.picture))
        }
    }

    @Test fun aFaintRoadBehindTheArrowIsNotPartOfIt() {
        val pen = Pen(side)
        pen.line(20.0, 44.0, 20.0, 4.0, 5.0, alpha = 90)
        val arrow = turn(90.0, 5.0, true, 20.0, 22.0, 14.0)
        assertEquals(AaMeta.T_RIGHT, ArrowReader.read(IntArray(arrow.size) { maxOf(arrow[it], pen.picture[it]) }))
    }

    @Test fun anArrowOnAColouredPlateIsRead() {
        val arrow = turn(-90.0, 5.0, true, 38.0, 24.0, 22.0)
        val plate = IntArray(arrow.size) { if (arrow[it] > 127) 0xFFFFFFFF.toInt() else 0xFF1B7F4B.toInt() }
        assertEquals(AaMeta.T_LEFT, ArrowReader.picture(plate))
        assertEquals(AaMeta.T_LEFT, ArrowReader.picture(IntArray(arrow.size) { arrow[it] shl 24 }))
        assertNull(ArrowReader.picture(IntArray(arrow.size) { 0xFF1B7F4B.toInt() }))
        assertNull(ArrowReader.picture(IntArray(arrow.size)))
    }

    @Test fun otherPicturesHaveNoDirection() {
        val pictures = mapOf(
            "empty" to Pen(side),
            "logo" to Pen(side).apply { line(24.0, 24.0, 24.1, 24.0, 40.0) },
            "stem without a head" to Pen(side).apply { line(24.0, 44.0, 24.0, 6.0, 5.0) },
            "two arms" to Pen(side).apply {
                line(24.0, 44.0, 24.0, 28.0, 4.0); line(24.0, 28.0, 10.0, 12.0, 4.0); line(24.0, 28.0, 38.0, 12.0, 4.0)
                head(10.0, 12.0, -0.7, 8.0); head(38.0, 12.0, 0.7, 8.0)
            },
            "flag" to Pen(side).apply { line(10.0, 44.0, 10.0, 6.0, 4.0); line(10.0, 6.0, 36.0, 6.0, 4.0); line(36.0, 6.0, 36.0, 22.0, 4.0); line(36.0, 22.0, 10.0, 22.0, 4.0) },
            "pin" to Pen(side).apply { for (i in 0..24) { val a = Math.PI * 2 * i / 24; line(24 + 12 * cos(a), 18 + 12 * sin(a), 24 + 12 * cos(a + .3), 18 + 12 * sin(a + .3), 5.0) }; line(24.0, 30.0, 24.0, 44.0, 4.0) },
            "two pieces" to Pen(side).apply { line(10.0, 44.0, 10.0, 10.0, 4.0); head(10.0, 10.0, 0.0, 8.0); line(36.0, 44.0, 36.0, 10.0, 4.0) },
        )
        for ((name, pen) in pictures) assertNull(name, ArrowReader.read(pen.picture))
    }
}
