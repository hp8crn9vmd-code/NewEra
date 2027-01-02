package com.headswap.desk.dex

import com.headswap.desk.dex.PairingPage.Need
import com.headswap.desk.dex.PairingPage.Step
import com.headswap.desk.dex.PairingPage.Touch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pages as Android 13, 15 and 17 build them: which element holds which, what can be tapped, what the names are. */
class PairingPageTest {
    private val english = PageLabels.of { null }

    private class Page {
        val nodes = mutableListOf<PageNode>()
        fun add(node: PageNode): Int { nodes += node; return nodes.lastIndex }
        val root = add(PageNode(-1))
        val list by lazy { add(PageNode(root, scrollable = true, id = "com.android.settings:id/recycler_view")) }
        fun row(title: String): Int = add(PageNode(list, clickable = true)).also { add(PageNode(it, title, "android:id/title")) }
        /** A row that opens a page, with a switch of its own at the end. */
        fun rowWithSwitch(title: String, on: Boolean): Pair<Int, Int> {
            val row = row(title)
            val frame = add(PageNode(row, id = "android:id/widget_frame"))
            return row to add(PageNode(frame, id = "com.android.settings:id/switchWidget", clickable = true, checkable = true, checked = on))
        }
        fun mainSwitch(title: String, on: Boolean): Int {
            val bar = add(PageNode(root, clickable = true, id = "com.android.settings:id/main_switch_bar"))
            add(PageNode(bar, title, "com.android.settings:id/switch_text"))
            add(PageNode(bar, id = "android:id/switch_widget", checkable = true, checked = on))
            return bar
        }
    }

    private fun page(build: Page.() -> Unit) = Page().apply(build).nodes.toList()
    private fun next(nodes: List<PageNode>, need: Need = Need.CODE, debugging: Boolean? = false, labels: PageLabels = english) =
        PairingPage.next(nodes, labels, need, debugging)

    private fun developerOptions(on: Boolean, title: String = "Wireless debugging") = page {
        add(PageNode(root, description = "Developer options"))
        rowWithSwitch("USB debugging", true)
        rowWithSwitch(title, on)
    }

    @Test fun nothingIsTouchedWithoutAnActivation() {
        assertEquals(Step.Wait, next(developerOptions(false), Need.NOTHING))
        assertEquals(Step.Wait, next(window("482913", "192.168.1.7:37123"), Need.NOTHING))
        assertEquals(Step.Wait, next(emptyList()))
    }

    @Test fun inDeveloperOptionsTheSwitchComesFirstAndThenTheRow() {
        val off = developerOptions(false)
        val switch = off.indexOfLast { it.checkable }
        assertEquals(Step.Tap(switch, Touch.SWITCH), next(off))
        val on = developerOptions(true)
        val row = on[on.indexOfFirst { it.text == "Wireless debugging" }].parent
        assertEquals(Step.Tap(row, Touch.OPEN_DEBUGGING), next(on, debugging = true))
    }

    /** Android 17: a page that opens after the switch would cover the question about the network. */
    @Test fun onAndroid17ThePageComesBeforeTheSwitch() {
        fun next17(nodes: List<PageNode>, on: Boolean, need: Need = Need.CODE) = PairingPage.next(nodes, english, need, on, pageFirst = true)
        val off = developerOptions(false)
        val row = off[off.indexOfFirst { it.text == "Wireless debugging" }].parent
        assertEquals(Step.Tap(row, Touch.OPEN_DEBUGGING), next17(off, false))
        assertEquals(Touch.SWITCH, (next17(debuggingPage(false), false) as Step.Tap).touch)
        assertEquals(Touch.PAIR, (next17(debuggingPage(true), true) as Step.Tap).touch)
        // A saved pairing needs no page at all.
        assertEquals(Touch.SWITCH, (next17(off, false, Need.DEBUGGING) as Step.Tap).touch)
    }

    @Test fun aSwitchThatOnlySaysOffIsFoundByTheTitleOfItsPage() {
        fun page(on: Boolean, title: String = "Wireless debugging") = page { add(PageNode(root, title)); mainSwitch(if (on) "On" else "Off", on); if (on) row("Pair device with pairing code") }
        assertEquals(Touch.SWITCH, (next(page(false)) as Step.Tap).touch)
        assertEquals(Touch.PAIR, (next(page(true), debugging = true) as Step.Tap).touch)
        assertEquals(Step.Wait, next(page(false, title = "Bluetooth")))
        assertEquals(Step.Wait, next(page { add(PageNode(root, "Wireless debugging")); mainSwitch("Off", false); mainSwitch("Off", false) }))
    }

