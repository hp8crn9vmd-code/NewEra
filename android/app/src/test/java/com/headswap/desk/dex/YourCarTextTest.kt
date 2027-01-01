package com.headswap.desk.dex

import com.headswap.desk.aa.CarChoice
import com.headswap.desk.aa.CarChoices
import com.headswap.desk.aa.CarPreset
import com.headswap.desk.aa.HeadUnitId
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class YourCarTextTest {
    private val today = LocalDate.of(2026, 12, 27)
    private fun seen(channel: String?, day: LocalDate = today) =
        HeadUnitId(channel, LocalDateTime.of(day, java.time.LocalTime.NOON).toInstant(ZoneOffset.UTC).toEpochMilli())
    private fun text(choice: CarChoice, last: HeadUnitId?) = YourCarText.of(CarChoices().choose(last, choice), last, today, ZoneOffset.UTC)

    @Test fun noCarIsNamedThatThePersonDidNotChoose() {
        val words = CarPreset.entries.flatMap { it.title.split(' ', '/', ',') }.filter { it.length > 3 && it[0].isUpperCase() }.toSet()
        for (channel in listOf("20832125", "20582118", "20022179", "20022161", "21050015", "21050016", "21070007", "21580005", "20082122",
            "20082124", "20022191", "99990000", null)) {
            val view = text(CarChoice.AUTOMATIC, seen(channel))
            assertFalse(view.chosen)
            for (said in listOf(view.title, view.detail, view.summary)) {
                for (word in words) assertFalse("$channel: $said", said.contains(word))
            }
        }
    }

    @Test fun itSaysWhatIsKnown() {
        assertEquals("No car yet", text(CarChoice.AUTOMATIC, null).title)
        assertEquals("Not chosen", text(CarChoice.AUTOMATIC, null).summary)
        assertEquals("Head unit recognised", text(CarChoice.AUTOMATIC, seen("21050015")).title)
        assertEquals("Which car is it?", text(CarChoice.AUTOMATIC, seen("20082122")).title)
        val screen = com.headswap.desk.aa.HeadUnitScreen(1920, 720, 30)
        val recognised = YourCarText.of(CarChoices(), seen("20082122"), today, ZoneOffset.UTC, screen)
        assertEquals("Car screen recognised", recognised.title)
        assertTrue(recognised.detail.startsWith("1920 × 720, 30 frames a second."))
        assertEquals("Screen 1920 × 720", recognised.summary)
        assertFalse(recognised.chosen)
        assertEquals("a known head unit says more", "Head unit recognised", YourCarText.of(CarChoices(), seen("21050015"), today, ZoneOffset.UTC, screen).title)
        assertEquals("No car yet", YourCarText.of(CarChoices(), null, today, ZoneOffset.UTC, screen).title)
        fun day(day: LocalDate) = text(CarChoice.AUTOMATIC, seen("21050015", day = day)).detail
        assertTrue(day(today).endsWith("Last connected today."))
        assertTrue(day(today.minusDays(1)).endsWith("yesterday."))
        assertTrue(day(LocalDate.of(2026, 12, 3)).endsWith("on 3 December."))
        assertTrue(day(LocalDate.of(2025, 12, 3)).endsWith("on 3 December 2025."))
    }

    @Test fun theChosenCarIsShownOnlyWithItsHeadUnit() {
        val cx50 = CarChoice(false, CarPreset.MAZDA_CX50)
        assertEquals("Mazda CX-50", text(cx50, null).title)
        assertEquals("Your choice. Last connected today.", text(cx50, seen("21520001")).detail)
        assertEquals("Another car", text(CarChoice.OTHER_CAR, seen("21050015")).title)
        val choices = CarChoices(cx50).connected("21520001")
        assertEquals("Mazda CX-50", YourCarText.of(choices, seen("21520001"), today, ZoneOffset.UTC).title)
        assertEquals("Which car is it?", YourCarText.of(choices, seen("20082122"), today, ZoneOffset.UTC).title)
    }

    @Test fun theListStartsWithTheCarsOfThisHeadUnit() {
        val cars = YourCarText.offered(seen("20082122"))
        assertEquals(CarPreset.entries.size + 2, cars.size)
        assertEquals(cars.size, cars.distinct().size)
        assertEquals(CarChoice.AUTOMATIC, cars.first())
        assertEquals(CarChoice.OTHER_CAR, cars.last())
        assertEquals(CarPreset.VW_THARU_XR, cars[1].car)
        assertTrue(YourCarText.option(CarPreset.VW_THARU_XR, seen("20082122")).startsWith("Seen with this head unit."))
        val plain = YourCarText.offered(null).mapNotNull { it.car?.title }
        assertEquals(plain.sorted(), plain)
    }

    @Test fun theLineOfACarNamesOnlyWhatDiffers() {
        assertEquals("1920 × 720, 30 frames", YourCarText.settings(CarPreset.HONDA_CRV_2026))
        assertEquals("1280 × 480, music at 32 kHz", YourCarText.settings(CarPreset.HYUNDAI_IX35_2021))
        assertEquals("The size the car asks for", YourCarText.settings(CarPreset.TOYOTA_LEVIN))
    }
}
