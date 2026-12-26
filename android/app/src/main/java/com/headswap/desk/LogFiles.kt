package com.headswap.desk

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The log files in one folder: their names, their order, and which of them stay. */
internal object LogFiles {
    private const val KEEP = 10
    private const val KEEP_BYTES = 40L * 1024 * 1024
    private val prefixes = listOf("${AppLog.TAG}-", "HeadSwapDesk-", "headswap-")

    fun name(at: Date): String = "${AppLog.TAG}-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(at)}.log"

    /** Newest first, by the timestamp after any of the prefixes, so an update keeps the latest sessions first. */
    fun list(dir: File): List<File> = dir.listFiles { f ->
        f.isFile && f.name.endsWith(".log") && prefixes.any(f.name::startsWith)
    }?.sortedWith(compareByDescending<File> { it.name.substringAfter('-') }.thenBy { it.name }) ?: emptyList()

    /**
     * Every start of the app opens a new file. The newest ones stay, enough for a report about an earlier drive; the
     * rest is deleted. [current] and the one before it always stay. Returns how many are gone.
     */
    fun prune(dir: File, current: File?, keep: Int = KEEP, keepBytes: Long = KEEP_BYTES): Int {
        var bytes = 0L
        return list(dir).filter { it != current }.filterIndexed { index, file ->
            bytes += file.length()
            index > 0 && (index >= keep || bytes > keepBytes)
        }.count(File::delete)
    }
}
