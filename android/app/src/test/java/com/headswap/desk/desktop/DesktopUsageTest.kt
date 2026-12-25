package com.headswap.desk.desktop

import org.junit.Assert.*
import org.junit.Test

class DesktopUsageTest {
    private var saved: String? = null
    private fun open() = DesktopUsage({ saved }, { saved = it })
    private val day = 24 * 60L
    private fun at(day: Int, hour: Int, minute: Int = 0) = (20_000L + day) * this.day + hour * 60 + minute
    private val apps = listOf("maps", "music", "podcasts", "radio", "phone")

    @Test fun offersWhatIsUsuallyOpenedAtThisTimeOfDay() {
        val usage = open()
        for (d in 0..4) {
            usage.opened("podcasts", at(d, 8))
            usage.opened("music", at(d, 18))
        }
        assertEquals("podcasts", usage.suggest(apps, emptyList(), emptyList(), 1, at(5, 8, 10)).single())
        assertEquals("music", open().suggest(apps, emptyList(), emptyList(), 1, at(6, 17, 30)).single())
    }

    @Test fun theLastAppComesFirstForAQuickWayBack() {
        val usage = open()
        repeat(9) { usage.opened("maps", at(it, 8)) }
        usage.opened("radio", at(9, 8))
        assertEquals(listOf("radio", "maps"), usage.suggest(apps, emptyList(), emptyList(), 3, at(9, 9)))
        // The next day habits count more than the last app.
        assertEquals(listOf("maps", "radio"), usage.suggest(apps, emptyList(), emptyList(), 3, at(10, 8)))
    }

    @Test fun switchingBackAndForthIsNotManyUses() {
        val usage = open()
        repeat(3) { usage.opened("music", at(it, 8)) }
        repeat(10) { usage.opened("radio", at(3, 8, it)); usage.opened("phone", at(3, 8, it)) }
        assertEquals(listOf("music"), usage.suggest(apps, listOf("phone"), emptyList(), 1, at(5, 8)))
    }

    @Test fun oldHabitsFade() {
        val usage = open()
        repeat(5) { usage.opened("radio", at(it, 8)) }
        repeat(3) { usage.opened("podcasts", at(90 + it, 8)) }
        assertEquals("podcasts", usage.suggest(apps, emptyList(), emptyList(), 1, at(94, 8)).single())
    }

    @Test fun offersOnlyInstalledAppsThatAreNotPinnedOrRejected() {
        val usage = open()
        for (app in listOf("removed", "maps", "music", "radio")) usage.opened(app, at(0, 8))
        usage.reject("radio")
        assertEquals(listOf("music"), open().suggest(apps, listOf("maps"), listOf("radio", "maps"), 3, at(0, 9)))
        usage.allow("radio")
        assertTrue("radio" in open().suggest(apps, listOf("maps"), emptyList(), 3, at(0, 9)))
        assertEquals(emptyList<String>(), usage.suggest(apps, emptyList(), apps, 0, at(0, 9)))
    }

    @Test fun startersFillTheDockBeforeAnythingIsLearned() {
        val usage = open()
        assertEquals(listOf("maps", "phone"), usage.suggest(apps, emptyList(), listOf("maps", "phone"), 3, at(0, 8)))
        usage.opened("music", at(0, 8))
        assertEquals(listOf("music", "maps", "phone"), usage.suggest(apps, emptyList(), listOf("maps", "phone"), 3, at(0, 9)))
    }

    @Test fun storageStaysSmallAndSurvivesDamage() {
        val usage = open()
        repeat(1_000) { usage.opened("app${it % 40}", at(it, 8)) }
        assertEquals(200, saved!!.lines().size)
        saved = "nonsense\n\n12x maps\n- radio\n" + at(0, 8) + " music"
        assertEquals(listOf("music"), open().suggest(apps, emptyList(), listOf("radio"), 3, at(0, 9)))
    }

    @Test fun anAppThatStaysKeepsItsPlace() {
        assertEquals(listOf("a", "d", "c"), DesktopUsage.keepPlaces(listOf("a", "b", "c"), listOf("d", "c", "a")))
        assertEquals(listOf("b", "x"), DesktopUsage.keepPlaces(listOf("a", "x", "b"), listOf("x", "b")))
        assertEquals(listOf("x"), DesktopUsage.keepPlaces(emptyList(), listOf("x")))
        assertEquals(emptyList<String>(), DesktopUsage.keepPlaces(listOf("a"), emptyList()))
    }
}
