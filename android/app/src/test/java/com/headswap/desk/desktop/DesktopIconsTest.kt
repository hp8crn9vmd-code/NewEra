package com.headswap.desk.desktop

import org.junit.Assert.*
import org.junit.Test

class DesktopIconsTest {
    private fun shape(filled: (Int, Int) -> Boolean) = DesktopIcons.shape(100) { x, y -> if (filled(x, y)) 255 else 0 }

    @Test fun squareAndRoundIconsAreCompleteEvenWithAMargin() {
        assertTrue(shape { _, _ -> true }.complete)
        val square = shape { x, y -> x in 10..89 && y in 10..89 }
        assertEquals(DesktopIcons.Shape(10, 10, 90, 90, 6_400), square)
        assertTrue(square.complete)
        assertTrue(shape { x, y -> (x - 50) * (x - 50) + (y - 50) * (y - 50) <= 45 * 45 }.complete)
    }

    @Test fun bareSymbolsGetAPlate() {
        assertFalse(shape { x, y -> x in 45..55 || y in 45..55 }.complete)
        assertFalse(shape { x, y -> x in 5..94 && y in 40..59 }.complete)
        assertFalse(shape { x, y -> y >= x }.complete)
        assertFalse(shape { _, _ -> false }.complete)
    }
}
