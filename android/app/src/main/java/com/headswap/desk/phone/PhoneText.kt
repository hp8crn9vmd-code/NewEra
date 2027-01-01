package com.headswap.desk.phone

import com.headswap.desk.voice.FieldWords
import java.util.Locale

/** What the phone pages make of names, numbers and times. No Android in here, so every rule has a test. */
internal object PhoneText {
    private val SEPARATOR = Regex("[^\\p{L}\\p{N}]+")

    /** The words of a name as they are compared: lower case, without accents and with one form for each Arabic letter. */
    fun words(name: CharSequence): List<String> = FieldWords.plain(name).split(SEPARATOR).filter { it.isNotEmpty() }

    /** Digits of every script become 0–9. A plus stays at the beginning only; the signs of codes stay everywhere. */
    fun number(text: CharSequence): String {
        val out = StringBuilder(text.length)
        for (c in text) when {
            Character.isDigit(c) -> out.append(Character.digit(c, 10))
            c == '+' || c == '\uFF0B' -> if (out.isEmpty()) out.append('+')
            c == '*' || c == '#' -> out.append(c)
        }
        return out.toString()
    }

    /**
     * The end of a number, by which +966 50 123 4567, 00966501234567 and 050 123 4567 are the same. null for a number
     * that is too short for it: that one has to be equal as a whole.
     */
    fun tail(number: String): String? = number.filter(Char::isDigit).takeIf { it.length >= TAIL }?.takeLast(TAIL)

    fun same(one: String, other: String): Boolean {
        val a = number(one); val b = number(other)
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || tail(a)?.let { it == tail(b) } == true
    }

    /** The key of a phone on which a letter stands, in Latin and in Arabic. */
    fun key(c: Char): Char? = when (c) {
        in '0'..'9' -> c
        'a', 'b', 'c' -> '2'
        'd', 'e', 'f' -> '3'
        'g', 'h', 'i' -> '4'
        'j', 'k', 'l' -> '5'
        'm', 'n', 'o' -> '6'
        'p', 'q', 'r', 's' -> '7'
        't', 'u', 'v' -> '8'
        'w', 'x', 'y', 'z' -> '9'
        // As printed on Arabic keypads. The forms of Alef, Teh Marbuta and Yeh are one letter each by now.
        'ب', 'ت', 'ث', 'پ' -> '2'
        'ا', 'ء', 'ٱ' -> '3'
        'س', 'ش', 'ص', 'ض' -> '4'
        'د', 'ذ', 'ر', 'ز', 'ژ' -> '5'
        'ج', 'ح', 'خ', 'چ' -> '6'
        'ن', 'ه', 'و', 'ي' -> '7'
        'ف', 'ق', 'ك', 'ل', 'م', 'گ', 'ڤ' -> '8'
        'ط', 'ظ', 'ع', 'غ' -> '9'
        else -> null
    }

    /** What is written on the keys for somebody who reads Arabic. */
    val ARABIC_KEYS = mapOf('2' to "ب ت ث", '3' to "ا ء", '4' to "س ش ص ض", '5' to "د ذ ر ز", '6' to "ج ح خ", '7' to "ن ه و ي",
        '8' to "ف ق ك ل م", '9' to "ط ظ ع غ")

    /** A word as it is typed on the keypad. null if a letter of it stands on no key. */
    fun keys(word: String): String? {
        val out = StringBuilder(word.length)
        for (c in word) out.append(key(if (Character.isDigit(c)) '0' + Character.digit(c, 10) else c) ?: return null)
        return out.toString()
    }

    /** One or two letters for the round sign of a person without a picture. Arabic letters stay apart. */
    fun initials(name: String): String {
        val words = name.trim().split(Regex("\\s+")).mapNotNull { word -> word.firstOrNull { it.isLetter() } }
        if (words.isEmpty()) return ""
        val first = words.first()
        // Two Arabic letters in a row would be joined and read as a word.
        if (words.size == 1 || Character.UnicodeScript.of(first.code) != Character.UnicodeScript.LATIN) return first.uppercaseChar().toString()
        return "" + first.uppercaseChar() + words.last().uppercaseChar()
    }

    /** The letter under which a name stands in the list. "#" for everything that does not begin with a letter. */
    fun letter(name: String): String = FieldWords.plain(name.trim()).firstOrNull()?.takeIf { it.isLetter() }?.uppercaseChar()?.toString() ?: "#"

    /** How long a call lasted or lasts: 0:07, 12:30, 1:05:09. */
    fun duration(seconds: Long): String {
        val all = seconds.coerceAtLeast(0)
        val hours = all / 3600; val minutes = all % 3600 / 60; val rest = all % 60
        return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, rest) else String.format(Locale.US, "%d:%02d", minutes, rest)
    }

    /**
     * When a call was, as one says it: "Just now", "12 min ago", the time of today, "Yesterday 21:40", "Mon 08:15", "3 May".
     * [clock] and [date] format a moment; [day] counts days in the time zone of the phone.
     */
    fun ago(at: Long, now: Long, day: (Long) -> Long, clock: (Long) -> String, weekday: (Long) -> String, date: (Long) -> String): String {
        val minutes = (now - at) / 60_000
        val days = day(now) - day(at)
        return when {
            at > now + 60_000 -> date(at) // The clock of the phone was changed.
            minutes < 1 -> "Just now"
            minutes < 60 -> "$minutes min ago"
            days <= 0L -> clock(at)
            days == 1L -> "Yesterday ${clock(at)}".trim()
            days < 7L -> "${weekday(at)} ${clock(at)}".trim()
            else -> date(at)
        }
    }

    /** Groups long numbers so that they can be read at a glance. Codes and short numbers stay as they are. */
    fun readable(number: String, formatted: String?): String = if (number.any { it == '*' || it == '#' }) number else formatted?.takeIf { it.isNotBlank() } ?: number

    private const val TAIL = 8
}
