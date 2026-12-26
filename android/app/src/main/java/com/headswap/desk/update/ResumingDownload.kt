package com.headswap.desk.update

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * Loads a file over a connection that may break: it goes on where it stopped and gives up only when nothing comes any
 * more. [open] answers from the offset asked for, or from the beginning if the server can't do that.
 */
internal class ResumingDownload(
    private val limit: Long,
    private val pause: (Long) -> Unit = Thread::sleep,
    private val cancelled: () -> Boolean = { false },
    private val open: (offset: Long, read: (start: Long, body: InputStream) -> Unit) -> Unit,
) {
    var interruptions = 0
        private set

    /** The SHA-256 of the whole file. */
    fun into(target: File, progress: (Long) -> Unit): String {
        val buffer = ByteArray(64 * 1024)
        var hash = MessageDigest.getInstance("SHA-256")
        var count = 0L
        var fruitless = 0
        while (true) {
            val before = count
            try {
                open(count) { start, body ->
                    if (start != count) {
                        if (start != 0L) throw IOException("The server answered from the wrong place.")
                        hash = MessageDigest.getInstance("SHA-256")
                        count = 0
                    }
                    java.io.FileOutputStream(target, count > 0).use { out ->
                        while (true) {
                            check(!cancelled()) { CANCELLED }
                            val size = body.read(buffer)
                            if (size < 0) break
                            check(count + size <= limit) { "The APK is larger than expected." }
                            out.write(buffer, 0, size)
                            hash.update(buffer, 0, size)
                            count += size
                            progress(count)
                        }
                    }
                }
                return hash.digest().joinToString("") { "%02x".format(it) }
            } catch (e: IOException) {
                check(!cancelled()) { CANCELLED }
                // Refused for good: asking again changes nothing.
                if (e is GitHubAnswer && e.status in 400..499) throw e
                fruitless = if (count > before) 0 else fruitless + 1
                if (fruitless >= WAITS_MS.size) throw e
                interruptions++
                // The file ends where the last whole piece was written.
                java.io.RandomAccessFile(target, "rw").use { it.setLength(count) }
                pause(WAITS_MS[fruitless])
            }
        }
    }

    companion object {
        const val CANCELLED = "Download cancelled."
        private val WAITS_MS = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000)
    }
}