    @Test fun aSavedPairingNeedsTheSwitchOnly() {
        assertTrue(next(developerOptions(false), Need.DEBUGGING) is Step.Tap)
        assertEquals(Step.Wait, next(developerOptions(true), Need.DEBUGGING, debugging = true))
        assertEquals(Step.Wait, next(debuggingPage(true), Need.DEBUGGING, debugging = true))
    }

    /** Where the phone does not report its switch, the one on the page counts. */
    @Test fun anUnknownStateIsReadFromThePage() {
        assertEquals(Touch.SWITCH, (next(developerOptions(false), debugging = null) as Step.Tap).touch)
        assertEquals(Touch.OPEN_DEBUGGING, (next(developerOptions(true), debugging = null) as Step.Tap).touch)
        assertEquals(Touch.SWITCH, (next(debuggingPage(false), debugging = null) as Step.Tap).touch)
        assertEquals(Touch.PAIR, (next(debuggingPage(true), debugging = null) as Step.Tap).touch)
    }

    /** "USB debugging" stands above and has a switch too. */
    @Test fun noOtherSwitchIsTouched() {
        val nodes = developerOptions(false)
        val usb = nodes.indexOfFirst { it.checkable }
        assertFalse(nodes[usb].parent == nodes[(next(nodes) as Step.Tap).node].parent)
        val without = page { add(PageNode(root, "Developer options")); rowWithSwitch("USB debugging", false) }
        assertEquals(Step.Tap(without.indexOfFirst(PageNode::scrollable), Touch.SCROLL), next(without))
    }

    /** The frame around the list only folds the title when it is scrolled. */
    @Test fun theListIsScrolledAndNotTheFrameAroundIt() {
        val nodes = page {
            val frame = add(PageNode(root, scrollable = true))
            add(PageNode(frame, "Developer options"))
            val rows = add(PageNode(frame, scrollable = true, id = "com.android.settings:id/recycler_view"))
            add(PageNode(rows, "Force desktop mode"))
        }
        assertEquals(Step.Tap(nodes.indexOfLast(PageNode::scrollable), Touch.SCROLL), next(nodes))
    }

    /** Android 14 once opened this page at its very end, and the reader looked further down until it gave up. */
    @Test fun aRowAboveIsFoundAsWellAsARowBelow() {
        fun looks(start: Int, row: Int, pages: Int = 10, past: (Int) -> Boolean = { false }): Int {
            val search = RowSearch(); val pace = PairingPace(); var at = start; var now = 0L
            pace.begin("one", now)
            for (look in 0..100) {
                if (at == row) return look
                now += 700
                if (!pace.mayTap(Touch.SCROLL, now)) return -1
                search.look(past(at)) { back -> val to = if (back) at - 1 else at + 1; (to in 0 until pages).also { if (it) at = to } }
            }
            return -1
        }
        assertEquals(0, looks(start = 2, row = 2))
        assertEquals(2, looks(start = 0, row = 2))
        assertEquals(7, looks(start = 9, row = 2))
        assertEquals("first to the end, then back", 14, looks(start = 4, row = 0))
        assertEquals("a row that does not exist ends the search", -1, looks(start = 9, row = 99))
        assertEquals("rows that stand below it turn the search back at once", 4, looks(start = 4, row = 0) { it > 0 })
        assertEquals("a page with no known row is left on the way down", 5, looks(start = 3, row = 0) { it > 3 })
        assertEquals("another order of the rows than Android's", 13, looks(start = 4, row = 9) { it == 4 })
        assertEquals(-1, looks(start = 4, row = 99) { it > 0 })
    }

    /** Seen on a slow Android 15: the page was read again before the scroll had arrived, and the next one jumped over the row. */
    @Test fun aSlowPageIsNotScrolledBeforeItHasArrived() {
        /** The page shows where it stands only every [shows] milliseconds. Says at which scroll the row was seen. */
        fun scrolls(shows: Long, row: Int, pages: Int = 9): Int? {
            val search = RowSearch(); val rest = PageRest(); val pace = PairingPace()
            var at = 4; var shown = at; var now = 0L; var scrolls = 0
            pace.begin("one", now)
            while (now < 120_000) {
                now += 100
                if (now % shows == 0L) shown = at
                if (now % 500 != 0L) continue
                if (shown == row) return scrolls
                if (!rest.ready(listOf("page $shown"), now)) continue
                if (!pace.mayTap(Touch.SCROLL, now)) { if (pace.helpless(now)) return null else continue }
                search.look(past = shown > row) { back -> val to = if (back) at - 1 else at + 1; (to in 0 until pages).also { if (it) at = to } }
                scrolls++; rest.scrolled(now)
            }
            return null
        }
        for (shows in listOf(100L, 700L, 1_500L, 2_200L, 2_900L)) for (row in 0 until 9)
            assertEquals("a page that shows itself every $shows ms, row $row", kotlin.math.abs(4 - row), scrolls(shows, row))
        assertEquals("a row that does not exist still ends the search", null, scrolls(1_500, 99))
    }

