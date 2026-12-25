package com.headswap.desk.desktop

import com.headswap.desk.ui.InterfaceDesign
import org.junit.Assert.*
import org.junit.Test

class DesktopLayoutPolicyTest {
    @Test fun fitsPortraitLandscapeSplitAndTinyReceivers() {
        for (width in listOf(1, 90, 180, 240, 320, 420, 480, 720, 1080, 1920))
            for (height in listOf(1, 100, 180, 320, 720, 1280, 1920))
                for (scale in listOf(1f, 1.15f, 1.5f, 2f)) {
                    val p = DesktopLayoutPolicy.catalog(width, height, scale)
                    assertTrue(p.columns in 1..6)
                    assertTrue(p.columnWidth >= 1)
                    assertTrue(p.columns * p.columnWidth + (p.columns - 1) * p.gap + 2 * p.edge <= width)
                    assertTrue(p.iconSize + 2 * p.cardPadding <= p.columnWidth)
                    assertTrue(p.cardHeight >= InterfaceDesign.CAR_TARGET_DP)
                    assertTrue(p.cardPadding >= 0 && p.iconSize + 2 * p.cardPadding + p.labelGap <= p.cardHeight)
                }
    }

    @Test fun largeTextIncreasesCardHeightWithoutReducingTouchTarget() {
        val standard = DesktopLayoutPolicy.catalog(390, 840, 1f)
        val large = DesktopLayoutPolicy.catalog(390, 840, 2f)
        assertTrue(large.cardHeight > standard.cardHeight)
        assertTrue(large.columns <= standard.columns)
    }

    @Test fun wideScreenUsesMoreColumnsWithoutOvercrowding() {
        assertTrue(DesktopLayoutPolicy.catalog(1000, 500, 1f).columns >
            DesktopLayoutPolicy.catalog(320, 900, 1f).columns)
    }

    @Test fun showsOneMoreRowWhenItNearlyFits() {
        fun rows(height: Int) = DesktopLayoutPolicy.catalog(1024, height, 1f).let {
            (height - 2 * it.verticalEdge + it.gap).toFloat() / (it.cardHeight + it.gap) to it
        }
        // 1280×720 at 200 dpi: the fourth row used to be cut off.
        val (visible, tight) = rows(576)
        assertTrue("$visible rows", visible >= 4f)
        assertEquals(10, tight.cardPadding)
        // With room for only half a row the cards keep their size.
        val (_, normal) = rows(500)
        assertEquals(12, normal.cardPadding)
        assertTrue(normal.cardHeight > tight.cardHeight)
        for (height in 200..1300) {
            val spec = DesktopLayoutPolicy.catalog(1024, height, 1f)
            assertTrue(spec.cardPadding >= 6)
            assertTrue(spec.cardHeight >= spec.iconSize + 2 * spec.cardPadding + spec.labelGap + 2 * 1.4 * spec.labelSp - 1)
        }
    }

    @Test fun clockNeverTakesTheDockFromTwoPinnedApps() {
        assertTrue(DesktopLayoutPolicy.railClock(576, 76, 34))
        assertTrue(DesktopLayoutPolicy.railClock(338, 76, 34))
        assertFalse(DesktopLayoutPolicy.railClock(337, 76, 34))
        assertFalse(DesktopLayoutPolicy.railClock(120, 40, 34))
    }

    @Test fun clockUsesEnglishDigitsOnAnArabicPhone() {
        assertEquals("20:06", DesktopLayoutPolicy.latinDigits("\u0662\u0660:\u0660\u0666"))
        assertEquals("9:41", DesktopLayoutPolicy.latinDigits("9:41"))
        assertEquals("12:30", DesktopLayoutPolicy.latinDigits("\u06f1\u06f2:\u06f3\u06f0"))
    }

    @Test fun basicModePrioritizesTwoVisibleEssentialApps() {
        for (width in listOf(200, 320, 480, 720, 1280, 1920)) {
            val spec = DesktopLayoutPolicy.catalog(width, 720, 1f, maxColumns = 2)
            assertTrue(spec.columns in 1..2)
            assertTrue(spec.cardHeight >= InterfaceDesign.CAR_TARGET_DP)
            assertTrue(spec.columns * spec.columnWidth + (spec.columns - 1) * spec.gap + 2 * spec.edge <= width)
        }
    }

    @Test fun pinsNeverDuplicateInGridAndDashboardRetainsAllApps() {
        val a = DesktopAppCatalog.Entry("maps", "Main", "Maps")
        val b = DesktopAppCatalog.Entry("phone", "Main", "Phone")
        val c = DesktopAppCatalog.Entry("music", "Main", "Music")
        val catalog = listOf(a, b, c)
        assertEquals(listOf(b, c), DesktopLayoutPolicy.visibleApps(catalog, listOf(a), true))
        assertEquals(catalog, DesktopLayoutPolicy.visibleApps(catalog, listOf(a), false))
        assertEquals(catalog, DesktopLayoutPolicy.visibleApps(catalog, emptyList(), true))
        assertEquals(emptyList<DesktopAppCatalog.Entry>(), DesktopLayoutPolicy.visibleApps(catalog, catalog, true))
        assertEquals(catalog, DesktopLayoutPolicy.visibleApps(catalog + b, emptyList(), true))
    }

    @Test fun textAndFocusContrastOnDesktopSurfaces() {
        for (surface in listOf(0xff18242f.toInt(), 0xff202b35.toInt(), 0xff304653.toInt(), 0xff0a1016.toInt())) {
            assertTrue(InterfaceDesign.contrast(InterfaceDesign.TEXT, surface) >= 4.5)
            assertTrue(InterfaceDesign.contrast(InterfaceDesign.MUTED, surface) >= 4.5)
            assertTrue(InterfaceDesign.contrast(InterfaceDesign.ACCENT, surface) >= 3.0)
        }
    }
}
