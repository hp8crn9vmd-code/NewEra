package com.headswap.desk.voice

import com.headswap.desk.voice.ScreenField.Kind

/**
 * What `dumpsys input_method` says about the text field that the keyboard writes to. Apps that draw their own pages show
 * Android no views, but a field that takes the keyboard describes itself here, whatever it is made of.
 */
internal object EditorDump {
    /** The field of [packageName] on [displayId] that has the keyboard now, without a place. null if there is none. */
    fun field(text: CharSequence, displayId: Int, packageName: String): ScreenField? {
        if (!here(text, displayId)) return null
        for (start in EDITOR.findAll(text)) {
            val about = text.subSequence(start.range.last + 1, minOf(text.length, start.range.last + 1 + LONGEST))
            val name = PACKAGE.find(about)?.groupValues?.get(1)
            if (name != packageName) continue
            val type = TYPE.find(about)?.groupValues?.get(1)?.toLongOrNull(16)?.toInt() ?: continue
            val options = OPTIONS.find(about)?.groupValues?.get(1)?.toLongOrNull(16)?.toInt() ?: 0
            val hint = HINT.find(about)?.groupValues?.get(1)?.takeIf { it != "null" }
            val named = NAME.find(about)?.groupValues?.get(1)?.takeIf { it != "null" }
            return kind(type, options, hint, named)?.let { ScreenField(it, 0, 0, 1, 1, focused = true,
                // A page that is drawn may not tell how its text grows. A search is then written once more, which does no harm.
                length = if (it == Kind.SEARCH) letters(text, displayId, packageName) else -1) }
        }
        return null
    }

    /**
     * How many letters stand before the cursor of the field that [packageName] writes in on [displayId]. After a paste, or a
     * jump to the end, that is all of them. Every text field of Android tells this to the keyboard. -1 if it is not known, or
     * if something is selected.
     */
    fun letters(text: CharSequence, displayId: Int, packageName: String): Int {
        if (!here(text, displayId)) return -1
        for (head in APP.findAll(text)) {
            val from = head.range.last + 1
            val about = text.subSequence(from, minOf(text.length, APP.find(text, from)?.range?.first ?: text.length, from + WHOLE))
            // Without a keyboard at the other end nobody is told that the cursor has moved.
            if (PACKAGE.find(about)?.groupValues?.get(1) != packageName || !LISTENED.containsMatchIn(about)) continue
            val (start, end) = CURSOR.find(about)?.destructured ?: continue
            return start.toIntOrNull()?.takeIf { it >= 0 && start == end } ?: -1
        }
        return -1
    }

    /** The keyboard has one partner at a time. */
    private fun here(text: CharSequence, displayId: Int) = CLIENT.find(text)?.groupValues?.get(1)?.toIntOrNull() == displayId

    /** null: nothing takes text there, or it is a password. Many fields say what they are for only in the [hint] that they show. */
    fun kind(inputType: Int, imeOptions: Int, hint: String? = null, name: String? = null): Kind? {
        fun says(topic: FieldWords.Topic) = FieldWords.says(hint, topic) || FieldWords.says(name, topic)
        val form = inputType and 0xf
        val variation = inputType and 0xff0
        return when {
            form == 0 -> null
            form == 1 && variation in setOf(0x80, 0x90, 0xe0) || form == 2 && variation == 0x10 -> null
            says(FieldWords.Topic.PASSWORD) -> null
            form != 1 -> Kind.NUMBER
            variation == 0x10 || says(FieldWords.Topic.SEARCH) -> Kind.SEARCH // An address bar searches too.
            variation in setOf(0x40, 0x50) || says(FieldWords.Topic.MESSAGE) -> Kind.MESSAGE
            (imeOptions and 0xff) in setOf(2, 3) -> Kind.SEARCH // "Go" and "Search"
            (imeOptions and 0xff) == 4 -> Kind.MESSAGE // "Send"
            else -> Kind.TEXT
        }
    }

    private const val LONGEST = 1_500
    private const val WHOLE = 8_000
    private val APP = Regex("Input method client state for ")
    private val LISTENED = Regex("\\bmActive=true\\b(?s:.{0,200}?)\\bmCur(?:Ime)?Id=(?!null)")
    private val CURSOR = Regex("\\bmCursorSelStart=(-?\\d+)\\s+mCursorSelEnd=(-?\\d+)")
    private val CLIENT = Regex("\\b(?:mC|c)urClient=\\s*ClientState\\{[^}\\n]*(?:[sS]elfReportedD|\\bd)isplayId=(-?\\d+)")
    private val EDITOR = Regex("(?:mCurrentTextBoxAttribute|mCurrentEditorInfo|mCurAttribute|mCurEditorInfo|mInputEditorInfo):")
    private val TYPE = Regex("inputType=0x([0-9a-fA-F]+)")
    private val OPTIONS = Regex("imeOptions=0x([0-9a-fA-F]+)")
    private val HINT = Regex("\\bhintText=([^\\n]{0,200}?) label=")
    private val NAME = Regex("\\bfieldName=(\\S{1,100})")
    private val PACKAGE = Regex("packageName=([\\w.]+)")
}
