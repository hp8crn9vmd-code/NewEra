package com.headswap.desk.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarPresetTest {
    @Test fun everyPictureCanBeADesktop() {
        for (car in CarPreset.entries) car.settings.picture?.let {
            assertTrue(car.name, DesktopGeometryPolicy.accepts(it.width, it.height))
        }
    }

    @Test fun valuesFromTheDriversOfHeadSwap() {
        fun size(car: CarPreset) = car.settings.picture?.let { "${it.width}x${it.height}" }
        assertEquals("1920x640", size(CarPreset.CITROEN_C5_X))
        assertEquals("1024x600", size(CarPreset.DONGFENG_DF6_2023))
        assertEquals("1280x480", size(CarPreset.MAZDA_CX5_2025))
        assertEquals("1280x720", size(CarPreset.HONDA_VEZEL_2022))
        assertEquals("1920x720", size(CarPreset.TOYOTA_RAV4_2025))
        assertEquals("1280x640", size(CarPreset.SKODA_OCTAVIA_PRO))
        assertEquals("1920x836", size(CarPreset.VW_TIGUAN_L_PRO))
        assertNull("nothing of its own: the head unit decides", size(CarPreset.TOYOTA_BZ4X))
        assertEquals(CarSettings(), CarPreset.VW_THARU_XR.settings)
        for (car in CarPreset.entries) assertEquals(car.name, if (car.title.startsWith("Hyundai") || car.title.startsWith("Kia")) MusicRate.HZ32 else MusicRate.AUTO,
            car.settings.musicRate)
        for (car in CarPreset.entries) {
            val x9 = car == CarPreset.HONDA_CRV_2026 || car == CarPreset.HONDA_CRV_2026_HYBRID
            assertEquals(car.name, listOf(x9, x9, x9 || car == CarPreset.BYD_QIN_PLUS_2023),
                listOf(car.settings.limitedRange, car.settings.steadyPace, car.settings.maxFps == 30))
        }
    }

    /** From the tested hardware of DiLink-Auto and from Baidu's own code for head units. */
    @Test fun theCarsOfByd() {
        assertEquals(CarPicture(1280, 800), CarPreset.BYD_QIN_PLUS_2023.settings.picture)
        assertEquals("a hint for the person", listOf(CarPreset.BYD_SONG_2015), CarPreset.seenWith("20211100"))
        assertNull("no decision", CarPreset.byChannel("20211100"))
        assertEquals("nothing is known about its picture", CarSettings(), CarPreset.BYD_SONG_2015.settings)
    }

    @Test fun aSharedHeadUnitHasNoSettingsOfItsOwn() {
        assertEquals(CarPreset.HONDA_VEZEL_2022, CarPreset.byChannel("20832125"))
        assertEquals(CarPreset.TOYOTA_RAV4_2025, CarPreset.byChannel("21050015"))
        assertEquals(CarPreset.HYUNDAI_ELANTRA_7, CarPreset.byChannel("20022179"))
        for (shared in listOf("21580005", "20082122", "20622116", "20022188", "", null)) assertNull(shared, CarPreset.byChannel(shared))
        assertEquals(listOf(CarPreset.HONDA_CRV_6, CarPreset.HONDA_CRV_2026, CarPreset.HONDA_CRV_2026_HYBRID), CarPreset.seenWith("21580005"))
        assertEquals(listOf(CarPreset.HONDA_VEZEL_2022), CarPreset.seenWith("20832125"))
        assertTrue(CarPreset.seenWith("99990000").isEmpty())
    }

    @Test fun aChoiceBelongsToTheHeadUnitItWasMadeFor() {
        val mazda = CarChoice(false, CarPreset.MAZDA_CX50)
        val own = HeadUnitId("21520001", 1)
        val before = CarChoices().choose(null, mazda)
        assertEquals("made before the first drive", mazda, before.of("21520001"))
        val bound = before.connected("21520001")
        assertEquals(mazda, bound.of("21520001"))
        assertEquals("a rented car", CarChoice.AUTOMATIC, bound.of("20082122"))
        assertEquals(bound, bound.connected("20082122"))
        val both = bound.choose(HeadUnitId("20082122", 2), CarChoice.OTHER_CAR)
        assertEquals(mazda, both.of("21520001"))
        assertEquals(CarChoice.OTHER_CAR, both.of("20082122"))
        assertEquals(CarChoice.AUTOMATIC, both.choose(own, CarChoice.AUTOMATIC).of("21520001"))
        assertEquals("a head unit without a channel", mazda, before.connected(null).of(null))
        for (c in listOf(CarChoices(), before, bound, both, before.connected(null)))
            assertEquals(c, CarChoices.parse(c.next.stored, c.storedByChannel))
        assertEquals("from an earlier version", CarChoices(mazda), CarChoices.parse("MAZDA_CX50", null))
        assertEquals(CarChoices(), CarChoices.parse(null, "x,1:NO_SUCH_CAR,:"))
    }

    @Test fun whatThePersonDecidedComesBeforeTheHeadUnit() {
        assertEquals(CarPreset.TOYOTA_RAV4_2025, CarChoice.AUTOMATIC.inUse("21050015"))
        assertNull(CarChoice.AUTOMATIC.inUse(null))
        assertEquals(CarPreset.MAZDA_CX50, CarChoice(false, CarPreset.MAZDA_CX50).inUse("21050015"))
        assertNull(CarChoice.OTHER_CAR.inUse("21050015"))
    }

    @Test fun theChoiceSurvivesStoring() {
        for (choice in listOf(CarChoice.AUTOMATIC, CarChoice.OTHER_CAR) + CarPreset.entries.map { CarChoice(false, it) })
            assertEquals(choice, CarChoice.parse(choice.stored))
        assertEquals(CarChoice.AUTOMATIC, CarChoice.parse("NO_SUCH_CAR"))
    }
}
