package com.headswap.desk

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit

/**
 * Writes the log file on its own thread, so slow storage never holds up video, audio or touch. The backlog is bounded:
 * when it is full the oldest lines are dropped, and the file says how many. A file is bounded too: after [fileLimitBytes]
 * the lines go on in the one that [nextFile] opens (called on the writer's thread, null = go on in this one).
 */
internal class AsyncLogWriter(private var output: OutputStream, private val limitBytes: Int = 256 * 1024,
                              private val fileLimitBytes: Long = Long.MAX_VALUE,
                              private val nextFile: () -> OutputStream? = { null },
                              private val onFailure: (IOException) -> Unit = {}) : AutoCloseable {
    private data class Entry(val sequence: Long, val bytes: ByteArray)
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN") // wait and notify
    private val lock = Object()
    private val pending = ArrayDeque<Entry>()
    private var bytes = 0
    private var submitted = 0L
    private var written = 0L
    private var dropped = 0L
    private var closing = false
    private var failed = false

    init {
        require(limitBytes > 0)
        Thread(::writeLoop, "newera-log-writer").apply { isDaemon = true }.start()
    }

    fun append(line: String) {
        val data = (line + "\n").toByteArray(Charsets.UTF_8)
        synchronized(lock) {
            if (closing || failed) return
            val sequence = ++submitted
            if (data.size > limitBytes) dropped++ else {
                while (bytes + data.size > limitBytes) {
                    bytes -= pending.removeFirst().bytes.size
                    dropped++
                }
                pending.addLast(Entry(sequence, data)); bytes += data.size
            }
            lock.notifyAll()
        }
    }

    /** Waits until the lines appended before this call are in the file; false = not within [timeoutMs], or it failed. */
    fun flush(timeoutMs: Long = 500): Boolean {
        val until = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs.coerceAtLeast(0))
        synchronized(lock) {
            val target = submitted
            while (!failed && written < target) {
                val left = until - System.nanoTime()
                if (left <= 0) return false
                try { TimeUnit.NANOSECONDS.timedWait(lock, left) }
                catch (_: InterruptedException) { Thread.currentThread().interrupt(); return false }
            }
            return !failed
        }
    }

    override fun close() = synchronized(lock) { closing = true; lock.notifyAll() }

    private fun writeLoop() {
        var fileBytes = 0L
        try {
            while (true) {
                val batch = ByteArrayOutputStream()
                val sequence = synchronized(lock) {
                    while (pending.isEmpty() && dropped == 0L && !closing) lock.wait()
                    if (pending.isEmpty() && dropped == 0L && closing) return
                    if (dropped > 0) {
                        batch.write("[NewEra log] dropped $dropped entries: storage is too slow\n".toByteArray())
                        dropped = 0
                    }
                    var last = written
                    while (pending.isNotEmpty() && batch.size() < BATCH_BYTES) {
                        val entry = pending.removeFirst(); bytes -= entry.bytes.size
                        batch.write(entry.bytes); last = entry.sequence
                    }
                    // A line larger than the whole backlog exists only as the "dropped" marker
                    if (pending.isEmpty()) submitted else last
                }
                output.write(batch.toByteArray()); output.flush()
                fileBytes += batch.size()
                if (fileBytes >= fileLimitBytes) {
                    fileBytes = 0
                    nextFile()?.let { runCatching(output::close); output = it }
                }
                synchronized(lock) { written = sequence; lock.notifyAll() }
            }
        } catch (error: IOException) {
            stopAccepting()
            onFailure(error)
        } catch (_: InterruptedException) {
            stopAccepting()
        } finally { runCatching(output::close) }
    }

    private fun stopAccepting() = synchronized(lock) { failed = true; pending.clear(); bytes = 0; lock.notifyAll() }

    private companion object {
        const val BATCH_BYTES = 32 * 1024
    }
}
