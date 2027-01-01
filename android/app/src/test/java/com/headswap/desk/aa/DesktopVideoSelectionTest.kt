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
        for ((w, h) in listOf(0 to 0, -2 to 720, 96 to 54)) {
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
    @Test fun everyShapeOfScreenKeepsItsShapeOrTheNearestOne() {
        for ((asked, given) in listOf((800 to 400) to (960 to 480), (854 to 480) to (854 to 480), (2560 to 600) to (1920 to 450),
            (1920 to 384) to (1920 to 400), (400 to 240) to (800 to 480), (1025 to 601) to (1024 to 600), (3840 to 1080) to (1920 to 540),
            (720 to 1280) to (720 to 1280), (960 to 1280) to (960 to 1280), (1200 to 1920) to (1080 to 1728), (1440 to 2560) to (1080 to 1920),
            (480 to 800) to (480 to 800), (600 to 2560) to (450 to 1920), (400 to 400) to (640 to 640), (1080 to 1080) to (1080 to 1080))) {
            val fit = checkNotNull(DesktopGeometryPolicy.fit(asked.first, asked.second))
            assertEquals("$asked", given, fit.width to fit.height)
            assertTrue(DesktopGeometryPolicy.accepts(fit.width, fit.height))
        }
        for ((w, h) in listOf(0 to 0, 100 to 100, -5 to 600)) assertNull(DesktopGeometryPolicy.fit(w, h))
        for (w in 240..4000 step 37) for (h in 240..4000 step 41) {
            val fit = DesktopGeometryPolicy.fit(w, h)!!
            assertTrue("$w x $h: $fit", DesktopGeometryPolicy.accepts(fit.width, fit.height))
            val long = maxOf(w, h).toDouble() / minOf(w, h)
            val shape = maxOf(fit.width, fit.height).toDouble() / minOf(fit.width, fit.height)
            assertEquals("$w x $h: $fit", minOf(long, 4.8), shape, .03)
            assertEquals("$w x $h turned", CarPicture(fit.height, fit.width).takeIf { w != h }, DesktopGeometryPolicy.fit(h, w).takeIf { w != h })
            for (easier in DesktopGeometryPolicy.easier(fit)) {
                assertTrue("$easier", DesktopGeometryPolicy.accepts(easier.width, easier.height) && easier.width % 16 == 0 && easier.height % 16 == 0)
                assertTrue("$fit: $easier", if (fit.width >= fit.height) easier.width >= easier.height else easier.width <= easier.height)
            }
        }
    }
    @Test fun aPhoneThatCannotEncodeTheScreenGetsItsShapeInAnEasierSize() {
        fun resolve(w: Int, h: Int, widest: Int) = DesktopVideoSelection(DesktopResolution.AUTO, 0)
            .resolve(w, h) { width, height -> width <= widest && width % 16 == 0 && height % 16 == 0 }.let { it.outW to it.outH }
        assertEquals(1280 to 480, resolve(1920, 720, 1280))
        assertEquals(1280 to 560, resolve(2240, 976, 1280))
        assertEquals(1600 to 608, resolve(1920, 720, 1600))
    }
    @Test fun anotherShapeIsFollowedAndTheSameShapeIsNot() {
        val selection = DesktopVideoSelection(DesktopResolution.AUTO, 0)
        assertNull("nothing was asked yet", selection.follow(800, 480))
        selection.resolve(1280, 720)
        for ((w, h) in listOf(1280 to 720, 1920 to 1080, 1366 to 768, 0 to 0, -1 to 400, 100 to 300)) assertNull("$w x $h", selection.follow(w, h))
        assertEquals(1280 to 480, selection.follow(1280, 480)!!.let { it.outW to it.outH })
        assertEquals("kept for the rest of the connection", 1280 to 480, selection.resolve(1280, 720).let { it.outW to it.outH })
        assertNull("the phone encodes no such size", selection.follow(720, 1280) { _, _ -> false })
        assertEquals(960 to 1280, selection.follow(960, 1280)!!.let { it.outW to it.outH })
        val car = DesktopVideoSelection(DesktopResolution.AUTO, 0).apply { resolve(1280, 720, CarPicture(1920, 720)) }
        assertNull("known for the car", car.follow(800, 480))
        val chosen = DesktopVideoSelection(DesktopResolution.R1280_720, 0).apply { resolve(1280, 720) }
        assertNull("chosen by the person", chosen.follow(800, 480))
    }
    @Test fun aScreenThatWasSeenBeforeHelpsWhenTheHeadUnitSaysNothing() {
        val seen = HeadUnitScreen(1920, 720, 30)
        fun resolve(w: Int, h: Int, car: CarPicture? = null) = DesktopVideoSelection(DesktopResolution.AUTO, 0).resolve(w, h, car, seen).let { it.outW to it.outH }
        assertEquals(1920 to 720, resolve(0, 0))
        assertEquals("what it says now comes first", 1024 to 600, resolve(1024, 600))
        assertEquals("the car comes before both", 1280 to 480, resolve(0, 0, CarPicture(1280, 480)))
        assertEquals("the person comes before all", 800 to 480, DesktopVideoSelection(DesktopResolution.R800_480, 0).resolve(0, 0, null, seen).let { it.outW to it.outH })
    }
    @Test fun screensAreRememberedForEachHeadUnit() {
        val wide = HeadUnitScreen(1920, 720, 30)
        val small = HeadUnitScreen(800, 480, 0)
        val both = HeadUnitScreens().with("20-08 2122", wide).with(null, small)
        val stored = HeadUnitScreens.parse(both.stored)
        assertEquals(both, stored)
        assertEquals(wide, stored.of("20082122"))
        assertEquals(small, stored.of(null))
        assertNull(stored.of("1"))
        assertEquals(small, stored.with("20082122", small).of("20082122"))
        assertEquals(HeadUnitScreens(), HeadUnitScreens.parse(null))
        assertEquals("a broken line is left out", wide, HeadUnitScreens.parse("7:axb@3,,x,8:1920x720@30,9:0x0@1").of("8"))
        val many = (1..40).fold(HeadUnitScreens()) { screens, unit -> screens.with("$unit", wide) }
        assertNull(many.of("1"))
        assertEquals(wide, many.of("40"))
        assertEquals(12, many.stored.split(',').size)
        assertNull(HeadUnitScreen.of(0, 0, 30))
    }
    @Test fun aKnownCarComesBeforeTheRequestAndAfterThePerson() {
        val car = CarPicture(1920, 720)
        fun resolve(resolution: DesktopResolution, encodes: (Int, Int) -> Boolean = { _, _ -> true }) =
            DesktopVideoSelection(resolution, 0).resolve(1280, 480, car, encodes = encodes).let { it.outW to it.outH }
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
        for ((w, h) in listOf(1921 to 1080, 1920 to 1081, 639 to 480, 640 to 479, 638 to 480, 640 to 398, 1082 to 1920, 1080 to 1922, 1200 to 1200)) {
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
            val automatic = DesktopGeometryPolicy.density(mode.outW, mode.outH)
            val density = selection.densityFor(mode)
            DesktopGeometryPolicy.requireDensity(density)
            assertEquals("$size $preset", size.percent.compareTo(100), density.compareTo(automatic))
            assertEquals(200, DesktopVideoSelection(preset, 200, size = size).densityFor(mode))
        }
    }
    @Test fun onlySizesThatThePhoneEncodesAreOffered() {
        val small = DesktopResolution.offered(DesktopResolution.AUTO) { w, _ -> w <= 1280 }
        assertEquals(listOf(DesktopResolution.AUTO, DesktopResolution.R800_480, DesktopResolution.R1024_600, DesktopResolution.R1024_768,
            DesktopResolution.R1280_480, DesktopResolution.R1280_720, DesktopResolution.R720_1280, DesktopResolution.R960_1280,
            DesktopResolution.R1080_1920, DesktopResolution.CUSTOM), small)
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
        assertEquals(128, DesktopGeometryPolicy.density(1280, 720))
        assertEquals(128, DesktopGeometryPolicy.density(720, 1280))
        assertEquals(137, DesktopGeometryPolicy.density(1024, 768))
        assertEquals(160, DesktopGeometryPolicy.density(1600, 900))
        assertTrue(DesktopGeometryPolicy.accepts(640, 480))
        assertTrue(DesktopGeometryPolicy.accepts(1600, 900))
        assertTrue(DesktopGeometryPolicy.accepts(1920, 1080))
        assertFalse(DesktopGeometryPolicy.accepts(3200, 1800))
        assertFalse(DesktopGeometryPolicy.accepts(1023, 768))
        assertTrue(DesktopGeometryPolicy.accepts(800, 902))
        assertTrue(DesktopGeometryPolicy.accepts(480, 640))
        assertFalse(DesktopGeometryPolicy.accepts(1100, 1200))
        // Unset or unreadable choices follow the head unit's own requested size.
        assertEquals(DesktopResolution.AUTO, DesktopResolution.restore(null))
        assertEquals(DesktopResolution.AUTO, DesktopResolution.restore("corrupt"))
        assertEquals(DesktopResolution.R1280_720, DesktopResolution.restore("R1280_720"))
    }
}
