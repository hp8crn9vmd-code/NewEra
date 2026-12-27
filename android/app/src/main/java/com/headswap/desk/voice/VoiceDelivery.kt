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
    fun press(key: Key)
    /** False if the app has no such door. */
    fun open(door: Door, words: String): Boolean
    /** null: they are no longer needed, once the app has handled the keys it was given. */
    fun clipboard(words: String?)
    fun pause(millis: Long)
}

/** Where words go, decided from what is on the screen and nothing else. */
internal object VoiceRoute {
    /** @param tried search buttons that led nowhere yet */
    fun pick(fields: List<ScreenField>, tried: List<ScreenField> = emptyList()): ScreenField? {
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

/** Brings spoken words into the open app, step by step, and looks at the screen again after each step. */
internal class VoiceDelivery(private val screen: VoiceScreen) {
    enum class Result {
        /** The app searches for the words. */
        SEARCHED,
        /** The words stand in the message box. Only the driver sends them. */
        MESSAGE,
        /** The words stand in another text field. */
        WRITTEN,
        /** The app shows no place for them. */
        NO_PLACE
    }

    fun deliver(words: String): Result {
        var fields = screen.fields().orEmpty()
        val first = VoiceRoute.pick(fields)
        if (first == null || first.kind == Kind.SEARCH && !first.focused || first.kind == Kind.SEARCH_BUTTON)
            if (screen.open(VoiceScreen.Door.MAP, words)) return Result.SEARCHED
        if (first == null || first.kind == Kind.SEARCH_BUTTON) {
            if (screen.open(VoiceScreen.Door.SEARCH, words)) return Result.SEARCHED
        }
        var searching = false
        val tapped = ArrayList<ScreenField>()
        var target = first
        repeat(MOST_STEPS) {
            val place = target ?: return@repeat
            screen.tap(place)
            if (place.kind == Kind.SEARCH_BUTTON || place.kind == Kind.SEARCH) searching = true
            // A bar that opens a page of its own is another view afterwards.
            fields = settled(searching)
            val now = VoiceRoute.pick(if (searching) fields.filter { it.kind != Kind.MESSAGE || it.focused } else fields, tapped + place)
            if (now != null && now.writable && (now.focused || tapped.any(now::samePlace) || !searching && now.samePlace(place)))
                return write(words, if (searching) Kind.SEARCH else now.kind)
            if (now == null && place.writable) return write(words, place.kind) // The screen became unreadable after the tap.
            tapped += place
            target = now
        }
        return if (screen.open(VoiceScreen.Door.PLAY, words)) Result.SEARCHED else Result.NO_PLACE
    }

    /** The driver pressed Send in the panel of NewEra. */
    fun send(): Boolean {
        val button = screen.fields()?.firstOrNull { it.kind == Kind.SEND } ?: return false
        screen.tap(button)
        return true
    }

    /** Waits for the field that a tap opens, but not longer than a driver would. */
    private fun settled(searching: Boolean): List<ScreenField> {
        var fields = emptyList<ScreenField>()
        for (wait in if (searching) OPENING else SHORT) {
            screen.pause(wait)
            fields = screen.fields().orEmpty()
            if (fields.any { it.writable && it.focused }) break
        }
        return fields
    }

    private fun write(words: String, kind: Kind): Result {
        screen.clipboard(words)
        try {
            // A new search takes the place of the old one. A message goes on where it ended.
            screen.press(if (kind == Kind.SEARCH) VoiceScreen.Key.SELECT_ALL else VoiceScreen.Key.END)
            screen.press(VoiceScreen.Key.PASTE)
            // Some apps take a moment to put the words into the field, and search for what it has by then.
            screen.pause(PASTED)
            if (kind == Kind.SEARCH) screen.press(VoiceScreen.Key.ENTER)
        } finally { screen.clipboard(null) }
        return when (kind) {
            Kind.SEARCH -> Result.SEARCHED
            Kind.MESSAGE -> Result.MESSAGE
            else -> Result.WRITTEN
        }
    }

    private companion object {
        const val MOST_STEPS = 3
        const val PASTED = 450L
        val OPENING = longArrayOf(300, 350, 500)
        val SHORT = longArrayOf(250)
    }
}
