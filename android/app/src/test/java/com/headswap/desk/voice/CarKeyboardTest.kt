package com.headswap.desk.voice

import com.headswap.desk.voice.ScreenField.Kind
import org.junit.Assert.*
import org.junit.Test

class CarKeyboardTest {
    private val field = ScreenField(Kind.MESSAGE, 0, 0, 1, 1, focused = true)

    @Test fun itTravelsBetweenProcesses() {
        for (one in listOf(CarKeyboard(false), CarKeyboard(true), CarKeyboard(true, 46), CarKeyboard(true, 46, field)))
            assertEquals(one, CarKeyboard.decode(one.encode()))
        for (wrong in listOf(null, intArrayOf(), intArrayOf(-1), intArrayOf(0, 3), intArrayOf(102), intArrayOf(40, 1, 2)))
            assertNull(CarKeyboard.decode(wrong))
    }

    @Test fun onlyAStripBelowTheAppHasAHeight() {
        assertEquals(45, CarKeyboard.height(396, 720, 720))
        assertEquals("Rounded so that nothing of it is seen", 46, CarKeyboard.height(395, 720, 720))
        assertEquals("It floats", 0, CarKeyboard.height(200, 500, 720))
        assertEquals("Only its edge is there", 0, CarKeyboard.height(700, 720, 720))
        assertEquals("It fills the window", 0, CarKeyboard.height(0, 720, 720))
        assertEquals(0, CarKeyboard.height(0, 0, 0))
    }

    /** A screen whose keyboard shows what the list says, one look after the other. The last one stays. */
    private class Screen(private vararg val looks: CarKeyboard?) : VoiceScreen {
        var now = 0L
        var seen = 0
        override fun keyboard() = looks[minOf(seen++, looks.size - 1)]
        override fun pause(millis: Long) { now += millis }
        override fun fields(): List<ScreenField>? = error("An app is not read for a tap")
        override fun tap(field: ScreenField) = error("Not tapped")
        override fun press(key: VoiceScreen.Key) = error("No key")
        override fun open(door: VoiceScreen.Door, words: String) = error("Not opened")
        override fun clipboard(words: String?) = error("Not copied")
    }
    private val none = CarKeyboard(false)
    private val open = CarKeyboard(true, 45, field)
    private fun Screen.tapped(wanted: () -> Boolean = { true }) = FieldTap(this, { now }).await(wanted)

    @Test fun theTapThatBringsTheKeyboardIsFound() {
        assertEquals(open, Screen(none, none, none, open).tapped())
        assertEquals("Known a moment later", open, Screen(none, CarKeyboard(true, 45), open).tapped())
    }

    /** Some apps tell the keyboard nothing about their field. Then the page knows, and it is read only then. */
    @Test fun aFieldWithoutANameIsLookedUpInThePage() {
        val unnamed = CarKeyboard(true, 45, field.copy(kind = Kind.TEXT))
        val send = ScreenField(Kind.SEND, 600, 300, 660, 360)
        val box = ScreenField(Kind.MESSAGE, 20, 300, 580, 360, focused = true)
        assertEquals(Kind.MESSAGE, unnamed.kind { listOf(send, box) })
        assertEquals("Another field of the page says nothing about this one", Kind.TEXT, unnamed.kind { listOf(send, box.copy(focused = false)) })
        assertEquals("The page cannot be read", Kind.TEXT, unnamed.kind { null })
        assertEquals(Kind.MESSAGE, open.kind { error("Known already") })
        assertNull(none.kind { error("No field") })
    }

    @Test fun somebodyWhoTypesGoesOnTyping() {
        val screen = Screen(open)
        assertNull(screen.tapped())
        assertEquals("One look is enough", 1, screen.seen)
    }

    @Test fun aPasswordAndAnyOtherPlaceOpenNothing() {
        val password = Screen(none, CarKeyboard(true, 45))
        assertNull(password.tapped())
        assertTrue("${password.seen} looks", password.seen <= 5)
        val nowhere = Screen(none)
        assertNull(nowhere.tapped())
        assertTrue("Few looks: ${nowhere.seen}", nowhere.seen <= 12)
        assertTrue("Not for long: ${nowhere.now}", nowhere.now in 1_800..2_100)
        assertNull("Nobody can tell", Screen(null).tapped())
        assertNull("Nobody can tell any more", Screen(none, null).tapped())
    }

    @Test fun anotherTapWaitsAnewAndAnotherAppNotAtAll() {
        val screen = Screen(*Array(13) { none }, open)
        val watch = FieldTap(screen) { screen.now }
        assertEquals(open, watch.await { if (screen.now in 1_500..1_800) watch.again(); true })
        assertNull(Screen(none, open).tapped { false })
        var looks = 0
        assertNull("The app has changed in between", Screen(none, open).tapped { ++looks < 2 })
    }

    @Test fun aNumberIsWrittenInDigits() {
        assertEquals("0791234567", SpokenDigits.of("079 123 4567"))
        assertEquals("0791234567", SpokenDigits.of("٠٧٩ ١٢٣ ٤٥٦٧"))
        assertEquals("+962791234567", SpokenDigits.of("+962 79 123-45-67"))
        assertEquals("12.5", SpokenDigits.of("١٢٫٥"))
        assertEquals("12:30", SpokenDigits.of("at 12:30."))
        assertEquals("The field decides", "nothing", SpokenDigits.of("nothing"))
    }
}
