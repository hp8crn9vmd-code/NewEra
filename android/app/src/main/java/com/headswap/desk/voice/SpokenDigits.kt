package com.headswap.desk.voice

/** "079 123 4567", and the same in Arabic digits, for a field that takes digits only. */
internal object SpokenDigits {
    fun of(words: String): String {
        val digits = buildString {
            for (c in words) when {
                Character.digit(c, 10) >= 0 -> append(Character.digit(c, 10))
                c in "+*#.,/:" -> append(c)
                c == '\u066B' -> append('.') // The decimal sign of the Arabic digits.
            }
        }.trim('.', ',', ':', '/')
        // Nothing but words: the field decides.
        return if (digits.any(Char::isDigit)) digits else words
    }
}
