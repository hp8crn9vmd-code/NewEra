package com.headswap.desk.voice

/**
 * The keyboard of Android in the window of the open app. [height]: how much of the window it covers, in percent from
 * below, or 0 if it floats or nobody knows. [field]: what it writes to, null for a password and for what is not known.
 */
internal data class CarKeyboard(val shown: Boolean, val height: Int = 0, val field: ScreenField? = null) {
    /** What the field takes. One that does not tell the keyboard may stand beside a send button in [page], or have a name there. */
    fun kind(page: () -> List<ScreenField>?): ScreenField.Kind? = field?.kind?.let { told ->
        if (told != ScreenField.Kind.TEXT) told else page()?.firstOrNull { it.writable && it.focused && !it.placeless }?.kind ?: told
    }

    fun encode(): IntArray = if (!shown) intArrayOf(0) else intArrayOf(1 + height) + ScreenField.encode(listOfNotNull(field))

    companion object {
        fun decode(values: IntArray?): CarKeyboard? {
            val cover = values?.firstOrNull() ?: return null
            if (cover == 0 && values.size == 1) return CarKeyboard(false)
            if (cover !in 1..101) return null
            val field = ScreenField.decode(values.copyOfRange(1, values.size)) ?: return null
            return CarKeyboard(true, cover - 1, field.firstOrNull())
        }

        /** In percent of a window that is [window] high. A keyboard that floats, or that fills the window, is not a strip below the app. */
        fun height(top: Int, bottom: Int, window: Int): Int {
            if (window <= 0 || bottom * 100L < window * 95L) return 0
            return ((window - top) * 100L + window - 1).div(window).toInt().takeIf { it in 15..85 } ?: 0
        }
    }
}

/** Finds out whether a tap of the driver has opened a text field: the keyboard comes, and it was not there before. */
internal class FieldTap(private val screen: VoiceScreen, private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    @Volatile private var until = clock() + PATIENCE_MS

    /** Another tap. The same field may have been meant, so what has been seen stays true. */
    fun again() { until = clock() + PATIENCE_MS }

    /** Blocking. null: no field for words was opened, or the tap is no longer [wanted]. */
    fun await(wanted: () -> Boolean): CarKeyboard? {
        // Somebody who types already goes on typing.
        if (screen.keyboard()?.shown != false) return null
        var nameless = 0
        var pause = FIRST_MS
        while (wanted() && clock() < until) {
            screen.pause(pause)
            pause = minOf(pause + FIRST_MS / 2, LONGEST_PAUSE_MS)
            val now = screen.keyboard() ?: return null
            if (!now.shown) continue
            if (now.field != null) return now.takeIf { wanted() }
            // The keyboard can be seen a moment before it is known what it writes to. A password stays nameless.
            if (++nameless >= NAMELESS) return null
        }
        return null
    }

    private companion object {
        /** A search that opens a page of its own takes about a second on a slow phone. */
        const val PATIENCE_MS = 1_800L
        const val FIRST_MS = 80L
        const val LONGEST_PAUSE_MS = 240L
        const val NAMELESS = 3
    }
}
