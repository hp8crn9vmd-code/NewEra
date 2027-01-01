package com.headswap.desk.qa

import android.app.UiAutomation
import android.os.ParcelFileDescriptor

/**
 * The providers of other apps that NewEra holds on to. When such an app ends, for example because Google Play services were
 * updated, Android ends everybody who holds one of its providers firmly ("s" above zero), and a trip would end with NewEra.
 */
internal object ProviderHold {
    private val connection = Regex("""(\d+):com\.newera\.app/\S+ s(\d+)/(\d+) u(\d+)/(\d+)""")

    fun of(ui: UiAutomation): String {
        val text = ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand("dumpsys activity providers")).use { String(it.readBytes()) }
        var record = ""
        val held = linkedSetOf<String>()
        for (line in text.lines()) {
            Regex("""ContentProviderRecord\{\S+ \S+ ([^}]+)\}""").find(line)?.let { record = it.groupValues[1] }
            connection.find(line)?.let { if (!record.startsWith("com.newera.app/")) held += "$record s${it.groupValues[2]} u${it.groupValues[4]}" }
        }
        return held.joinToString(" | ").ifEmpty { "none" }
    }
}
