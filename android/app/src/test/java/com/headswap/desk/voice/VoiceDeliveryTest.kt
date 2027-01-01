package com.headswap.desk.voice

import com.headswap.desk.voice.ScreenField.Kind
import com.headswap.desk.voice.VoiceDelivery.Result
import com.headswap.desk.voice.VoiceScreen.Door
import com.headswap.desk.voice.VoiceScreen.Key
import org.junit.Assert.*
import org.junit.Test

class VoiceDeliveryTest {
    private fun field(kind: Kind, y: Int = 40, focused: Boolean = false, x: Int = 100) = ScreenField(kind, x, y, x + 200, y + 60, focused)

    /** An app whose screen changes with taps. */
    private class App(var shown: List<ScreenField>?, val doors: Set<Door> = emptySet(), val onTap: App.(ScreenField) -> Unit = {}) : VoiceScreen {
        val log = ArrayList<String>()
        var clip: String? = null
        override fun fields() = shown
        override fun tap(field: ScreenField) { log += "tap ${field.kind}"; onTap(field) }
        override fun press(key: Key) { log += if (key == Key.PASTE) "paste $clip" else key.name }
        override fun open(door: Door, words: String): Boolean = (door in doors).also { if (it) log += "$door $words" }
        override fun clipboard(words: String?) { clip = words }
        override fun pause(millis: Long) = Unit
    }

    private fun App.say(words: String = "مطعم قريب") = VoiceDelivery(this).deliver(words)
    private fun focusing(): App.(ScreenField) -> Unit = { tapped -> shown = shown?.map { it.copy(focused = it == tapped.copy(focused = it.focused)) } }

    @Test fun aSearchBarIsFilledAndSubmitted() {
        val app = App(listOf(field(Kind.SEARCH)), onTap = focusing())
        assertEquals(Result.SEARCHED, app.say())
        assertEquals(listOf("tap SEARCH", "SELECT_ALL", "paste مطعم قريب", "ENTER"), app.log)
        assertNull("Nothing stays in the clipboard", app.clip)
    }

    /** A message is written, and nothing but the driver sends it. */
    @Test fun aMessageIsWrittenButNotSent() {
        val app = App(listOf(field(Kind.MESSAGE), field(Kind.SEARCH_BUTTON, 300)), onTap = focusing())
        assertEquals(Result.MESSAGE, app.say("أنا في الطريق"))
        assertEquals(listOf("tap MESSAGE", "END", "paste أنا في الطريق"), app.log)
        app.shown = listOf(field(Kind.MESSAGE), field(Kind.SEND))
        assertTrue(VoiceDelivery(app).send())
        assertEquals("tap SEND", app.log.last())
        app.shown = listOf(field(Kind.MESSAGE))
        assertFalse(VoiceDelivery(app).send())
    }

    @Test fun aNoteIsWrittenWithoutEnter() {
        val app = App(listOf(field(Kind.TEXT)), onTap = focusing())
        assertEquals(Result.WRITTEN, app.say())
        assertFalse("ENTER" in app.log)
    }

    /** The magnifier opens a page with its own field, which often has no name. */
    @Test fun aSearchButtonLeadsToTheFieldBehindIt() {
        val app = App(listOf(field(Kind.SEARCH_BUTTON)), onTap = { shown = listOf(field(Kind.TEXT, 20, focused = true)) })
        assertEquals(Result.SEARCHED, app.say())
        assertEquals(listOf("tap SEARCH_BUTTON", "SELECT_ALL", "paste مطعم قريب", "ENTER"), app.log)
    }

    /** Music apps: the tab, then a bar that is a button, then the field. */
    @Test fun aSearchTabMayNeedASecondTap() {
        val tab = field(Kind.SEARCH_BUTTON, 560)
        val bar = field(Kind.SEARCH_BUTTON, 20)
        val app = App(listOf(tab), onTap = { shown = if (it == tab) listOf(tab, bar) else listOf(field(Kind.SEARCH, 20, focused = true)) })
        assertEquals(Result.SEARCHED, app.say())
        assertEquals(listOf("tap SEARCH_BUTTON", "tap SEARCH_BUTTON", "SELECT_ALL", "paste مطعم قريب", "ENTER"), app.log)
    }

