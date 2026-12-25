package com.headswap.desk.reserve

import android.os.Process
import java.util.concurrent.TimeUnit

/**
 * InMobi's own log lines for the local Ad diagnostics, so the phone shows in InMobi's words what
 * happened to the last request. Android lets an app read only its own process's log, so this needs
 * no permission and sees nothing from other apps. Every line goes through the same redaction as
 * other SDK hints (IDs, addresses, URLs and long numbers removed). Nothing is sent anywhere.
 */
internal object SdkLogTail {
    private const val MAX_LINES = 10
    /** `-v tag` lines look like `D/InMobi: message`; keep only lines whose tag names InMobi. */
    private val INMOBI_LINE = Regex("^[VDIWEF]/([^:]*[Ii]n[Mm]obi[^:]*):\\s?(.*)$")

    @Volatile var inMobi: List<String> = emptyList()
        private set

    fun clear() { inMobi = emptyList() }

    /** Blocks for a moment while logcat dumps, so it runs on its own thread. */
    fun captureInMobi() {
        Thread({
            inMobi = runCatching { read() }.getOrElse { listOf("Log unavailable · " + it.javaClass.simpleName) }
        }, "inmobi-log-tail").apply { isDaemon = true }.start()
    }

    private fun read(): List<String> {
        val process = ProcessBuilder("logcat", "-d", "-v", "tag", "-t", "600", "--pid=" + Process.myPid())
            .redirectErrorStream(true).start()
        try {
            val lines = process.inputStream.bufferedReader().useLines { select(it) }
            return lines.ifEmpty { listOf("No InMobi log lines in this app's log") }
        } finally {
            if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroy()
        }
    }

    /** Last InMobi lines, redacted, consecutive repeats collapsed. */
    internal fun select(lines: Sequence<String>): List<String> {
        val picked = ArrayDeque<String>()
        for (line in lines) {
            val match = INMOBI_LINE.find(line.trim()) ?: continue
            val text = AdIntegrity.diagnosticHint(match.groupValues[2]) ?: continue
            if (picked.lastOrNull() == text) continue
            picked.addLast(text)
            if (picked.size > MAX_LINES) picked.removeFirst()
        }
        return picked.toList()
    }
}
