package com.headswap.desk

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Logging to three places: logcat (tag NewEra), the file NewEra-<timestamp>.log in getExternalFilesDir(null) and a ring
 * of recent lines for the screen. Details (hexdump) go only to logcat and the file.
 */
object AppLog {
    const val TAG = "NewEra"
    private const val RING = 200
    /** The process can live for days: the log goes on in a new file, so that old ones can be deleted. */
    private const val FILE_LIMIT = 8L * 1024 * 1024

    private val ring = ArrayDeque<String>()
    private val tsFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private var out: AsyncLogWriter? = null
    @Volatile var file: File? = null
        private set

    @Synchronized
    fun init(ctx: Context) {
        if (out != null) return
        val dir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        dir.mkdirs()
        open(dir)?.let { first ->
            out = AsyncLogWriter(first, fileLimitBytes = FILE_LIMIT, nextFile = {
                open(dir)?.also {
                    i(about(), ui = false)
                    LogFiles.prune(dir, file)
                }
            }) { Log.e(TAG, "cannot write the log file", it) }
        }
        i("log: ${file?.absolutePath}")
        i(about())
        CrashLog.install()
        Housekeeping.start(ctx.applicationContext ?: ctx, dir, file)
    }

    private fun about() = "$TAG ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE}), " +
        "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}"

    @Synchronized
    private fun open(dir: File): FileOutputStream? {
        val f = File(dir, LogFiles.name(Date()))
        return try {
            FileOutputStream(f, true).also { file = f }
        } catch (e: Exception) {
            Log.e(TAG, "cannot open log file $f", e)
            null
        }
    }

    /** A line for all sinks (the screen too, if ui=true). */
    @Synchronized
    fun i(line: String, ui: Boolean = true) {
        Log.i(TAG, line)
        write(line)
        if (ui) {
            ring.addLast(tsFmt.format(Date()) + " " + line)
            while (ring.size > RING) ring.removeFirst()
        }
    }

    /** Details: logcat and the file only. */
    @Synchronized
    fun detail(text: String) {
        for (l in text.split('\n')) Log.d(TAG, l)
        write(text)
    }

    @Synchronized
    fun e(line: String, t: Throwable? = null) {
        Log.e(TAG, line, t)
        val full = if (t != null) "$line: ${t.javaClass.simpleName}: ${t.message}" else line
        write("ERROR $full")
        ring.addLast(tsFmt.format(Date()) + " ERROR " + full)
        while (ring.size > RING) ring.removeFirst()
    }

    @Synchronized
    fun lastLines(): List<String> = ring.toList()

    /** Clear the on-screen lines (the log file is left alone). */
    @Synchronized
    fun clearRing() = ring.clear()

    private fun write(text: String) {
        out?.append(tsFmt.format(Date()) + " " + text)
    }

    /** Waits until everything logged so far is in the file. Does not hold up the threads that keep logging. */
    fun flush(timeoutMs: Long = 500): Boolean = synchronized(this) { out }?.flush(timeoutMs) ?: true

    /** Audio/unknown packets log headers only; known valid controls retain safe decoded metadata. */
    fun msg(dir: String, chan: Int, type: Int, len: Int, inner: ByteArray, ui: Boolean = true) =
        i(ProtocolLogPolicy.message(dir, chan, type, len, inner), ui)
}
