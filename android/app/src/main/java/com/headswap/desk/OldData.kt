package com.headswap.desk

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore

/** Versions up to 0.0.40 had reward videos and a balance of hours. Removes what they stored on the phone. */
internal object OldData {
    private const val LEDGER = "reserve-local-v1.enc"
    private const val KEY = "newera.reserve.local.v1"
    private val PREFERENCES = listOf("drive_reserve_test_only", "startio_privacy_v1", "ads")

    fun remove(context: Context) {
        val app = context.applicationContext
        val stored = app.dataDir.resolve("shared_prefs")
        PREFERENCES.filter { stored.resolve("$it.xml").exists() }.forEach(app::deleteSharedPreferences)
        val ledger = File(app.noBackupFilesDir, LEDGER)
        if (!ledger.exists()) return
        // The key goes first: a ledger that is still there makes the next start try again.
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(KEY) }
            .onSuccess { AtomicFile(ledger).delete() }
            .onFailure { AppLog.e("Old balance not removed", it) }
    }
}
