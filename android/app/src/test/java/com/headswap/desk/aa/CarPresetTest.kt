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
        for (car in CarPreset.entries) assertEquals(car.name, if (car.make in setOf("Hyundai", "Kia")) MusicRate.HZ32 else MusicRate.AUTO,
            car.settings.musicRate)
        for (car in CarPreset.entries) {
            val x9 = car == CarPreset.HONDA_CRV_2026 || car == CarPreset.HONDA_CRV_2026_HYBRID
            assertEquals(car.name, listOf(x9, x9, x9), listOf(car.settings.limitedRange, car.settings.steadyPace, car.settings.maxFps == 30))
        }
    }

    @Test fun aHeadUnitOfOneModelNamesTheCarAndASharedOneDoesNot() {
        assertEquals(CarPreset.HONDA_VEZEL_2022, CarPreset.byChannel("20832125"))
        assertEquals(CarPreset.TOYOTA_RAV4_2025, CarPreset.byChannel("21050015"))
        assertEquals(CarPreset.HYUNDAI_ELANTRA_7, CarPreset.byChannel("20022179"))
        for (shared in listOf("21580005", "20082122", "20622116", "20022188", "", null)) assertNull(shared, CarPreset.byChannel(shared))
        assertEquals(listOf(CarPreset.HONDA_CRV_6, CarPreset.HONDA_CRV_2026, CarPreset.HONDA_CRV_2026_HYBRID), CarPreset.likely("21580005"))
        assertTrue(CarPreset.likely("20832125").isEmpty())
    }

    @Test fun theMakeOfTheHeadUnitIsTheMakeOfItsCars() {
        for (channel in listOf("20832125", "20022179", "20022161", "21050015", "21050016", "21070007"))
            assertEquals(channel, CarPreset.byChannel(channel)!!.make, CarPreset.makeByChannel(channel))
        assertEquals("Volkswagen", CarPreset.makeByChannel("20082122"))
        assertNull("Skoda and Volkswagen", CarPreset.makeByChannel("21290002"))
        assertNull(CarPreset.makeByChannel(null))
        assertEquals("Volkswagen", CarPreset.VW_THARU_XR.make)
        assertEquals("Mazda", CarPreset.MAZDA_CX50.make)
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