    @Test fun aMapIsAskedThroughItsOwnDoor() {
        for (screen in listOf(null, emptyList(), listOf(field(Kind.SEARCH_BUTTON)), listOf(field(Kind.SEARCH)))) {
            val app = App(screen, setOf(Door.MAP, Door.SEARCH))
            assertEquals(Result.SEARCHED, app.say())
            assertEquals(listOf("MAP مطعم قريب"), app.log)
        }
        val chosen = App(listOf(field(Kind.SEARCH, focused = true)), setOf(Door.MAP), focusing())
        chosen.say()
        assertEquals("The driver is in the field already", "tap SEARCH", chosen.log.first())
    }

    @Test fun otherDoorsHelpWhereTheScreenDoesNot() {
        assertEquals(Result.SEARCHED, App(null, setOf(Door.SEARCH, Door.PLAY)).say())
        val music = App(listOf(field(Kind.SEARCH_BUTTON)), setOf(Door.PLAY))
        assertEquals(Result.SEARCHED, music.say())
        assertEquals(listOf("tap SEARCH_BUTTON", "PLAY مطعم قريب"), music.log)
        assertEquals(Result.NO_PLACE, App(emptyList()).say())
    }

    @Test fun ofSeveralFieldsInAFormNoneIsGuessed() {
        val form = listOf(field(Kind.TEXT, 40), field(Kind.TEXT, 140))
        assertNull(VoiceRoute.pick(form))
        assertEquals(140, VoiceRoute.pick(listOf(form[0], form[1].copy(focused = true)))?.top)
    }

    @Test fun theClipboardIsClearedWhenTheAppIsGone() {
        val app = object : VoiceScreen by App(listOf(field(Kind.SEARCH, focused = true))) {
            var clip: String? = null
            override fun clipboard(words: String?) { clip = words }
            override fun press(key: Key) = error("Another app was chosen")
        }
        assertTrue(runCatching { VoiceDelivery(app).deliver("x") }.isFailure)
        assertNull(app.clip)
    }

    /** "No text field" would not be true: nobody knows what the page has. */
    @Test fun aPageThatCannotBeReadIsNotCalledEmpty() {
        assertEquals(Result.UNREADABLE, App(null).say())
        assertEquals(Result.NO_PLACE, App(emptyList()).say())
        assertEquals("Two fields and none chosen", Result.CHOOSE, App(listOf(field(Kind.TEXT), field(Kind.TEXT, 200))).say())
    }

    @Test fun whatWasSeenWhileTheDriverSpokeHelpsOut() {
        val app = App(null, onTap = {})
        assertEquals(Result.MESSAGE, VoiceDelivery(app, listOf(field(Kind.MESSAGE))).deliver("hello"))
        assertEquals(listOf("tap MESSAGE", "END", "paste hello"), app.log)
    }

    /** Nothing is tapped then: the keyboard writes there already. */
    @Test fun aFieldWithoutAPlaceIsWrittenToWithoutATap() {
        val app = App(listOf(ScreenField(Kind.SEARCH, 0, 0, 1, 1, focused = true)))
        assertEquals(Result.SEARCHED, app.say("coffee"))
        assertEquals(listOf("SELECT_ALL", "paste coffee", "ENTER"), app.log)
    }

    @Test fun aSearchLosesTheWordsAroundItAndAMessageKeepsThem() {
        val search = App(listOf(field(Kind.SEARCH)), onTap = focusing())
        search.say("search for coffee")
        assertTrue("paste coffee" in search.log)
        val chat = App(listOf(field(Kind.MESSAGE)), onTap = focusing())
        chat.say("search for coffee")
        assertTrue("paste search for coffee" in chat.log)
    }

    @Test fun anAppThatHasJustStartedIsWaitedFor() {
        var now = 0L; var looks = 0
        val app = object : VoiceScreen by App(null) {
            override fun fields() = if (++looks < 4) null else listOf(field(Kind.SEARCH, focused = true))
            override fun pause(millis: Long) { now += millis }
        }
        VoiceDelivery(app, clock = { now }).awaitPage(4_000)
        assertEquals(4, looks)
        looks = -1_000
        VoiceDelivery(app, clock = { now }).awaitPage(4_000)
        assertTrue("It does not wait for ever", looks < -985)
    }
}
