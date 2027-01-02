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
        var onPaste: App.(String) -> Unit = {}
        var onKey: App.(Key) -> Unit = {}
        var busy = false
        override fun press(key: Key): Boolean {
            if (busy) return false
            log += if (key == Key.PASTE) "paste $clip".also { onPaste(clip.orEmpty()) } else key.name
            onKey(key)
            return true
        }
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
            override fun press(key: Key): Boolean = error("Another app was chosen")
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

    @Test fun aBusyPageIsAskedOnceMore() {
        var looks = 0
        val page = App(listOf(field(Kind.SEARCH, focused = true)))
        val busy = object : VoiceScreen by page { override fun fields() = if (looks++ == 0) null else page.fields() }
        assertEquals(Result.SEARCHED, VoiceDelivery(busy).deliver("coffee"))
        looks = 0
        val silent = object : VoiceScreen by App(null) { override fun fields(): List<ScreenField>? { looks++; return null } }
        assertEquals(Result.UNREADABLE, VoiceDelivery(silent).deliver("coffee"))
        assertEquals("The driver does not wait for ever", 2, looks)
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
        assertEquals(listOf("END", "SELECT_ALL", "paste coffee", "ENTER"), app.log)
    }

    /** A slow phone: the search of the last page is gone, and the conversation is just coming. */
    @Test fun theFieldOfTheLastPageIsNotWrittenTo() {
        val app = object : VoiceScreen {
            val page = App(listOf(ScreenField(Kind.SEARCH, 0, 0, 1, 1, focused = true)), onTap = focusing())
            override fun fields() = page.fields()
            override fun tap(field: ScreenField) = page.tap(field)
            override fun press(key: Key) = page.press(key).also { if (key == Key.END && page.shown?.single()?.placeless == true) page.shown = listOf(field(Kind.MESSAGE)) }
            override fun open(door: Door, words: String) = false
            override fun clipboard(words: String?) = page.clipboard(words)
            override fun pause(millis: Long) = Unit
        }
        assertEquals(Result.MESSAGE, VoiceDelivery(app).deliver("hello"))
        assertEquals(listOf("END", "tap MESSAGE", "END", "paste hello"), app.page.log)
    }

    /** The next page has nothing but a magnifier, as most apps begin. */
    @Test fun theSearchOfTheLastPageGoesOnWithTheButtonOfTheNext() {
        fun after(kind: Kind) = App(listOf(ScreenField(kind, 0, 0, 1, 1, focused = true)), onTap = { shown = listOf(ScreenField(Kind.SEARCH, 0, 0, 200, 60, focused = true)) }).apply {
            onKey = { key -> if (key == Key.END && shown?.single()?.placeless == true) shown = listOf(field(Kind.SEARCH_BUTTON)) }
        }
        val search = after(Kind.SEARCH)
        assertEquals(Result.SEARCHED, search.say("coffee"))
        assertEquals(listOf("END", "tap SEARCH_BUTTON", "SELECT_ALL", "paste coffee", "ENTER"), search.log)
        val message = after(Kind.MESSAGE)
        message.say("hello")
        assertFalse("a message is no search", "tap SEARCH_BUTTON" in message.log)
    }

    /** "I searched" was said, and the field of the new page stayed empty. */
    @Test fun aSearchFollowsTheAppToItsNextPage() {
        val magnifier = listOf(field(Kind.SEARCH_BUTTON))
        val bar = field(Kind.SEARCH, focused = true)
        var changes = 1
        fun app() = App(listOf(bar), onTap = { tapped -> if (tapped.kind == Kind.SEARCH_BUTTON) shown = listOf(bar) }).apply {
            onPaste = { words -> shown = if (changes-- > 0) magnifier else listOf(bar.copy(length = words.length)) }
        }
        val once = app()
        assertEquals(Result.SEARCHED, once.say("coffee"))
        assertEquals(listOf("tap SEARCH", "SELECT_ALL", "paste coffee", "tap SEARCH_BUTTON", "SELECT_ALL", "paste coffee", "ENTER"), once.log)
        changes = 99 // An app that searches by itself as soon as the words are there.
        val always = app()
        assertEquals(Result.SEARCHED, always.say("coffee"))
        assertEquals(2, always.log.count { it == "paste coffee" })
    }

    /** A page that says nothing of the focus is believed, as before. */
    @Test fun aFieldThatNeverToldOfItsFocusIsWrittenToOnce() {
        val app = App(listOf(field(Kind.SEARCH)))
        assertEquals(Result.SEARCHED, app.say("coffee"))
        assertEquals(1, app.log.count { it == "paste coffee" })
    }

    private fun holding(letters: (String) -> Int): App = App(listOf(field(Kind.SEARCH, focused = true))).apply {
        onPaste = { words -> shown = shown?.map { it.copy(length = letters(words)) } }
    }

    /** Android 17 once wrote them twice, while the keyboard still started. */
    @Test fun aSearchThatHoldsOtherWordsIsWrittenOnceMore() {
        var times = 2
        val twice = holding { words -> words.length * times.also { times = 1 } }
        assertEquals(Result.SEARCHED, twice.say("coffee"))
        assertEquals(listOf("tap SEARCH", "SELECT_ALL", "paste coffee", "SELECT_ALL", "paste coffee", "ENTER"), twice.log)
        val right = holding { it.length }
        right.say("coffee")
        assertEquals(listOf("tap SEARCH", "SELECT_ALL", "paste coffee", "ENTER"), right.log)
        val own = holding { 90 } // An address bar that completes the words by itself is asked only once more.
        assertEquals(Result.SEARCHED, own.say("coffee"))
        assertEquals(2, own.log.count { it == "paste coffee" })
        assertEquals("ENTER", own.log.last())
    }

    /** Nothing is written over there, because nobody could tell it from the words of the driver. */
    @Test fun aMessageIsNeverWrittenASecondTime() {
        val chat = App(listOf(field(Kind.MESSAGE, focused = true)))
        chat.say("hello")
        assertEquals(1, chat.log.count { it == "paste hello" })
    }

    @Test fun aSecondSentenceDoesNotStickToTheFirst() {
        val chat = App(listOf(field(Kind.MESSAGE, focused = true).copy(length = 5)))
        chat.onPaste = { words -> shown = shown?.map { it.copy(length = 5 + words.length) } }
        assertEquals(Result.MESSAGE, chat.say("how are you"))
        assertEquals("paste  how are you", chat.log.last())
    }

    /** "Search for Ahmed in WhatsApp", and WhatsApp opens at the conversation of yesterday. */
    @Test fun aSearchIsNotWrittenIntoAConversation() {
        val page = listOf(field(Kind.MESSAGE, 500, focused = true), field(Kind.SEARCH_BUTTON, 20))
        assertEquals(Kind.SEARCH_BUTTON, VoiceRoute.pick(page, search = true)?.kind)
        assertEquals("but a message goes there", Kind.MESSAGE, VoiceRoute.pick(page)?.kind)
        val assistant = App(listOf(field(Kind.MESSAGE)), onTap = focusing())
        assertEquals("An app that takes nothing but questions gets one", Result.MESSAGE, VoiceDelivery(assistant, search = true).deliver("the weather"))
    }

    /** The driver looks at the road. Words that got lost must not look like words that were written. */
    @Test fun aMessageThatDidNotArriveIsNotCalledWritten() {
        fun chat(before: Int, after: (Int) -> Int) = App(listOf(field(Kind.MESSAGE, focused = true).copy(length = before))).apply {
            onPaste = { words -> shown = shown?.map { it.copy(length = after(words.length)) } }
        }
        val lost = chat(0) { 0 }
        assertTrue(runCatching { lost.say("hello") }.isFailure)
        assertEquals("and it is not written again", 1, lost.log.count { it == "paste hello" })
        assertNull(lost.clip)
        assertEquals(Result.MESSAGE, chat(0) { it }.say("hello"))
        assertEquals("it goes on where it ended", Result.MESSAGE, chat(3) { 3 + it }.say("hello"))
        assertEquals("a field that takes only some letters", Result.MESSAGE, chat(0) { 2 }.say("hello"))
        assertEquals("a long text is described in parts", Result.MESSAGE, chat(900) { 900 }.say("hello"))
        assertEquals("a field that does not tell", Result.MESSAGE, chat(-1) { -1 }.say("hello"))
    }

    @Test fun anAppThatDoesNotTakeTheKeysIsNotToldToHaveSearched() {
        val app = App(listOf(field(Kind.SEARCH, focused = true))).apply { busy = true }
        assertTrue(runCatching { app.say("coffee") }.isFailure)
        assertFalse("ENTER" in app.log)
        assertNull(app.clip)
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

    /** Android 13 refuses the clipboard now and then, and takes it a moment later. */
    @Test fun aClipboardThatIsRefusedOnceIsAskedAgain() {
        var times = 0; val pauses = ArrayList<Long>()
        VoiceClipboard.again({ pauses += it }) { if (++times < 3) throw SecurityException("Package android does not belong to 10174") }
        assertEquals(3, times)
        assertEquals(listOf(100L, 250L), pauses)
        times = 0; pauses.clear()
        assertTrue(runCatching { VoiceClipboard.again({ pauses += it }) { times++; throw SecurityException() } }.exceptionOrNull() is SecurityException)
        assertEquals("not for ever", 5, times)
        assertTrue(pauses.sum() < 2_000)
    }

    /** The driver has tapped a field, and the keyboard tells which one it is. */
    private class Typed(private val kind: Kind, private vararg val lengths: Int, private val app: App = App(null)) : VoiceScreen by app {
        val log get() = app.log
        var keyboard = true
        private var looks = 0
        override fun keyboard() = if (!keyboard) CarKeyboard(false) else CarKeyboard(true, 45, ScreenField(kind, 0, 0, 1, 1, focused = true,
            length = lengths.getOrElse(looks++) { lengths.lastOrNull() ?: -1 }))
        override fun hideKeyboard() { log += "hide"; keyboard = false }
    }

    @Test fun aTappedFieldIsWrittenToWithoutLookingForOne() {
        val search = Typed(Kind.SEARCH, 0, 9)
        assertEquals(Result.SEARCHED, VoiceDelivery(search).deliverHere("مطعم قريب"))
        assertEquals(listOf("SELECT_ALL", "paste مطعم قريب", "ENTER"), search.log)
        val message = Typed(Kind.TEXT, -1)
        assertEquals("It stands beside a send button", Result.MESSAGE, VoiceDelivery(message).deliverHere("أنا في الطريق", Kind.MESSAGE))
        assertEquals(listOf("END", "paste أنا في الطريق"), message.log)
        val number = Typed(Kind.NUMBER, -1)
        assertEquals(Result.WRITTEN, VoiceDelivery(number).deliverHere("٠٧٩ ١٢٣"))
        assertEquals(listOf("END", "paste 079123"), number.log)
    }

    /** The app has closed the field in the meantime. Then the words look for their place as always. */
    @Test fun withoutAKeyboardTheFieldIsLookedFor() {
        val app = App(listOf(field(Kind.SEARCH)), onTap = focusing())
        val typed = Typed(Kind.SEARCH, app = app).apply { keyboard = false }
        assertEquals(Result.SEARCHED, VoiceDelivery(typed).deliverHere("Maps"))
        assertEquals("tap SEARCH", app.log.first())
    }

    @Test fun theKeyboardGoesWhenTheWordsAreWritten() {
        val stays = Typed(Kind.SEARCH, 0)
        VoiceDelivery(stays).putKeyboardAway()
        assertEquals(listOf("hide"), stays.log)
        VoiceDelivery(stays).putKeyboardAway()
        assertEquals("Back would leave the page", listOf("hide"), stays.log)
    }
}
