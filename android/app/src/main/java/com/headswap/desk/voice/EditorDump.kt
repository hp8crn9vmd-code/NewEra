package com.headswap.desk.voice

import com.headswap.desk.voice.ScreenField.Kind

/**
 * What `dumpsys input_method` says about the text field that the keyboard writes to. Apps that draw their own pages show
 * Android no views, but a field that takes the keyboard describes itself here, whatever it is made of.
 */
internal object EditorDump {
    /** The field of [packageName] on [displayId] that has the keyboard now, without a place. null if there is none. */
    fun field(text: CharSequence, displayId: Int, packageName: String): ScreenField? {
        // The keyboard has one partner at a time.
        val partner = CLIENT.find(text)?.groupValues?.get(1)?.toIntOrNull()
        if (partner != displayId) return null
        for (start in EDITOR.findAll(text)) {
            val about = text.subSequence(start.range.last + 1, minOf(text.length, start.range.last + 1 + LONGEST))
            val name = PACKAGE.find(about)?.groupValues?.get(1)
            if (name != packageName) continue
            val type = TYPE.find(about)?.groupValues?.get(1)?.toLongOrNull(16)?.toInt() ?: continue
            val options = OPTIONS.find(about)?.groupValues?.get(1)?.toLongOrNull(16)?.toInt() ?: 0
            return kind(type, options)?.let { ScreenField(it, 0, 0, 1, 1, focused = true) }
        }
        return null
    }

    /** null: nothing takes text there, or it is a password. */
    fun kind(inputType: Int, imeOptions: Int): Kind? {
        val form = inputType and 0xf
        val variation = inputType and 0xff0
        return when {
            form == 0 -> null
            form == 1 && variation in setOf(0x80, 0x90, 0xe0) || form == 2 && variation == 0x10 -> null
            form == 1 && variation == 0x10 -> Kind.SEARCH // An address bar searches too.
            form == 1 && variation in setOf(0x40, 0x50) -> Kind.MESSAGE
            form == 1 && (imeOptions and 0xff) in setOf(2, 3) -> Kind.SEARCH // "Go" and "Search"
            form == 1 && (imeOptions and 0xff) == 4 -> Kind.MESSAGE // "Send"
            else -> Kind.TEXT
        }
    }

    private const val LONGEST = 1_500
    private val CLIENT = Regex("\\b(?:mC|c)urClient=\\s*ClientState\\{[^}\\n]*(?:[sS]elfReportedD|\\bd)isplayId=(-?\\d+)")
    private val EDITOR = Regex("(?:mCurrentTextBoxAttribute|mCurrentEditorInfo|mCurAttribute|mCurEditorInfo|mInputEditorInfo):")
    private val TYPE = Regex("inputType=0x([0-9a-fA-F]+)")
    private val OPTIONS = Regex("imeOptions=0x([0-9a-fA-F]+)")
    private val PACKAGE = Regex("packageName=([\\w.]+)")
}
