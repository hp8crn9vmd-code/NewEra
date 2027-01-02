package com.headswap.desk.notify

import java.util.Locale

/** What of a notification is read aloud, and in which language. */
internal object SpokenNotice {
    private const val MOST = 600
    private val LINK = Regex("""(?:https?://|www\.)\S+""", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("""[ \t]+""")
    private val LINES = Regex("""\s*\n\s*""")

    /** Who and what. Nobody wants to hear the letters of a link or the names of small pictures. */
    fun words(notice: Notice): String {
        val text = plain(notice.text)
        val who = if (notice.who == notice.app) "" else plain(notice.who)
        val all = listOf(who, text).filter(String::isNotBlank).joinToString(". ")
        if (all.length <= MOST) return all
        return all.take(MOST).substringBeforeLast(' ')
    }

    private fun plain(text: String): String {
        val kept = StringBuilder()
        LINK.replace(text, " ").codePoints().forEach { one ->
            when {
                // Small pictures, and what changes or joins them.
                Character.getType(one) == Character.OTHER_SYMBOL.toInt() || one in 0x1F3FB..0x1F3FF || one == 0xFE0F || one == 0x200D || one == 0x20E3 -> kept.append(' ')
                else -> kept.appendCodePoint(one)
            }
        }
        return LINES.replace(kept.toString().trim(), ". ").replace(SPACES, " ").trim()
    }

    /** The language of the phone that is written in these letters, or the most common one for them. null: no letters. */
    fun language(text: String, phone: List<String>): String? {
        val counts = HashMap<String, Int>()
        text.codePoints().filter(Character::isLetter).forEach { one ->
            val letters = Character.UnicodeScript.of(one).name.let { if (it == "HIRAGANA" || it == "KATAKANA") "JAPANESE" else it }
            counts.merge(letters, 1, Int::plus)
        }
        // Japanese is written with Chinese letters too, but Chinese never with Japanese ones.
        val letters = if ("JAPANESE" in counts) "JAPANESE" else counts.maxByOrNull { it.value }?.key ?: return null
        return phone.firstOrNull { lettersOf(it) == letters } ?: USUAL[letters]
    }

    private fun lettersOf(tag: String) = when (Locale.forLanguageTag(tag).language) {
        "ar", "fa", "ur", "ps", "ckb" -> "ARABIC"
        "he", "iw", "yi" -> "HEBREW"
        "ru", "uk", "bg", "sr", "mk", "be", "kk", "ky", "mn" -> "CYRILLIC"
        "el" -> "GREEK"
        "hi", "mr", "ne" -> "DEVANAGARI"
        "th" -> "THAI"
        "ko" -> "HANGUL"
        "ja" -> "JAPANESE"
        "zh", "yue" -> "HAN"
        "hy" -> "ARMENIAN"
        "ka" -> "GEORGIAN"
        "bn" -> "BENGALI"
        "ta" -> "TAMIL"
        else -> "LATIN"
    }
    private val USUAL = mapOf("ARABIC" to "ar", "HEBREW" to "he", "CYRILLIC" to "ru", "GREEK" to "el", "DEVANAGARI" to "hi", "THAI" to "th",
        "HANGUL" to "ko", "JAPANESE" to "ja", "HAN" to "zh", "ARMENIAN" to "hy", "GEORGIAN" to "ka", "BENGALI" to "bn", "TAMIL" to "ta", "LATIN" to "en")
}