    @Test fun aPageThatNeverStandsStillIsScrolledAllTheSame() {
        val rest = PageRest(); var ready = 0L
        for (now in 0L..10_000L step 100) if (rest.ready(listOf("$now"), now)) { ready = now; break }
        assertEquals(PageRest.ARRIVES_MS, ready)
    }

    /** Android opened the page below the row: a title of a later part is there, and the row is not. */
    @Test fun rowsThatStandBelowAreKnownInTheLanguageOfThePhone() {
        fun at(vararg rows: String, labels: PageLabels = english) = PairingPage.past(page { rows.forEach { row(it) } }, labels)
        assertTrue(at("Wi-Fi scan throttling", "Networking"))
        assertFalse(at("Memory", "Bug report", "USB debugging", "Revoke USB debugging authorizations"))
        val german = PageLabels.of { mapOf("debug_networking_category" to "Netzwerk", "enable_adb_wireless" to "Debugging über WLAN")[it] }
        assertTrue(at("Netzwerk", labels = german))
        assertFalse(at("USB-Debugging", "Debugging über WLAN", labels = german))
    }

    @Test fun otherPagesAreLeftAlone() {
        assertEquals(Step.Wait, next(page { row("Network & internet"); row("Connected devices") }))
        assertEquals(Step.Wait, next(page { add(PageNode(root, "Apps")); rowWithSwitch("NewEra", false) }))
    }

    private fun debuggingPage(on: Boolean) = page {
        add(PageNode(root, "Wireless debugging"))
        mainSwitch("Use wireless debugging", on)
        if (on) {
            row("Device name"); row("IP address & Port")
            add(PageNode(list, "192.168.1.7:41235", "android:id/summary"))
            row("Pair device with QR code"); row("Pair device with pairing code")
            row("123456") // A computer that somebody has named like a code.
        }
    }

    @Test fun onTheDebuggingPageTheWindowWithTheCodeIsOpened() {
        val off = debuggingPage(false)
        assertEquals(Step.Tap(off.indexOfFirst { it.id?.endsWith("main_switch_bar") == true }, Touch.SWITCH), next(off))
        val on = debuggingPage(true)
        assertEquals(Step.Tap(on[on.indexOfFirst { it.text == "Pair device with pairing code" }].parent, Touch.PAIR), next(on, debugging = true))
    }

    /** Android 17 says "Unavailable (Not allowed)" there and keeps its switch on. */
    @Test fun aNetworkThatIsNotAllowedIsAskedAboutAgain() {
        val shut = debuggingPage(true).map { if (it.text == "Pair device with pairing code") it.copy(enabled = false) else it }
        assertEquals(Step.Tap(shut.indexOfFirst { it.id?.endsWith("main_switch_bar") == true }, Touch.ASK_AGAIN), next(shut, debugging = true))
        assertEquals(Step.Wait, next(shut, Need.DEBUGGING, debugging = true))
        assertEquals(Step.Wait, next(page { add(PageNode(row("x"), "Pair device with pairing code", enabled = false)) }, debugging = true))
    }

    private fun window(code: String, address: String, ids: Boolean = true) = page {
        add(PageNode(root, "Pair with device", "com.android.settings:id/alertTitle"))
        add(PageNode(root, "Wi‑Fi pairing code", if (ids) "com.android.settings:id/pairing_code_label" else null))
        add(PageNode(root, code, if (ids) "com.android.settings:id/pairing_code" else null))
        add(PageNode(root, "IP address & Port"))
        add(PageNode(root, address, if (ids) "com.android.settings:id/ip_addr" else null))
        add(PageNode(root, "Cancel", "android:id/button2", clickable = true))
    }

    @Test fun theCodeAndItsPortAreRead() {
        assertEquals(Step.Code("482913", 37123), next(window("482913", "192.168.1.7:37123"), debugging = true))
        assertEquals(Step.Code("482913", 37123), next(window("482 913", "[fe80::1c2:3ff]:37123"), debugging = true))
        assertEquals(Step.Code("004213", 40001), next(window("٠٠٤٢١٣", "\u200E192.168.1.7:40001"), debugging = true))
        // Without a readable address the code still helps: the port is then looked for on the network.
        assertEquals(Step.Code("482913", null), next(window("482913", "…"), debugging = true))
    }

