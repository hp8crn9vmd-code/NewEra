package com.headswap.desk

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList

/** The app has English text only, so it offers no language choice. */
object AppLocale {
    /**
     * Versions up to 0.0.38 let the user pick Russian for the app in Android settings. Without that entry the choice
     * could no longer be changed there, so an old one is removed and the app follows the system locale again.
     */
    fun dropOldChoice(ctx: Context) {
        val manager = ctx.getSystemService(LocaleManager::class.java) ?: return
        if (!manager.applicationLocales.isEmpty) manager.applicationLocales = LocaleList.getEmptyLocaleList()
    }
}
