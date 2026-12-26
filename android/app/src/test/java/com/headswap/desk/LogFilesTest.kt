package com.headswap.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Date

class LogFilesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun log(name: String, bytes: Int = 10): File = folder.newFile(name).apply { writeBytes(ByteArray(bytes)) }
    private fun day(n: Int) = "NewEra-202401%02d-120000.log".format(n)
    private fun names() = LogFiles.list(folder.root).map { it.name }

    @Test
    fun mixedPrefixesAreSortedBySessionTimeAfterAnUpdate() {
        val expected = listOf(
            "NewEra-20240102-180000.log",
            "HeadSwapDesk-20240102-140000.log",
            "headswap-20240102-100000.log",
            "HeadSwapDesk-20240101-230000.log",
        )
        (expected + listOf("other.log", "HeadSwapDesk-20240103-010000.zip")).forEach(::log)
        folder.newFolder("headswap-20240103-020000.log")
        assertEquals(expected, names())
    }

    @Test
    fun aNewLogIsTheNewestOfTheList() {
        log(day(1))
        val now = log(LogFiles.name(Date()))
        assertEquals(now, LogFiles.list(folder.root).first())
    }

    /** Before, every start of the app added a file and nothing ever took one away. */
    @Test
    fun aHundredStartsLeaveOnlyTheNewestLogs() {
        val dir = folder.root
        for (n in 1..28) for (minute in 0..3) {
            val current = log("NewEra-202402%02d-120%d00.log".format(n, minute))
            LogFiles.prune(dir, current, keep = 5, keepBytes = Long.MAX_VALUE)
        }
        assertEquals("the current one and five older ones", 6, names().size)
        assertEquals("NewEra-20240228-120300.log", names().first())
        assertEquals("NewEra-20240227-120200.log", names().last())
    }

    @Test
    fun theSizeLimitRemovesTheOldestFirst() {
        for (n in 1..5) log(day(n), bytes = 100)
        val current = log(day(6), bytes = 100_000)
        assertEquals(3, LogFiles.prune(folder.root, current, keep = 10, keepBytes = 250))
        assertEquals(listOf(day(6), day(5), day(4)), names())
    }

    @Test
    fun theLogOfThePreviousRunSurvivesEvenAloneOverTheLimit() {
        log(day(1), bytes = 100)
        log(day(2), bytes = 5_000)
        val current = log(day(3))
        assertEquals(1, LogFiles.prune(folder.root, current, keep = 10, keepBytes = 1_000))
        assertEquals("a crash is explained by the run before this one", listOf(day(3), day(2)), names())
    }

    @Test
    fun otherFilesOfTheFolderAreLeftAlone() {
        val foreign = listOf(log("notes.log"), log("NewEra-20240101-120000.zip"))
        for (n in 1..4) log(day(n))
        LogFiles.prune(folder.root, null, keep = 1, keepBytes = 0)
        assertEquals(listOf(day(4)), names())
        assertTrue(foreign.all(File::exists))
    }
}