    @Test fun renamedLinesAreFoundByWhatStandsInThem() {
        assertEquals(Step.Code("482913", 37123), next(window("482913", "192.168.1.7:37123", ids = false), debugging = true))
        assertEquals(Step.Wait, next(window("482913", "no address", ids = false), debugging = true))
        val twice = window("482913", "192.168.1.7:37123", ids = false) + PageNode(0, "111111")
        assertEquals(Step.Wait, next(twice, debugging = true))
    }

    @Test fun aRefusedCodeClosesItsMessage() {
        val message = page {
            add(PageNode(root, "Pairing unsuccessful", "com.android.settings:id/alertTitle"))
            add(PageNode(root, "Make sure the device is connected to the same network."))
            add(PageNode(root, "OK", "android:id/button1", clickable = true))
        }
        assertEquals(Step.Tap(message.lastIndex, Touch.CLOSE_FAILURE), next(message, debugging = true))
        assertEquals(Step.Wait, next(message, Need.DEBUGGING, debugging = true))
    }

    @Test fun theScreenLockBelongsToThePerson() {
        val lock = page { add(PageNode(root, "Confirm your PIN")); row("Build number"); add(PageNode(root, password = true)) }
        for (need in Need.entries) assertEquals(Step.Wait, next(lock, need))
    }

    @Test fun theBuildNumberIsTheOnlyRowThatIsTappedInAboutPhone() {
        val about = page { row("Device name"); row("Build number") }
        assertEquals(Step.Tap(about[about.indexOfFirst { it.text == "Build number" }].parent, Touch.BUILD_NUMBER), next(about, Need.BUILD_NUMBER))
        assertEquals(Step.Wait, next(page { row("Software information") }, Need.BUILD_NUMBER))
        assertEquals(Step.Wait, next(about, Need.CODE))
    }

    @Test fun thePhoneNamesItsRowsInItsOwnLanguage() {
        val german = PageLabels.of { mapOf("enable_adb_wireless" to "Debugging über WLAN", "adb_pair_method_code_title" to "Gerät über einen\u00A0Kopplungscode koppeln")[it] }
        assertTrue(next(developerOptions(false, "Debugging über WLAN"), labels = german) is Step.Tap)
        assertEquals(Touch.PAIR, (next(page { row("Gerät über einen Kopplungscode koppeln") }, debugging = true, labels = german) as Step.Tap).touch)
        assertEquals(Touch.SWITCH, (next(developerOptions(false, "تصحيح الأخطاء اللاسلكي")) as Step.Tap).touch)
        assertEquals(Touch.PAIR, (next(page { row("إقران الجهاز باستخدام رمز الإقران") }, debugging = true) as Step.Tap).touch)
    }

    @Test fun onlySixDigitsAreACodeAndOnlyAnAddressHasAPort() {
        assertEquals("482913", PairingPage.digits("482913"))
        for (no in listOf(null, "", "48291", "4829134", "48291a", "four22")) assertNull(PairingPage.digits(no))
        assertEquals(37123, PairingPage.port("10.0.2.15:37123"))
        for (no in listOf(null, "", "37123", "12:30", "10.0.2.15", "10.0.2.15:80", "10.0.2.15:99999")) assertNull(PairingPage.port(no))
    }
}

class PairingPaceTest {
    private fun pace() = PairingPace().apply { begin("a", 0) }

    @Test fun everyTouchHasAPauseAndAnEnd() {
        val pace = pace()
        assertTrue(pace.mayTap(Touch.SWITCH, 100))
        assertFalse(pace.mayTap(Touch.SWITCH, 5_000)) // Android may be asking about the network.
        assertTrue(pace.mayTap(Touch.PAIR, 5_000))
        assertTrue(pace.mayTap(Touch.SWITCH, 8_200))
        assertTrue(pace.mayTap(Touch.SWITCH, 16_300))
        assertFalse(pace.helpless(16_400))
        assertFalse(pace.mayTap(Touch.SWITCH, 24_400))
        assertTrue(pace.helpless(24_400))
    }

    /** Android's window took 20 seconds on a busy phone. The reader read it, and nobody should have been asked for the digits. */
    @Test fun aSlowPhoneGetsTheWholeTimeForEveryStage() {
        val pace = pace()
        assertTrue(pace.mayTap(Touch.PAIR, 5_000))
        pace.moved(19_000)
        assertFalse(pace.helpless(19_000 + PairingPace.PATIENCE_MS))
        assertTrue(pace.helpless(19_001 + PairingPace.PATIENCE_MS))
    }

