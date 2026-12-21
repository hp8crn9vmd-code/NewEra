package com.headswap.desk

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

object AppLocale {
    /** Override only the language so display metrics and font scale still follow the window. */
    fun wrap(base: Context): Context {
        val english = Configuration().apply { setLocale(Locale.ENGLISH) }
        return base.createConfigurationContext(english)
    }
}
