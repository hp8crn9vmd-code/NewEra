package com.headswap.desk.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class NoticeRulesTest {
    private val own = "com.newera.app"
    private val now = 1_800_000_000_000L
    private val message = NoticeFacts("chat", title = "Sam", text = "Hello", importance = NoticeRules.HIGH, saidAt = now)
    private fun notice(key: String, text: String = "Hello", group: String = "", summary: Boolean = false, silent: Boolean = false, clearable: Boolean = true,
        time: Long = now, pkg: String = "chat") = Notice(key, pkg, "Chat", "Sam", text, time, group, summary, silent, clearable)

    @Test fun musicCallsAndNewEraItselfAreNotInTheList() {
        assertTrue(NoticeRules.shown(message, own))
        assertFalse(NoticeRules.shown(message.copy(pkg = own), own))
        assertFalse(NoticeRules.shown(message.copy(template = "android.app.Notification\$MediaStyle"), own))
        assertFalse(NoticeRules.shown(message.copy(category = "transport"), own))
        assertFalse(NoticeRules.shown(message.copy(category = "call"), own))
        assertFalse(NoticeRules.shown(message.copy(title = " ", text = ""), own))
    }

    @Test fun onlyWhatInterruptsOnThePhoneSlidesIn() {
        val now = notice("a")
        assertTrue(NoticeRules.peeks(null, now, message, this.now))
        assertFalse(NoticeRules.peeks(null, now, message.copy(importance = NoticeRules.DEFAULT), this.now))
        assertFalse("Do not disturb", NoticeRules.peeks(null, now, message.copy(interrupts = false), this.now))
        assertFalse(NoticeRules.peeks(null, now, message.copy(peekSuppressed = true), this.now))
        assertFalse(NoticeRules.peeks(null, now, message.copy(suspended = true), this.now))
        assertFalse("from two days ago", NoticeRules.peeks(null, now, message.copy(saidAt = this.now - 48 * 3_600_000L), this.now))
    }

    @Test fun anUpdateSlidesInOnlyWithSomethingNew() {
        val before = notice("a")
        assertFalse(NoticeRules.peeks(before, before.copy(time = now + 1), message, now))
        assertTrue(NoticeRules.peeks(before, before.copy(text = "And?"), message, now))
        assertFalse(NoticeRules.peeks(before, before.copy(text = "And?"), message.copy(flags = NoticeRules.ONLY_ALERT_ONCE), now))
    }

    @Test fun ofAGroupOnlyTheOneThatTheAppChoseSlidesIn() {
        val child = message.copy(grouped = true)
        val summary = child.copy(flags = NoticeRules.GROUP_SUMMARY)
        assertFalse(NoticeRules.peeks(null, notice("a"), child.copy(groupAlert = 1), now))
        assertTrue(NoticeRules.peeks(null, notice("a"), summary.copy(groupAlert = 1), now))
        assertTrue(NoticeRules.peeks(null, notice("a"), child.copy(groupAlert = 2), now))
        assertFalse(NoticeRules.peeks(null, notice("a"), summary.copy(groupAlert = 2), now))
    }

    @Test fun whoAndWhatOfEveryKind() {
        assertEquals("Sam" to "Hello", NoticeRules.compose("Chat", "Sam", "Hello", "Hello", "Sam", ""))
        assertEquals("Family" to "Sam: Hello", NoticeRules.compose("Chat", "Family: Sam", "Hello", "Hello", "Sam", "Family"))
        assertEquals("Chat" to "Backup finished", NoticeRules.compose("Chat", "Backup finished", "", null, null, null))
        assertEquals("Parcel" to "Arrives today", NoticeRules.compose("Post", "Parcel", "Arrives today", null, null, null))
        assertEquals("Chat" to "Hello", NoticeRules.compose("Chat", "", "Hello", null, null, null))
    }

    @Test fun silentOnesStandBelowAndASummaryStandsOnlyAlone() {
        val all = NoticeRules.sorted(listOf(notice("quiet", silent = true, time = now), notice("sum", group = "g", summary = true, time = now - 1),
            notice("two", group = "g", time = now - 3), notice("one", group = "g", time = now - 2), notice("lonely", group = "h", summary = true, time = now - 4)))
        assertEquals(listOf(listOf("one", "two"), listOf("lonely"), listOf("quiet")), NoticeRules.groups(all).map { group -> group.map { it.key } })
        assertEquals(4, NoticeRules.count(all))
    }

    /** What Android thinks is important says nothing to a driver. What came last does. */
    @Test fun theNewestStandsFirstAndWhatNeverEndsBelow() {
        val all = NoticeRules.sorted(listOf(notice("download", clearable = false, time = now), notice("old", time = now - 60_000),
            notice("quiet", silent = true, time = now), notice("new", time = now - 1_000)))
        assertEquals(listOf("new", "old", "download", "quiet"), all.map { it.key })
    }

    @Test fun agesAreShort() {
        fun ago(ms: Long) = NoticeRules.ago(now - ms, now, ZoneOffset.UTC)
        assertEquals("Now", ago(20_000))
        assertEquals("5 min", ago(5 * 60_000))
        assertEquals("06:00", ago(2 * 3_600_000)) // 1,800,000,000 is 08:00 UTC.
        assertEquals("13 Jan", ago(2 * 86_400_000L))
        assertEquals("", NoticeRules.ago(0, now))
    }

    @Test fun aCoveredCardTellsOnlyTheApp() {
        val covered = NoticeRules.covered(notice("a", "A secret").copy(replies = listOf("Yes")))
        assertEquals(listOf("Chat", "New message"), listOf(covered.who, covered.text))
        assertTrue(covered.replies.isEmpty())
        assertFalse(covered.toString().contains("secret") || covered.toString().contains("Sam"))
    }

    @Test fun theCardStaysAsLongAsItTakesToRead() {
        assertEquals(8_000L, NoticeRules.showMs("Hello"))
        assertEquals(10_000L, NoticeRules.showMs("x".repeat(80)))
        assertEquals(14_000L, NoticeRules.showMs("x".repeat(1_500)))
    }

    // ---------------------------------------------------------------- the pile

    @Test fun theNewestLiesOnTopAndUpAndDownLeadThroughThePile() {
        val a = notice("a", time = now - 3); val b = notice("b", time = now - 2); val c = notice("c", time = now - 1)
        val pile = NoticeStack()
        pile.open(listOf(a, b, c, notice("quiet", silent = true), notice("download", clearable = false)))
        assertEquals(listOf("c", "b", "a"), pile.items.map { it.key })
        assertFalse(pile.move(-1))
        assertTrue(pile.move(1)); assertTrue(pile.move(1)); assertFalse(pile.move(1))
        assertEquals("a", pile.now?.key)
    }

    @Test fun theCardInFrontStaysWhenTheOthersChange() {
        val a = notice("a", time = now - 3); val b = notice("b", time = now - 2)
        val pile = NoticeStack()
        pile.open(listOf(a, b)); pile.move(1)
        assertTrue(pile.update(listOf(a, b, notice("c"))))
        assertEquals("a", pile.now?.key)
        // It is gone: the next one takes its place.
        assertTrue(pile.update(listOf(b, notice("c"))))
        assertEquals("b", pile.now?.key)
        assertFalse(pile.update(emptyList()))
    }

    @Test fun theOneToAnswerIsTurnedUpWhereverItLies() {
        val pile = NoticeStack()
        pile.open(listOf(notice("a", time = now - 3), notice("b", time = now - 2)))
        assertTrue(pile.show("a"))
        assertEquals("a", pile.now?.key)
        assertFalse("Not in the pile", pile.show("quiet"))
        assertEquals("a", pile.now?.key)
    }

    @Test fun whatSlidInIsOnTopEvenIfThePileWouldNotHoldIt() {
        val running = notice("timer", clearable = false)
        val pile = NoticeStack()
        pile.open(listOf(notice("a"), running), running)
        assertEquals(listOf("timer", "a"), pile.items.map { it.key })
        assertTrue(pile.update(listOf(notice("a"), running.copy(text = "1 minute left"))))
        assertEquals("1 minute left", pile.now?.text)
    }
}
