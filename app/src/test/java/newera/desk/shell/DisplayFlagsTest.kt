package newera.desk.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayFlagsTest {
    @Test fun richestFirstAndUntrustedLast() {
        val flags = ShellService.candidateFlags(34)
        assertEquals(3, flags.size)
        assertTrue(flags[0] and (1 shl 10) != 0)   // trusted
        assertTrue(flags[0] and (1 shl 14) != 0)   // own focus on Android 14
        assertEquals(0, flags[2] and (1 shl 10))
        flags.forEach { assertEquals(0, it and (1 shl 9)) } // never system decorations
    }

    @Test fun olderReleasesSkipNewFlags() {
        val flags = ShellService.candidateFlags(29)
        assertEquals(0, flags[0] and (1 shl 11))
        assertEquals(0, flags[0] and (1 shl 14))
    }
}
