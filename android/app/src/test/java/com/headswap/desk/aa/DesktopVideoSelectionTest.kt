package com.headswap.desk.aa

import org.junit.Assert.*
import org.junit.Test

class DesktopVideoSelectionTest {
    @Test fun autoLocksHuNativeGeometryUntilANewTransportSession() {
        val first = DesktopVideoSelection(DesktopResolution.AUTO, 0)
        val mode = first.resolve(1024, 768)
        assertEquals(1024 to 768, mode.outW to mode.outH)
        assertSame(mode, first.resolve(1600, 900)) // repeated INIT / software reconnect
        assertEquals(137, first.densityFor(mode))
        val next = DesktopVideoSelection(DesktopResolution.AUTO, 0).resolve(1280, 720)
        assertEquals(1280 to 720, next.outW to next.outH)
    }
    @Test fun invalidOrMissingInitLocksSafe720FallbackEvenIfValidInitArrivesLater() {
        for ((w, h) in listOf(0 to 0, -2 to 720, 1281 to 720, 720 to 1280, 2560 to 600)) {
            val selection = DesktopVideoSelection(DesktopResolution.AUTO, 0)
            val fallback = selection.resolve(w, h)
            assertEquals(1280 to 720, fallback.outW to fallback.outH)
            assertSame(fallback, selection.resolve(1024, 768))
        }
    }
    @Test fun aScreenLargerThanOneDesktopKeepsItsShape() {
        for ((asked, given) in listOf((2240 to 976) to (1920 to 836), (2560 to 1440) to (1920 to 1080), (1920 to 1200) to (1728 to 1080))) {
            val mode = DesktopVideoSelection(DesktopResolution.AUTO, 0).resolve(asked.first, asked.second)
            assertEquals(given, mode.outW to mode.outH)
        }
    }
    @Test fun aKnownCarComesBeforeTheRequestAndAfterThePerson() {
        val car = CarPicture(1920, 720)
        fun resolve(resolution: DesktopResolution, encodes: (Int, Int) -> Boolean = { _, _ -> true }) =
            DesktopVideoSelection(resolution, 0).resolve(1280, 480, car, encodes).let { it.outW to it.outH }
        assertEquals(1920 to 720, resolve(DesktopResolution.AUTO))
        assertEquals(800 to 480, resolve(DesktopResolution.R800_480))
        assertEquals("the phone cannot encode the car's size", 1280 to 480, resolve(DesktopResolution.AUTO) { w, _ -> w <= 1280 })
        assertEquals("nor any other", 1280 to 720, resolve(DesktopResolution.AUTO) { _, _ -> false })
    }
    @Test fun fixedPresetsIgnoreHuRequestsAndRemainNativeWithoutCroppingOrTouchScaling() {
        for (preset in DesktopResolution.entries.filter { it != DesktopResolution.AUTO && it != DesktopResolution.CUSTOM }) {
            val selection = DesktopVideoSelection(preset, 200)
            val mode = selection.resolve(800, 480)
            assertEquals(preset.width to preset.height, mode.outW to mode.outH)
            assertEquals(mode.outW to mode.outH, mode.aaW to mode.aaH)
            assertEquals(mode.outW - 1 to mode.outH - 1, mode.mapTouch(mode.outW - 1, mode.outH - 1))
            assertTrue(mode.crop.isNone)
            assertTrue(DesktopVideoGeometry.matchesNative(mode))
            assertEquals(200, selection.densityFor(mode))
        }
    }
    @Test fun customFullHdSnapshotPreservesEveryPixelAndRequestedDensity() {
        val selection = DesktopVideoSelection(DesktopResolution.CUSTOM, 640, 1920, 1080)
        val mode = selection.resolve(1280, 720)
        assertEquals(1920 to 1080, mode.outW to mode.outH)
        assertEquals(mode.outW to mode.outH, mode.aaW to mode.aaH)
        assertEquals(1919 to 1079, mode.mapTouch(1919, 1079))
        assertEquals(640, selection.densityFor(mode))
        assertSame(mode, selection.resolve(800, 480))
    }
    @Test fun invalidCustomInputsAreRejectedRatherThanRoundedOrClamped() {
        for ((w, h) in listOf(1921 to 1080, 1920 to 1081, 639 to 480, 640 to 479, 800 to 900)) {
            assertThrows(IllegalArgumentException::class.java) { DesktopVideoSelection(DesktopResolution.CUSTOM, 160, w, h) }
        }
        for (dpi in listOf(-1, 95, 641, Int.MAX_VALUE)) {
            assertThrows(IllegalArgumentException::class.java) { DesktopVideoSelection(DesktopResolution.CUSTOM, dpi, 1920, 1080) }
        }
    }
    @Test fun relativeSizesStayWithinTheLimitsOnEveryScreen() {
        for (size in InterfaceSize.entries) for (preset in DesktopResolution.entries) {
            val selection = DesktopVideoSelection(preset, 0, size = size)
            val mode = selection.resolve()
            val automatic = DesktopGeometryPolicy.density(mode.outH)
            val density = selection.densityFor(mode)
            DesktopGeometryPolicy.requireDensity(density)
            assertEquals("$size $preset", size.percent.compareTo(100), density.compareTo(automatic))
            assertEquals(200, DesktopVideoSelection(preset, 200, size = size).densityFor(mode))
        }
    }
    @Test fun onlySizesThatThePhoneEncodesAreOffered() {
        val small = DesktopResolution.offered(DesktopResolution.AUTO) { w, _ -> w <= 1280 }
        assertEquals(listOf(DesktopResolution.AUTO, DesktopResolution.R800_480, DesktopResolution.R1024_768,
            DesktopResolution.R1280_720, DesktopResolution.CUSTOM), small)
        // The choice in use never disappears from its own list, and an answerless phone hides nothing.
        assertTrue(DesktopResolution.R1920_1080 in DesktopResolution.offered(DesktopResolution.R1920_1080) { w, _ -> w <= 1280 })
        assertEquals(DesktopResolution.entries.toList(), DesktopResolution.offered(DesktopResolution.AUTO) { _, _ -> false })
    }
    @Test fun qualityHasANameOrItsNumber() {
        assertEquals("Balanced", PictureQuality.label(8))
        assertEquals("Up to 12 Mbps", PictureQuality.label(12))
        assertEquals(PictureQuality.entries.sortedBy { it.mbps }, PictureQuality.entries.toList())
    }
    @Test fun proportionalDpiAndBoundedParentPolicyDoNotAdoptLargeChildBuffers() {
        assertEquals(128, DesktopGeometryPolicy.density(720))
        assertEquals(137, DesktopGeometryPolicy.density(768))
        assertEquals(160, DesktopGeometryPolicy.density(900))
        assertTrue(DesktopGeometryPolicy.accepts(640, 480))
        assertTrue(DesktopGeometryPolicy.accepts(1600, 900))
        assertTrue(DesktopGeometryPolicy.accepts(1920, 1080))
        assertFalse(DesktopGeometryPolicy.accepts(3200, 1800))
        assertFalse(DesktopGeometryPolicy.accepts(1023, 768))
        assertFalse(DesktopGeometryPolicy.accepts(800, 902))
        assertFalse(DesktopGeometryPolicy.accepts(480, 640))
        // Unset or unreadable choices follow the head unit's own requested size.
        assertEquals(DesktopResolution.AUTO, DesktopResolution.restore(null))
        assertEquals(DesktopResolution.AUTO, DesktopResolution.restore("corrupt"))
        assertEquals(DesktopResolution.R1280_720, DesktopResolution.restore("R1280_720"))
    }
}
