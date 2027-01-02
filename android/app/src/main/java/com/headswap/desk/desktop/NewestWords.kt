package com.headswap.desk.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.text.Layout
import android.text.StaticLayout
import android.view.View
import android.widget.TextView

/**
 * What the driver says, in a few lines. When there is no room for all of it the beginning goes, because the eye looks for
 * the words that were spoken last. Android itself can leave out the beginning of a single line only: of several lines it
 * hides the end, so that a message would be sent whose last words nobody has seen.
 */
@SuppressLint("ViewConstructor")
internal class NewestWords(context: Context) : TextView(context) {
    var words: String = ""
        set(value) { if (field != value) { field = value; contentDescription = value; text = value } }

    init {
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val room = MeasureSpec.getSize(widthSpec) - compoundPaddingLeft - compoundPaddingRight
        if (room > 0 && MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
            val shown = newest(words, maxLines) { StaticLayout.Builder.obtain(it, 0, it.length, paint, room).setIncludePad(includeFontPadding)
                .setBreakStrategy(breakStrategy).setHyphenationFrequency(hyphenationFrequency).build().let(::starts) }
            if (!text.contentEquals(shown)) text = shown
        }
        super.onMeasure(widthSpec, heightSpec)
    }

    private fun starts(layout: Layout) = List(layout.lineCount, layout::getLineStart)

    companion object {
        /** [lines]: where each line of a text begins. */
        fun newest(words: String, most: Int, lines: (String) -> List<Int>): String {
            val begins = lines(words)
            if (begins.size <= most) return words
            var from = begins[begins.size - most]
            while (from < words.length) {
                val shown = "… " + words.substring(from).trimStart()
                if (lines(shown).size <= most) return shown
                // The sign took the room of a word. So one word less.
                val next = words.indexOfFirst(from + 1)
                if (next < 0) return shown
                from = next
            }
            return words
        }

        private fun String.indexOfFirst(from: Int): Int = (from until length).firstOrNull { this[it].isWhitespace() } ?: -1
    }
}
