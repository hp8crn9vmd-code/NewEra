package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.headswap.desk.dex.PageLabels
import com.headswap.desk.dex.PageNode
import com.headswap.desk.dex.PairingCodeReader
import com.headswap.desk.dex.PairingPage
import com.headswap.desk.dex.PairingPace
import com.headswap.desk.dex.RowSearch

/**
 * The reader of the pairing code on the real Developer options of this Android, opened at their beginning and at their end:
 * it has to find "Wireless debugging" from both. It looks and scrolls as in an activation, and taps nothing.
 * tools/qa/device_check.py makes the page available first.
 */
internal object PairingSearchProbe {
    private const val PAGE = "android.settings.APPLICATION_DEVELOPMENT_SETTINGS"

    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        try {
            val ui = test.uiAutomation
            fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes().toString(Charsets.UTF_8) }
            val theirs = test.targetContext.createPackageContext("com.android.settings", 0).resources
            val labels = PageLabels.of { name ->
                val id = theirs.getIdentifier(name, "string", "com.android.settings")
                if (id == 0) null else runCatching { theirs.getString(id) }.getOrNull()
            }
            result.putString("names of rows below it", labels.below.size.toString())
            val elements = ArrayList<AccessibilityNodeInfo>()
            fun nodes(): List<PageNode> {
                elements.clear()
                return ui.rootInActiveWindow?.takeIf { it.packageName == "com.android.settings" }?.let { PairingCodeReader.flatten(it, elements) }.orEmpty()
            }
            fun next() = nodes().let { it to PairingPage.next(it, labels, PairingPage.Need.DEBUGGING, debugging = false) }
            for (begin in listOf("the beginning", "the end", "just below the row")) {
                val end = begin == "the end"
                shell("am start -S -W -a $PAGE")
                val opened = SystemClock.elapsedRealtime() + 20_000
                var step = next().second
                while (step !is PairingPage.Step.Tap) {
                    check(SystemClock.elapsedRealtime() < opened) { "Developer options did not open: $step, ${nodes().mapNotNull(PageNode::text).take(12)}" }
                    SystemClock.sleep(300); step = next().second
                }
                var down = 0
                if (end) {
                    // As far down as the page goes. What was once the whole search has to fail here.
                    while (true) {
                        val (seen, _) = next()
                        val list = seen.indices.last { seen[it].scrollable }
                        if (!PairingCodeReader.scroll(elements[list], back = false)) break
                        check(++down < 60) { "Developer options have no end" }
                        SystemClock.sleep(700)
                    }
                    check(down > 0) { "Developer options fit on one screen" }
                    check((next().second as? PairingPage.Step.Tap)?.touch == PairingPage.Touch.SCROLL) { "The row is still in view at the end" }
                }
                if (begin == "just below the row") {
                    // Where Android often opens the page. To its end and back from here takes about twenty seconds.
                    var found = false
                    while (true) {
                        val (seen, now) = next()
                        val inView = now is PairingPage.Step.Tap && now.touch == PairingPage.Touch.SWITCH
                        if (found && !inView) break
                        found = found || inView
                        check(++down < 60) { "The row did not go out of view" }
                        check(PairingCodeReader.scroll(elements[seen.indices.last { seen[it].scrollable }], back = false)) { "The row is on the last screen" }
                        SystemClock.sleep(700)
                    }
                }
                val search = RowSearch(); val pace = PairingPace().apply { begin("probe", SystemClock.elapsedRealtime()) }
                var looks = 0
                while (true) {
                    val (seen, now) = next()
                    if (now is PairingPage.Step.Tap && now.touch == PairingPage.Touch.SWITCH) break
                    if (now is PairingPage.Step.Tap && now.touch == PairingPage.Touch.SCROLL) {
                        check(pace.mayTap(now.touch, SystemClock.elapsedRealtime())) { "Not found after $looks looks from $begin" }
                        search.look(PairingPage.past(seen, labels)) { PairingCodeReader.scroll(elements[now.node], it) }
                        looks++
                    } else error("Unexpected: $now")
                    SystemClock.sleep(750)
                }
                if (begin == "just below the row") check(looks <= 3) { "$looks looks for a row that was just above, rows ${nodes().mapNotNull(PageNode::text).take(20)}" }
                result.putString("from $begin", "found after $looks looks" + if (end) ", the page is $down looks long" else "")
            }
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }
}
