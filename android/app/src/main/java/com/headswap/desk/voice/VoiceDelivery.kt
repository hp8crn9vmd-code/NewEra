package com.headswap.desk.voice

import com.headswap.desk.voice.ScreenField.Kind

/** The open app, as long as the driver sees it. Every call may wait for Android, so none belongs on the main thread. */
internal interface VoiceScreen {
    enum class Key { SELECT_ALL, END, PASTE, ENTER }
    /** Another door that the author of the app published for searches. */
    enum class Door { MAP, SEARCH, PLAY }

    /** null if Android does not say what is on the screen. */
    fun fields(): List<ScreenField>?
    fun tap(field: ScreenField)
    /** True when the app has dealt with the key. */
    fun press(key: Key): Boolean
    /** False if the app has no such door. */
    fun open(door: Door, words: String): Boolean
    /** null: they are no longer needed, once the app has handled the keys it was given. */
    fun clipboard(words: String?)
    fun pause(millis: Long)
    /** The keyboard in the window of the app. null if Android does not say. */
    fun keyboard(): CarKeyboard? = null
    /** Nothing happens if there is none. */
    fun hideKeyboard() = Unit
}

/** Where words go, decided from what is on the screen and nothing else. */
internal object VoiceRoute {
    /**
     * @param tried search buttons that led nowhere yet
     * @param search the driver asked for a search. Then a message box is the last place: an app may open at an old conversation.
     */
    fun pick(fields: List<ScreenField>, tried: List<ScreenField> = emptyList(), search: Boolean = false): ScreenField? {
        if (search) fields.filter { it.kind != Kind.MESSAGE }.takeIf { it.size < fields.size }?.let { others -> pick(others, tried)?.let { return it } }
        val writable = fields.filter { it.writable }
        writable.firstOrNull { it.focused }?.let { return it }
        // An open conversation may have a search button too. The driver looks at the conversation.
        writable.firstOrNull { it.kind == Kind.MESSAGE }?.let { return it }
        writable.firstOrNull { it.kind == Kind.SEARCH }?.let { return it }
        fields.firstOrNull { it.kind == Kind.SEARCH_BUTTON && tried.none(it::samePlace) }?.let { return it }
        // One field alone needs no question. Of several in a form, the driver chooses with a tap.
        return writable.singleOrNull()
    }
}

/**
 * Brings spoken words into the open app, step by step, and looks at the screen again after each step. [earlier] is what the
 * screen showed while the driver spoke. It helps out if the app is too busy to answer now.
 */
