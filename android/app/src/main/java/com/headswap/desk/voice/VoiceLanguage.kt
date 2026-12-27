package com.headswap.desk.voice

import java.util.Locale

/** The language that the driver speaks. The interface is English, so it says nothing about that. */
internal object VoiceLanguage {
    const val AUTOMATIC = ""

    /** Offered besides the languages of the phone. The service on the phone decides what it really knows. */
    private val COMMON = listOf("ar-SA", "ar-EG", "ar-AE", "en-US", "en-GB", "ru-RU", "tr-TR", "fa-IR", "ur-PK", "hi-IN",
        "fr-FR", "de-DE", "es-ES", "it-IT", "pt-BR", "zh-CN")

    /** The first one is expected. The recognizer may change to one of the others, where Android can do that. */
    fun spoken(choice: String, phone: List<String>): List<String> {
        val own = phone.filter(::usable).distinct()
        return when {
            choice != AUTOMATIC && usable(choice) -> listOf(choice)
            own.isEmpty() -> listOf("en-US")
            else -> own.take(4)
        }
    }

    fun offered(phone: List<String>): List<String> = (phone.filter(::usable) + COMMON).distinct()

    fun name(tag: String): String = Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH)

    private fun usable(tag: String) = Locale.forLanguageTag(tag).language.let { it.isNotEmpty() && it != "und" }
}
