package com.headswap.desk.desktop

import com.headswap.desk.ui.InterfaceDesign
import com.newera.launcher.core.AppSearch
import com.newera.launcher.core.Contrast
import com.newera.launcher.core.Palette
import org.junit.Assert.*
import org.junit.Test

class DesktopLayoutPolicyTest {
    @Test fun fitsPortraitLandscapeSplitAndTinyReceivers() {
        for (width in listOf(1, 90, 180, 240, 320, 420, 480, 720, 1080, 1920))
            for (height in listOf(1, 100, 180, 320, 720, 1280, 1920))
                for (scale in listOf(1f, 1.15f, 1.5f, 2f)) {
                    val p = DesktopLayoutPolicy.catalog(width, height, scale)
                    assertTrue(p.columns in 1..DesktopLayoutPolicy.MAX_COLUMNS)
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

    @Test fun wholeRowsFillThePage() {
        for (width in listOf(480, 720, 948, 1204, 1460)) for (height in 360..1300) {
            val spec = DesktopLayoutPolicy.catalog(width, height, 1f)
            val span = height - 2 * spec.verticalEdge + spec.gap
            val rows = span / (spec.cardHeight + spec.gap)
            assertTrue(rows >= 1)
            // Unless the icons are already as large as they get, no part of another row is left at the bottom.
            if (spec.iconSize < 96 && spec.iconSize < spec.columnWidth - 2 * spec.cardPadding)
                assertTrue("$width x $height", span - rows * (spec.cardHeight + spec.gap) < rows)
            assertTrue(spec.iconSize >= 56)
            assertTrue(spec.cardHeight >= spec.iconSize + 2 * spec.cardPadding + spec.labelGap + 2 * DesktopLayoutPolicy.NAME_LINE * spec.labelSp - 1)
        }
        // 1280x720 at 200 dpi, beside the dock.
        val usual = DesktopLayoutPolicy.catalog(948, 576, 1f)
        assertEquals(6, usual.columns)
        assertEquals(4, (576 - 24 + usual.gap) / (usual.cardHeight + usual.gap))
        assertTrue(usual.iconSize >= 60 && usual.labelSp >= 18)
    }

    @Test fun appsGrowWhenAllOfThemFitWithRoomToSpare() {
        val many = DesktopLayoutPolicy.catalog(1204, 720, 1f)
        val some = DesktopLayoutPolicy.catalog(1204, 720, 1f, apps = 28)
        assertEquals(7, some.columns)
        assertEquals(many.columns, some.columns)
        assertTrue(some.iconSize > many.iconSize)
        assertTrue(28 / 7 * (some.cardHeight + some.gap) - some.gap <= 720 - 2 * some.verticalEdge)
        assertEquals(many, DesktopLayoutPolicy.catalog(1204, 720, 1f, apps = 60))
        assertEquals(96, DesktopLayoutPolicy.catalog(1204, 720, 1f, apps = 1).iconSize)
        assertEquals(22, some.labelSp)
    }

    @Test fun roomTakenByAMessageMakesFewerButWholeRows() {
        val whole = DesktopLayoutPolicy.catalog(948, 576, 1f)
        val less = DesktopLayoutPolicy.catalog(948, 576, 1f, area = 460)
        assertEquals(whole.columns, less.columns)
        assertEquals(3, (460 + less.gap) / (less.cardHeight + less.gap))
        assertTrue(DesktopLayoutPolicy.catalog(948, 576, 1f, area = 10).cardHeight >= InterfaceDesign.CAR_TARGET_DP)
    }

    @Test fun scrollingStopsAtAWholeRow() {
        assertEquals(0, DesktopLayoutPolicy.rowSnap(0, 100, 8))
        assertEquals(-20, DesktopLayoutPolicy.rowSnap(-20, 100, 8))
        assertEquals(38, DesktopLayoutPolicy.rowSnap(-70, 100, 8))
        assertEquals(4, DesktopLayoutPolicy.rowSnap(-104, 100, 8))
        assertEquals(0, DesktopLayoutPolicy.rowSnap(-20, 0, 8))
    }

    @Test fun openAppsStayInTheDockInTheirOrderAndNoneStandsThereTwice() {
        val map = DesktopAppCatalog.Entry("app.map", "app.map.Main", "Map")
        val music = DesktopAppCatalog.Entry("app.music", "app.music.Main", "Music")
        val radio = DesktopAppCatalog.Entry("app.radio", "app.radio.Main", "Radio")
        val open = listOf(radio.key, map.key, "app.gone/app.gone.Main", music.key)
        assertEquals(listOf(radio, music), DesktopLayoutPolicy.openApps(open, listOf(map, music, radio), pins = listOf(map)))
        assertEquals(emptyList<Any>(), DesktopLayoutPolicy.openApps(emptyList(), listOf(map), emptyList()))
    }

    @Test fun suggestionsUseOnlyFreePlacesInTheDock() {
        assertEquals(3, DesktopLayoutPolicy.suggestions(400, 76, 1))
        assertEquals(1, DesktopLayoutPolicy.suggestions(400, 76, 4))
        assertEquals(0, DesktopLayoutPolicy.suggestions(400, 76, 9))
        assertEquals(0, DesktopLayoutPolicy.suggestions(0, 76, 0))
        assertEquals(0, DesktopLayoutPolicy.suggestions(400, 0, 0))
        assertTrue(DesktopLayoutPolicy.railMusic(576, 76, 38))
        assertFalse(DesktopLayoutPolicy.railMusic(360, 76, 38))
    }

    @Test fun clockNeverTakesTheLastPlaceForAnAppInTheDock() {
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

    @Test fun searchFindsPinnedAppsByLabelOrPackageInCatalogOrder() {
        val music = DesktopAppCatalog.Entry("com.example.audio", "Main", "Música")
        val maps = DesktopAppCatalog.Entry("com.example.maps", "Main", "Maps")
        val apps = listOf(music, maps)
        val search = DesktopAppCatalog.Search(apps)
        assertEquals(listOf(music), search.results(AppSearch.compile("audio musica")))
        assertEquals(apps, search.results(AppSearch.compile("example")))
        assertTrue(search.results(AppSearch.compile("camera")).isEmpty())
    }

    @Test fun projectedThemesKeepLabelsAndFocusReadable() {
        for (theme in Palette.ALL) {
            val colors = theme.forProjection()
            for (surface in colors.textSurfaces()) {
                assertTrue(Contrast.ratio(colors.text(), surface) >= Contrast.AA_TEXT)
                assertTrue(Contrast.ratio(colors.textMuted(), surface) >= Contrast.AA_TEXT)
                assertTrue(Contrast.ratio(colors.accent(), surface) >= 3.0)
            }
        }
    }

    @Test fun textAndFocusContrastOnDesktopSurfaces() {
        for (surface in listOf(InterfaceDesign.BACKGROUND, InterfaceDesign.SURFACE)) {
            assertTrue(Contrast.ratio(InterfaceDesign.TEXT, surface) >= Contrast.AA_TEXT)
            assertTrue(Contrast.ratio(InterfaceDesign.MUTED, surface) >= Contrast.AA_TEXT)
        }
        assertTrue(Contrast.ratio(InterfaceDesign.ACCENT, InterfaceDesign.BACKGROUND) >= 3.0)
    }

    @Test fun sixPlacesStandEvenlyAndTheFingerFindsEach() {
        for ((width, height, columns) in listOf(Triple(924, 600, 3), Triple(700, 480, 3), Triple(620, 1280, 2), Triple(1820, 720, 3), Triple(560, 330, 3))) {
            val spots = DesktopLayoutPolicy.spots(width, height, 20, 180, 300)
            assertEquals(columns, spots.columns)
            val last = DesktopSpots.COUNT - 1
            assertTrue("They stand on the desktop", spots.x(0) >= 20 && spots.y(0) >= 20 && spots.x(last) + spots.width <= width - 20 && spots.y(last) + spots.height <= height - 20)
            assertEquals("In the middle", spots.x(0).toFloat(), (width - spots.x(last) - spots.width).toFloat(), 1f)
            assertEquals(spots.y(0).toFloat(), (height - spots.y(last) - spots.height).toFloat(), 1f)
            assertEquals("The same distance on all sides", 20, spots.x(1) - spots.x(0) - spots.width)
            assertEquals(20, spots.y(columns) - spots.y(0) - spots.height)
            assertTrue("A target for the car", minOf(spots.width, spots.height) >= InterfaceDesign.CAR_TARGET_DP)
            for (place in 0..last) {
                assertEquals(place, spots.at(spots.x(place) + 2f, spots.y(place) + 2f))
                assertEquals(place, spots.at(spots.x(place) + spots.width - 2f, spots.y(place) + spots.height - 2f))
            }
            assertEquals("Beside the group it is the nearest", 0, spots.at(1f, 1f))
            assertEquals(last, spots.at(width - 1f, height - 1f))
            for ((x, y) in listOf(-1f to 5f, 5f to -1f, width + 1f to 5f, 5f to height + 1f)) assertEquals(-1, spots.at(x, y))
        }
    }
}