internal class VoiceDelivery(private val screen: VoiceScreen, private val earlier: List<ScreenField>? = null,
    private val search: Boolean = false, private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    enum class Result {
        /** The app searches for the words. */
        SEARCHED,
        /** The words stand in the message box. Only the driver sends them. */
        MESSAGE,
        /** The words stand in another text field. */
        WRITTEN,
        /** The app shows no place for them. */
        NO_PLACE,
        /** The page has several text fields, and none of them is chosen. */
        CHOOSE,
        /** Android did not say what is on the screen, so nobody knows whether there is a place. */
        UNREADABLE
    }

    private val until = clock() + LONGEST
    /** The words go to the keyboard's own field, which can tell its length faster than the page. */
    private var here = false
    /** At the last look the app showed a place for words, but none that writes. So the page is another one than before. */
    private var moved = false
    private var again = false

    /** An app that has just been started shows nothing for a moment. */
    fun awaitPage(longestMs: Long) {
        val end = clock() + longestMs
        while (screen.fields().isNullOrEmpty() && clock() < end) screen.pause(PASTED)
    }

    fun deliver(words: String): Result {
        // Android gives an app two seconds to tell what it shows. One that is just drawing its page misses them once, hardly
        // twice. Asking again is less trouble than to have the driver say it all again.
        val read = screen.fields() ?: earlier?.takeIf { !again } ?: screen.run { pause(PASTED); fields() }
        var fields = read.orEmpty()
        val first = VoiceRoute.pick(fields, search = search)
        val subject = SpokenCommand.subject(words)
        if (first == null || first.kind == Kind.SEARCH && !first.focused || first.kind == Kind.SEARCH_BUTTON)
            if (screen.open(VoiceScreen.Door.MAP, subject)) return Result.SEARCHED
        if (first == null || first.kind == Kind.SEARCH_BUTTON) {
            if (screen.open(VoiceScreen.Door.SEARCH, subject)) return Result.SEARCHED
        }
        var searching = false
        val tapped = ArrayList<ScreenField>()
        var target = first
        repeat(MOST_STEPS) {
            val place = target ?: return@repeat
            // The keyboard writes there already, and where it stands is not known.
            if (place.placeless) {
                val next = nextPage(place.kind) ?: return write(words, if (searching) Kind.SEARCH else place.kind, seen = true)
                fields = next
                target = VoiceRoute.pick(next, tapped, search)
                return@repeat
            }
            screen.tap(place)
            if (place.kind == Kind.SEARCH_BUTTON || place.kind == Kind.SEARCH) searching = true
            // A bar that opens a page of its own is another view afterwards.
            fields = settled(searching)
            val now = VoiceRoute.pick(if (searching) fields.filter { it.kind != Kind.MESSAGE || it.focused } else fields, tapped + place, search)
            if (now != null && now.placeless) return write(words, if (searching) Kind.SEARCH else now.kind, seen = true)
            if (now != null && now.writable && (now.focused || tapped.any(now::samePlace) || !searching && now.samePlace(place)))
                return write(words, if (searching) Kind.SEARCH else now.kind, seen = now.focused)
            if (now == null && place.writable) return write(words, place.kind) // The screen became unreadable after the tap.
            tapped += place
            target = now
        }
        return when {
            screen.open(VoiceScreen.Door.PLAY, subject) -> Result.SEARCHED
            read == null -> Result.UNREADABLE
            fields.count { it.writable } > 1 -> Result.CHOOSE
            else -> Result.NO_PLACE
        }
    }

    /** Into the field that the keyboard writes to. The driver has tapped it, so there is nothing to look for. [known]: what it is for. */
    fun deliverHere(words: String, known: Kind? = null): Result {
        val field = screen.keyboard()?.field ?: return deliver(words)
        here = true
        return write(words, known ?: field.kind)
    }

    /** Most apps close the keyboard themselves after a search. The one that stays would cover what was found. */
    fun putKeyboardAway() {
        for (wait in GOING) {
            if (screen.keyboard()?.shown != true) return
            screen.pause(wait)
        }
        screen.hideKeyboard()
    }

    /** The driver pressed Send in the panel of NewEra. */
    fun send(): Boolean {
        val button = screen.fields()?.firstOrNull { it.kind == Kind.SEND } ?: return false
        screen.tap(button)
        return true
    }

    /**
     * While an app builds its next page, the keyboard still tells of the field on the last one. A key waits until the app is
     * done with that. null: the field is there as before.
     */
    private fun nextPage(last: Kind): List<ScreenField>? {
        press(VoiceScreen.Key.END)
        // Many pages begin with a search button alone. A message never goes there.
        return screen.fields()?.takeIf { all -> all.any { it.writable || last == Kind.SEARCH && it.kind == Kind.SEARCH_BUTTON } && all.none { it.writable && it.focused } }
    }

    /** Waits for the field that a tap opens, but not longer than a driver would. */
    private fun settled(searching: Boolean): List<ScreenField> {
        var fields = emptyList<ScreenField>()
        for (wait in if (searching) OPENING else SHORT) {
            screen.pause(wait)
            fields = screen.fields().orEmpty()
            if (fields.any { it.writable && it.focused } || clock() > until) break
        }
        return fields
    }

    /** [seen]: the app told that the field has the focus. */
    private fun write(words: String, kind: Kind, seen: Boolean = false): Result {
        var there = true
        try {
            when (kind) {
                Kind.SEARCH -> there = replace(SpokenCommand.subject(words), seen && !again)
                Kind.NUMBER -> append(SpokenDigits.of(words), gap = "")
                else -> append(words)
            }
        } finally { screen.clipboard(null) }
        if (!there) { again = true; return deliver(words) }
        return when (kind) {
            Kind.SEARCH -> Result.SEARCHED
            Kind.MESSAGE -> Result.MESSAGE
            else -> Result.WRITTEN
        }
    }

    private fun press(key: VoiceScreen.Key) = check(screen.press(key)) { "The app did not take the keys" }

    /**
     * A new search takes the place of the old one. False if the app went on to another page before the words came, and only
     * then: with [follow], they are brought there.
     */
    private fun replace(words: String, follow: Boolean): Boolean {
        screen.clipboard(words)
        press(VoiceScreen.Key.SELECT_ALL)
        press(VoiceScreen.Key.PASTE)
        if (!arrived(words.length, follow)) {
            if (follow && moved) return false
            // To write the same once more in place of all that stands there does no harm.
            press(VoiceScreen.Key.SELECT_ALL)
            press(VoiceScreen.Key.PASTE)
            screen.pause(PASTED)
        }
        press(VoiceScreen.Key.ENTER)
        return true
    }

    /**
     * A message goes on where it ended, and it is written once only: words that stand there twice are worse than words that
     * are spoken again. If the field tells that nothing has come, the driver hears about it.
     */
    private fun append(words: String, gap: String = " ") {
        press(VoiceScreen.Key.END)
        val before = held()
        // The second sentence does not stick to the first one.
        val text = if (before > 0) gap + words else words
        screen.clipboard(text)
        press(VoiceScreen.Key.PASTE)
        if (before < 0) { screen.pause(PASTED); return } // The app does not tell.
        for (wait in LATE) {
            screen.pause(wait)
            val now = held()
            // A long text is described in parts, so its length says little. Words that are longer than the text are not in it.
            if (now < 0 || now >= text.length || now > before) return
        }
        error("The words did not arrive")
    }

    private fun held(): Int {
        if (here) screen.keyboard()?.field?.length?.takeIf { it >= 0 }?.let { return it }
        val all = screen.fields()
        val field = all?.firstOrNull { it.writable && it.focused }
        moved = !here && field == null && all?.let { VoiceRoute.pick(it) } != null
        return field?.length ?: -1
    }

    /** Some apps take a moment to put the words into the field, and search for what it has by then. */
    private fun arrived(length: Int, follow: Boolean): Boolean {
        for (wait in ARRIVING) {
            screen.pause(wait)
            val seen = held()
            if (seen == length) return true
            if (follow && moved) continue // Perhaps it is only between two pages.
            if (seen < 0) { screen.pause(PASTED - wait); return true } // The app does not tell.
        }
        return false
    }

    private companion object {
        const val MOST_STEPS = 3
        /** An app that is slow to describe itself is not asked again and again. */
        const val LONGEST = 9_000L
        const val PASTED = 450L
        val ARRIVING = longArrayOf(120, 250, 400)
        /** A keyboard that is just starting holds the keys back for some seconds. Words that come late are not lost. */
        val LATE = longArrayOf(120, 250, 400, 600, 800, 1_000, 1_200, 1_200)
        val OPENING = longArrayOf(300, 350, 500)
        val SHORT = longArrayOf(250)
        val GOING = longArrayOf(150, 200, 250)
    }
}
