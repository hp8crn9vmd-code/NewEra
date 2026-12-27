package com.headswap.desk

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Why the process died. A Java crash is written to the log by the handler before it goes to the system handler.
 * A native crash, ANR or memory kill cannot be intercepted: on the next start (SDK 30+) we read
 * ApplicationExitInfo and write to the new log all deaths not seen yet.
 */
object CrashLog {
    private const val PREFS = "crashlog"
    private const val KEY_SEEN = "exit_seen_ts"
    private const val TRACE_MAX = 64 * 1024
    private const val STRINGS_MAX = 120

    @Volatile private var installed = false

    fun install() {
        if (installed) return
        installed = true
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                AppLog.e("CRASH !!!!!! uncaught exception in thread '${t.name}'", e)
                AppLog.detail(sw.toString().prependIndent("    "))
                AppLog.flush()
            } catch (_: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }
    }

    /** Asks Android and reads traces of up to 64 KB, so never on the main thread. */
    fun reportPastExits(ctx: Context) {
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return
        val connections = com.headswap.desk.diag.ConnectionLog(ctx)
        val connectedSince = connections.openSince
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = prefs.getLong(KEY_SEEN, 0L)
        val list = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 10)
            .filter { it.timestamp > seen }
            .sortedBy { it.timestamp }
        if (list.isEmpty()) return
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        for (x in list) {
            val bad = x.reason in setOf(
                ApplicationExitInfo.REASON_CRASH,
                ApplicationExitInfo.REASON_CRASH_NATIVE,
                ApplicationExitInfo.REASON_ANR,
                ApplicationExitInfo.REASON_LOW_MEMORY,
                ApplicationExitInfo.REASON_SIGNALED,
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
            )
            val line = "EXIT past exit ${fmt.format(Date(x.timestamp))}: ${reasonName(x.reason)} " +
                "status=${x.status} pid=${x.pid} process=${x.processName} importance=${x.importance} " +
                "pss=${x.pss / 1024} MB rss=${x.rss / 1024} MB description=${x.description}"
            if (bad) AppLog.e("$line !!!!!!") else AppLog.i(line)
            if (x.reason == ApplicationExitInfo.REASON_ANR || x.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                dumpTrace(x)
            }
        }
        prefs.edit().putLong(KEY_SEEN, list.last().timestamp).apply()
        list.lastOrNull { it.processName == ctx.packageName }?.takeIf { connectedSince in 1..it.timestamp }
            ?.let { connections.died(connectedSince, it.timestamp, it.reason) }
    }

    /**
     * ANR - a text dump of the threads; a native crash - a tombstone in protobuf (SDK 31+), from which the printable
     * strings are taken.
     */
    private fun dumpTrace(x: ApplicationExitInfo) {
        val bytes = try {
            x.traceInputStream?.use { s ->
                val buf = ByteArray(TRACE_MAX)
                var n = 0
                while (n < buf.size) {
                    val r = s.read(buf, n, buf.size - n)
                    if (r < 0) break
                    n += r
                }
                buf.copyOf(n)
            }
        } catch (e: Exception) {
            AppLog.e("EXIT trace could not be read", e)
            null
        } ?: run {
            AppLog.i("EXIT no trace")
            return
        }
        val text = if (x.reason == ApplicationExitInfo.REASON_ANR) {
            String(bytes, Charsets.UTF_8)
        } else {
            printableStrings(bytes).take(STRINGS_MAX).joinToString("\n")
        }
        AppLog.i("EXIT trace (${bytes.size} B${if (bytes.size >= TRACE_MAX) ", truncated" else ""}):")
        AppLog.detail(text.prependIndent("    "))
    }

    private fun printableStrings(b: ByteArray): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (v in b) {
            val c = v.toInt() and 0xFF
            if (c in 0x20..0x7E) {
                cur.append(c.toChar())
            } else {
                if (cur.length >= 6) out.add(cur.toString())
                cur.setLength(0)
            }
        }
        if (cur.length >= 6) out.add(cur.toString())
        return out
    }

    private fun reasonName(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "CRASH (Java)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        else -> "reason=$r"
    }
}