    @Test fun nothingOpensOverTheQuestionAboutTheNetwork() {
        val pace = pace()
        assertTrue(pace.mayTap(Touch.SWITCH, 1_000))
        for (touch in listOf(Touch.OPEN_DEBUGGING, Touch.PAIR)) {
            assertFalse(pace.mayTap(touch, 1_600))
            assertTrue(pace.mayTap(touch, 1_000 + PairingPace.QUESTION_MS))
        }
    }

    @Test fun onlyARowThatStaysOffLeadsToTheQuestionAgain() {
        val pace = pace()
        fun off(from: Long, to: Long) = (from..to step 500).map { pace.mayTap(Touch.ASK_AGAIN, it) }
        assertFalse(off(20_000, 22_000).any { it }) // The port of Android opens a moment after "Allow".
        assertFalse(off(40_000, 45_500).any { it })
        assertTrue(pace.mayTap(Touch.ASK_AGAIN, 46_000))
        assertTrue(off(60_000, 66_000).last())
        assertFalse(off(80_000, 90_000).any { it })
        assertTrue(pace.helpless(90_000))
    }

    /** The switch went off and on again: the person needs time for the new question as well. */
    @Test fun theNextQuestionGetsItsWholeTime() {
        val pace = pace()
        for (at in 20_000L..25_500 step 500) assertFalse(pace.mayTap(Touch.ASK_AGAIN, at))
        assertTrue(pace.mayTap(Touch.ASK_AGAIN, 26_000))
        assertTrue(pace.mayTap(Touch.SWITCH, 26_500))
        for (at in 27_000L..32_500 step 500) assertFalse("$at", pace.mayTap(Touch.ASK_AGAIN, at))
        assertTrue(pace.mayTap(Touch.ASK_AGAIN, 33_000))
    }

    @Test fun aRefusedCodeIsNotEnteredWithoutEnd() {
        val pace = pace()
        val code = Step.Code("482913", 37123)
        assertTrue(pace.mayEnter(code, 1)); assertTrue(pace.mayEnter(code, 2)); assertFalse(pace.mayEnter(code, 3))
        for (port in 1..3) assertTrue(pace.mayEnter(Step.Code("111111", 40_000 + port), 4))
        assertFalse(pace.mayEnter(Step.Code("222222", 41_000), 5))
        assertTrue(pace.helpless(6))
    }

    @Test fun withoutAStepThePersonIsAsked() {
        val pace = pace()
        assertFalse(pace.helpless(PairingPace.PATIENCE_MS))
        assertTrue(pace.helpless(PairingPace.PATIENCE_MS + 1))
        assertTrue(pace.mayTap(Touch.OPEN_DEBUGGING, 60_000))
        assertFalse(pace.helpless(60_001))
    }

    @Test fun theNextActivationBeginsAnewAndTheSameOneDoesNot() {
        val pace = pace()
        repeat(3) { pace.mayTap(Touch.SWITCH, it * 9_000L) }
        assertFalse(pace.mayTap(Touch.SWITCH, 30_000))
        pace.begin("a", 40_000)
        assertFalse(pace.mayTap(Touch.SWITCH, 40_000))
        pace.begin("b", 40_001)
        assertTrue(pace.mayTap(Touch.SWITCH, 40_001))
    }
}

class AccessibilityServiceListTest {
    private val ours = "com.newera.app/com.headswap.desk.dex.PairingCodeReader"
    private val other = "com.other/.Reader"

    @Test fun theServicesOfOtherAppsStay() {
        assertEquals(ours, AccessibilityServiceList.with(null, ours))
        assertEquals("$other:$ours", AccessibilityServiceList.with(other, ours))
        assertEquals("$other:$ours", AccessibilityServiceList.with("$other:$ours", ours))
        assertEquals(other, AccessibilityServiceList.without("$other:$ours", ours))
        assertEquals("", AccessibilityServiceList.without(ours, ours))
        assertEquals("", AccessibilityServiceList.without(null, ours))
        assertEquals("$other:odd", AccessibilityServiceList.without("$other:odd:$ours", ours))
    }

    /** Android writes a name inside the app's own package without repeating the package. */
    @Test fun bothFormsOfANameAreTheSame() {
        assertEquals("com.app/.A", AccessibilityServiceList.with("com.app/.A", "com.app/com.app.A"))
        assertEquals("", AccessibilityServiceList.without("com.app/.A", "com.app/com.app.A"))
    }
}
