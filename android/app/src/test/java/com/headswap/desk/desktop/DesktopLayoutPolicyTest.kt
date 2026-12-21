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
                    if (height < 260 || width < 480 || scale > 1.3f) assertFalse(p.clock)
                }
    }

    @Test fun largeTextIncreasesCardHeightWithoutReducingTouchTarget() {
        val standard = DesktopLayoutPolicy.catalog(390, 840, 1f)
        val large = DesktopLayoutPolicy.catalog(390, 840, 2f)
        assertTrue(large.cardHeight > standard.cardHeight)
        assertTrue(large.columns <= standard.columns)
    }

    @Test fun tallNarrowCatalogCanUseAThirdLabelLineWithoutCrowdingShortScreens() {
        assertEquals(3, DesktopLayoutPolicy.catalog(320, 660, 1f).labelLines)
        assertEquals(2, DesktopLayoutPolicy.catalog(320, 250, 1f).labelLines)
        val fallback = DesktopAppCatalog.Entry("example.reader", "example.reader.Main", "example.reader.Main")
        assertEquals("Main", fallback.displayLabel)
        assertEquals("example.reader.Main", fallback.label)
        assertEquals("Local news", fallback.copy(label = "Local news").displayLabel)
    }

    @Test fun wideScreenUsesMoreColumnsWithoutOvercrowding() {
        assertTrue(DesktopLayoutPolicy.catalog(1000, 500, 1f).columns >
            DesktopLayoutPolicy.catalog(320, 900, 1f).columns)
    }

    @Test fun shortDisplaysKeepATapTargetAndMoveLabelsBesideAppIcons() {
        val short = DesktopLayoutPolicy.catalog(540, 180, 1f)
        val tall = DesktopLayoutPolicy.catalog(540, 500, 1f)
        assertTrue(short.horizontalCards)
        assertEquals(InterfaceDesign.CAR_TARGET_DP, short.cardHeight)
        assertFalse(tall.horizontalCards)
        assertTrue(tall.cardHeight > short.cardHeight)

        val split = DesktopLayoutPolicy.catalog(360, 120, 2f)
        assertFalse(split.header)
        assertFalse(split.notice)
        assertFalse(split.clock)
        assertTrue(split.cardHeight + 2 * split.verticalEdge <= 120)
    }

    @Test fun railUsesLabelsWhenTheyCanFitBesideTouchAndIconRequirements() {
        assertTrue(DesktopLayoutPolicy.railLabels(76, 76, 1.3f))
        assertFalse(DesktopLayoutPolicy.railLabels(54, 76, 1f))
        assertFalse(DesktopLayoutPolicy.railLabels(76, 56, 1f))
        assertFalse(DesktopLayoutPolicy.railLabels(76, 76, 2f))
    }

    @Test fun headerRecoveryOnlyUsesSpaceThatCanKeepAnAppCardVisible() {
        val wide = DesktopLayoutPolicy.catalog(520, 235, 1f)
        assertTrue(wide.recoveryInHeader)
        assertTrue(wide.cardHeight + 2 * wide.verticalEdge +
            DesktopLayoutPolicy.HEADER_ACTION_HEIGHT_DP + wide.gap <= 235)
        assertFalse(DesktopLayoutPolicy.catalog(320, 235, 1f).recoveryInHeader)
        assertFalse(DesktopLayoutPolicy.catalog(520, 138, 1f).recoveryInHeader)
        assertFalse(DesktopLayoutPolicy.catalog(520, 235, 1.75f).recoveryInHeader)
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
        for (surface in listOf(0xff23323f.toInt(), 0xff17232e.toInt(), 0xff254351.toInt(),
            0xff364b5c.toInt(), 0xff304653.toInt(), InterfaceDesign.BACKGROUND)) {
            assertTrue(InterfaceDesign.contrast(InterfaceDesign.TEXT, surface) >= 4.5)
            assertTrue(InterfaceDesign.contrast(InterfaceDesign.MUTED, surface) >= 4.5)
            assertTrue(InterfaceDesign.contrast(InterfaceDesign.ACCENT, surface) >= 3.0)
        }
    }
}
