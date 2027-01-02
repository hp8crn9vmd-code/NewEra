package com.headswap.desk.voice

/**
 * How a name sounds, whatever letters it is written in. Speech recognition writes "يوتيوب" and the app is called YouTube, or
 * "انستجرام", "انستغرام" and "انستقرام" for Instagram. What carries a name in both is the row of its consonants; letters that
 * stand for the same sound in Arabic or Latin share one sign. The vowels only decide between two names that are otherwise alike.
 */
internal object SpokenSound {
    /** [firm]: the consonants, each with every sign that it may have. [full]: with the vowels between them. */
    class Name internal constructor(internal val firm: List<String>, internal val full: List<String>) {
        /** Too few sounds to tell one name from another. */
        val short get() = firm.size < 2
        val long get() = firm.size >= 3
    }

    fun of(text: String): Name {
        val full = ArrayList<String>()
        for (word in SpokenApp.plain(text).split(' ')) if (word.isNotEmpty()) word(word.removePrefix(if (word.length > 4) "ال" else ""), full)
        // "pp" is one sound, and so is the end of one word and the same beginning of the next.
        val even = full.filterIndexed { at, one -> at == 0 || full[at - 1] != one }
        return Name(even.filter { it !in VOWELS }, even)
    }

    fun same(one: Name, other: Name) = !one.short && one.firm.size == other.firm.size && one.firm.indices.all { alike(one.firm[it], other.firm[it]) }
    /** "انستا" and "insta" are how people call Instagram. */
    fun begins(name: Name, spoken: Name) = spoken.long && spoken.firm.size < name.firm.size && spoken.firm.indices.all { alike(spoken.firm[it], name.firm[it]) }

    /** How far two names are apart, vowels included. Arabic leaves out short ones, so another vowel weighs more than a missing one. */
    fun distance(one: Name, other: Name): Int {
        var row = IntArray(other.full.size + 1) { it }
        for (i in one.full.indices) {
            val next = IntArray(row.size); next[0] = i + 1
            for (j in other.full.indices) next[j + 1] = minOf(next[j] + 1, row[j + 1] + 1, row[j] + if (alike(one.full[i], other.full[j])) 0 else 2)
            row = next
        }
        return row.last()
    }

    private fun alike(one: String, other: String) = one.any { it in other }

    private fun word(word: String, out: MutableList<String>) {
        var at = 0
        while (at < word.length) {
            val pair = LATIN_PAIRS[word.substring(at, minOf(at + 2, word.length))]
            val letter = word[at]
            when {
                // "اوبر": the first letter only carries the vowel after it. "Waze": nobody says the last one.
                at == 0 && letter == 'ا' && word.getOrNull(1).let { it == 'و' || it == 'ي' } -> Unit
                letter == 'e' && at == word.lastIndex && at > 2 -> Unit
                pair != null -> { out += pair; at += 2; continue }
                // "w" and "y" carry a name only at its beginning: in the middle they stand for a vowel.
                at == 0 && (letter == 'w' || letter == 'و') -> out += "w"
                at == 0 && (letter == 'y' || letter == 'ي') -> out += "y"
                letter == 'x' -> { out += "k"; out += "s" }
                // "Facebook", and not "Camera".
                letter == 'c' -> out += if (word.getOrNull(at + 1).let { it == 'e' || it == 'i' || it == 'y' }) "s" else "k"
                else -> LETTERS[letter]?.let { out += it }
            }
            at++
        }
    }

    private val VOWELS = setOf("a", "i", "u")
    private val LATIN_PAIRS = mapOf("sh" to "c", "ch" to "ck", "ph" to "f", "gh" to "g", "kh" to "k", "ck" to "k", "wh" to "w", "th" to "t", "تش" to "c")
    private val LETTERS: Map<Char, String> = buildMap {
        fun put(letters: String, sign: String) = letters.forEach { put(it, sign) }
        put("bpبپ", "p"); put("tتطث", "t"); put("dدضذ", "d"); put("fvفڤ", "f"); put("szسصزظ", "s")
        put("kكخ", "k"); put("qق", "kg"); put("gjجغگ", "g"); put("lل", "l"); put("mم", "m"); put("nن", "n"); put("rر", "r"); put("ش", "c"); put("چ", "c")
        put("aا", "a"); put("eiyيئ", "i"); put("ouwوؤ", "u")
        for (digit in '0'..'9') put(digit, "$digit")
        "٠١٢٣٤٥٦٧٨٩".forEachIndexed { value, letter -> put(letter, "$value") }
    }
}
