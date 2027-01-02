package com.headswap.desk.voice

import java.util.Locale

/** The language that the driver speaks. The interface is English, so it says nothing about that. */
internal object VoiceLanguage {
    const val AUTOMATIC = ""

    /** Offered besides the languages of the phone. The service on the phone decides what it really knows. */
    private val COMMON = listOf("ar-SA", "ar-EG", "ar-AE", "en-US", "en-GB", "ru-RU", "tr-TR", "fa-IR", "ur-PK", "hi-IN",
        "fr-FR", "de-DE", "es-ES", "it-IT", "pt-BR", "zh-CN")

    /** The first one is expected. The recognizer may change to one of the others, where Android can do that. */
    fun spoken(choice: String, phone: List<String>, keyboard: List<String> = emptyList()): List<String> {
        val own = phone.filter(::usable).distinct().toMutableList()
        // Only languages that the phone does not name itself. Two kinds of one language would only confuse the recognizer.
        for (tag in keyboard) if (usable(tag) && own.none { language(it) == language(tag) }) own += complete(tag)
        return when {
            choice != AUTOMATIC && usable(choice) -> listOf(choice)
            own.isEmpty() -> listOf("en-US")
            else -> own.take(4)
        }
    }

    fun offered(phone: List<String>): List<String> = (phone.filter(::usable) + COMMON).distinct()

    fun name(tag: String): String = Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH)

    private fun language(tag: String) = Locale.forLanguageTag(tag).language
    /** A keyboard often says "ar" alone, and the recognizer knows Arabic by country. */
    private fun complete(tag: String) = if (Locale.forLanguageTag(tag).country.isNotEmpty()) Locale.forLanguageTag(tag).let { "${it.language}-${it.country}" }
        else COMMON.firstOrNull { language(it) == language(tag) } ?: language(tag)
    private fun usable(tag: String) = language(tag).let { it.isNotEmpty() && it != "und" && it != "zz" }
}
