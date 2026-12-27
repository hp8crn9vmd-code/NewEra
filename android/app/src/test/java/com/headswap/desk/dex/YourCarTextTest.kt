package com.headswap.desk.dex

import com.headswap.desk.aa.CarChoice
import com.headswap.desk.aa.CarPreset
import com.headswap.desk.aa.HeadUnitId
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class YourCarTextTest {
    private val today = LocalDate.of(2026, 12, 27)
    private fun seen(channel: String?, name: String? = null, day: LocalDate = today) =
        HeadUnitId(name, channel, LocalDateTime.of(day, java.time.LocalTime.NOON).toInstant(ZoneOffset.UTC).toEpochMilli())
    private fun text(choice: CarChoice, last: HeadUnitId?) = YourCarText.of(choice, last, today, ZoneOffset.UTC)

    @Test fun beforeTheFirstDriveItSaysWhatWillHappen() {
        val view = text(CarChoice.AUTOMATIC, null)
        assertFalse(view.known)
        assertEquals("No car yet", view.title)
        assertEquals("Recognised when it connects", view.summary)
    }

    @Test fun aRecognisedCarHasItsNameAndTheDay() {
        val view = text(CarChoice.AUTOMATIC, seen("21050015"))
        assertTrue(view.known)
        assertEquals("Toyota RAV4 2025", view.title)
        assertEquals("Recognised by its head unit. Last connected today.", view.detail)
        assertTrue(text(CarChoice.AUTOMATIC, seen("21050015", day = today.minusDays(1))).detail.endsWith("yesterday."))
        assertTrue(text(CarChoice.AUTOMATIC, seen("21050015", day = LocalDate.of(2026, 12, 3))).detail.endsWith("on 3 December."))
        assertTrue(text(CarChoice.AUTOMATIC, seen("21050015", day = LocalDate.of(2025, 12, 3))).detail.endsWith("on 3 December 2025."))
    }

    @Test fun aSharedHeadUnitAsksForTheModel() {
        val view = text(CarChoice.AUTOMATIC, seen("20082122", "VW BT 1420"))
        assertFalse(view.known)
        assertEquals("Volkswagen", view.title)
        assertEquals("Volkswagen, model not chosen", view.summary)
        assertEquals("Example HU", text(CarChoice.AUTOMATIC, seen("99990000", "Example HU")).title)
        assertEquals("Your car", text(CarChoice.AUTOMATIC, seen("99990000")).title)
    }

    @Test fun theChoiceOfThePersonIsShownWhateverWasConnected() {
        assertEquals("Mazda CX-50", text(CarChoice(false, CarPreset.MAZDA_CX50), seen("21050015")).title)
        assertEquals("Another car", text(CarChoice.OTHER_CAR, seen("21050015")).title)
    }

    @Test fun theListStartsWithTheCarsOfThisHeadUnit() {
        val cars = YourCarText.offered(seen("20082122"))
        assertEquals(CarPreset.entries.size + 2, cars.size)
        assertEquals(cars.size, cars.distinct().size)
        assertEquals(CarChoice.AUTOMATIC, cars.first())
        assertEquals(CarChoice.OTHER_CAR, cars.last())
        assertEquals(CarPreset.VW_THARU_XR, cars[1].car)
        assertTrue(cars.subList(1, 12).all { it.car!!.make == "Volkswagen" })
        val plain = YourCarText.offered(null).mapNotNull { it.car?.title }
        assertEquals(plain.sorted(), plain)
    }

    @Test fun theLineOfACarNamesOnlyWhatDiffers() {
        assertEquals("1920 × 720, 30 frames", YourCarText.settings(CarPreset.HONDA_CRV_2026))
        assertEquals("1280 × 480, music at 32 kHz", YourCarText.settings(CarPreset.HYUNDAI_IX35_2021))
        assertEquals("The size the car asks for", YourCarText.settings(CarPreset.TOYOTA_LEVIN))
    }
}
