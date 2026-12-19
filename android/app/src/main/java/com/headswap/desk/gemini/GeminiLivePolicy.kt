package com.headswap.desk.gemini

import android.app.Notification

/** Pure rules for recognising Gemini, its widget and its Live session. Unit-tested without Android. */
internal object GeminiLivePolicy {
    /** Gemini runs in its own app on some phones and inside the Google app on others. */
    const val GEMINI_PACKAGE = "com.google.android.apps.bard"
    const val GOOGLE_PACKAGE = "com.google.android.googlequicksearchbox"
    val PACKAGES = setOf(GEMINI_PACKAGE, GOOGLE_PACKAGE)

    /** Delay before the phone returns to the dimmed NewEra screen, so Live has time to open its microphone. */
    const val DIM_DELAY_MS = 1_800L

    private val LIVE_WORDS = listOf("live", "لايف", "مباشر")
    private val GEMINI_WORDS = listOf("gemini", "bard", "جيمني", "جيميني")

    /**
     * A Live conversation shows an ongoing call-style notification ("Live" with Hold and End).
     * Requiring the ongoing flag plus a call shape or the word Live keeps ordinary Gemini replies out.
     */
    fun isLiveNotification(packageName: String, flags: Int, category: String?, template: String?,
                           title: String?, text: String?, actionCount: Int): Boolean {
        if (packageName !in PACKAGES) return false
        if (flags and Notification.FLAG_ONGOING_EVENT == 0) return false
        val words = "${title.orEmpty()} ${text.orEmpty()}".lowercase()
        val callShaped = category == Notification.CATEGORY_CALL || template?.endsWith("\$CallStyle") == true
        val saysLive = LIVE_WORDS.any { it in words }
        if (packageName == GOOGLE_PACKAGE) {
            // The Google app also posts ongoing notifications for other features (e.g. sound search).
            val saysGemini = GEMINI_WORDS.any { it in words }
            return actionCount > 0 && (saysLive || callShaped && saysGemini)
        }
        return actionCount > 0 && (callShaped || saysLive)
    }

    data class Provider(val packageName: String, val className: String, val label: String)

    /** Gemini's own widgets first, then a Gemini-labelled widget from the Google app; Live widgets ahead of others. */
    fun geminiProviders(all: List<Provider>): List<Provider> = all.filter { p ->
        p.packageName == GEMINI_PACKAGE || p.packageName == GOOGLE_PACKAGE &&
            GEMINI_WORDS.any { it in p.label.lowercase() || it in p.className.lowercase() }
    }.sortedWith(compareBy<Provider>({ if (it.packageName == GEMINI_PACKAGE) 0 else 1 },
        { if (LIVE_WORDS.any { w -> w in it.label.lowercase() }) 0 else 1 }, { it.label }))

    enum class ControlKind { PAUSE, RESUME, END, OTHER }

    /** Maps a notification action title to a control the car screen can show with a fixed icon. */
    fun controlKind(title: String): ControlKind {
        val t = title.lowercase().trim()
        return when {
            listOf("end", "hang up", "stop", "إنهاء", "انهاء", "إيقاف", "ايقاف").any { t.startsWith(it) } -> ControlKind.END
            listOf("resume", "unmute", "continue", "استئناف", "متابعة").any { t.startsWith(it) } -> ControlKind.RESUME
            listOf("hold", "pause", "mute", "إيقاف مؤقت", "تعليق", "كتم").any { t.startsWith(it) } -> ControlKind.PAUSE
            else -> ControlKind.OTHER
        }
    }

    /** Dim the phone only for a new Live session while the car desktop is running and the user wants it. */
    fun shouldDim(wasActive: Boolean, nowActive: Boolean, carRunning: Boolean, enabled: Boolean): Boolean =
        !wasActive && nowActive && carRunning && enabled
}
