package com.headswap.desk.update

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

class ResumingDownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private val apk = ByteArray(300_000) { (it * 31).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private val asked = ArrayList<Long>()
    private val waits = ArrayList<Long>()

    /** Hands out [bytes] and breaks after [until] of them. */
    private fun breaking(bytes: ByteArray, until: Int): InputStream = object : InputStream() {
        private var at = 0
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (at >= until) { if (until >= bytes.size) return -1; throw IOException("Connection reset") }
            val n = minOf(len, until - at)
            bytes.copyInto(b, off, at, at + n)
            at += n
            return n
        }
    }

    private fun load(limit: Long = 1_000_000, cancelled: () -> Boolean = { false }, answer: (Long, (Long, InputStream) -> Unit) -> Unit): Pair<File, ResumingDownload> =
        folder.newFile() to ResumingDownload(limit, waits::add, cancelled) { offset, read -> asked += offset; answer(offset, read) }

    @Test fun goesOnWhereTheConnectionBroke() {
        val (file, load) = load { offset, read ->
            val rest = apk.copyOfRange(offset.toInt(), apk.size)
            read(offset, breaking(rest, if (asked.size < 4) 90_000 else rest.size))
        }
        assertEquals(sha, load.into(file) {})
        assertArrayEquals(apk, file.readBytes())
        assertEquals(listOf(0L, 90_000L, 180_000L, 270_000L), asked)
        assertEquals(3, load.interruptions)
    }

    @Test fun startsAgainWhenTheServerCannotGoOn() {
        val (file, load) = load { _, read -> read(0, breaking(apk, if (asked.size == 1) 200_000 else apk.size)) }
        assertEquals(sha, load.into(file) {})
        assertArrayEquals(apk, file.readBytes())
    }

    @Test fun givesUpWhenNothingComesAnyMore() {
        val (file, load) = load { _, _ -> throw IOException("unreachable") }
        assertThrows(IOException::class.java) { load.into(file) {} }
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 15_000L), waits)
    }

    @Test fun aRefusalIsNotAskedAgainButATroubledServerIs() {
        val (file, refused) = load { _, _ -> throw GitHubAnswer(404) }
        assertThrows(GitHubAnswer::class.java) { refused.into(file) {} }
        assertEquals(1, asked.size)
        asked.clear()
        val (second, troubled) = load { offset, read -> if (asked.size < 3) throw GitHubAnswer(503) else read(offset, breaking(apk, apk.size)) }
        assertEquals(sha, troubled.into(second) {})
        assertEquals(3, asked.size)
    }

    @Test fun cancelEndsItAtOnceAlsoWhileTheConnectionIsBroken() {
        var stop = false
        val (file, load) = load(cancelled = { stop }) { offset, read -> read(offset, breaking(apk, 90_000)) }
        val e = assertThrows(IllegalStateException::class.java) { load.into(file) { if (it >= 90_000) stop = true } }
        assertEquals(ResumingDownload.CANCELLED, e.message)
        assertEquals(1, asked.size)
        assertTrue(waits.isEmpty())
    }

    @Test fun neverLoadsMoreThanAllowed() {
        val (file, load) = load(limit = 100_000) { offset, read -> read(offset, breaking(apk, apk.size)) }
        assertThrows(IllegalStateException::class.java) { load.into(file) {} }
        assertTrue(file.length() <= 100_000)
    }

    @Test fun readsWhereAnAnswerBegins() {
        assertEquals(100, ComponentPackages.rangeStart("bytes 100-199/2000"))
        assertEquals(0, ComponentPackages.rangeStart("bytes 0-/*"))
        assertEquals(-1, ComponentPackages.rangeStart(null))
        assertEquals(-1, ComponentPackages.rangeStart("bytes */2000"))
    }
}
