package com.headswap.desk.dex

/** One element of a page of Android's settings, without Android itself, so that the decisions can be tested. */
internal data class PageNode(val parent: Int, val text: String? = null, val id: String? = null, val description: String? = null,
    val clickable: Boolean = false, val checkable: Boolean = false, val checked: Boolean = false,
    val scrollable: Boolean = false, val password: Boolean = false, val enabled: Boolean = true)

/** What Android calls its own rows, in the language of the phone. */
internal data class PageLabels(val buildNumber: Set<String>, val developerOptions: Set<String>, val debugging: Set<String>,
    val useDebugging: Set<String>, val pairWithCode: Set<String>, val pairingFailed: Set<String>,
    /** Rows of Developer options that stand below the one of Wireless debugging. */
    val below: Set<String> = emptySet()) {
    companion object {
        /** By the names plain Android gives its texts. A text that a phone does not have is left out. */
        private val belowDebugging = listOf("adb_authorization_timeout_title", "bugreport_in_power", "mock_location_app", "debug_view_attributes",
            "debug_app", "wait_for_debugger", "verify_apps_over_usb_title", "select_logd_size_title", "feature_flags_dashboard_title",
            "graphics_driver_dashboard_title", "platform_compat_dashboard_title", "debug_networking_category", "wifi_display_certification",
            "wifi_verbose_logging", "wifi_scan_throttling", "mobile_data_always_on", "tethering_hardware_offload", "select_usb_configuration_title",
            "bluetooth_show_devices_without_names", "bluetooth_disable_absolute_volume", "debug_input_category", "show_touches", "pointer_location",
            "debug_drawing_category", "show_screen_updates", "debug_layout", "force_rtl_layout_all_locales", "window_animation_scale_title",
            "transition_animation_scale_title", "animator_duration_scale_title", "overlay_display_devices_title", "debug_hw_drawing_category",
            "show_hw_screen_updates", "show_hw_layers_updates", "debug_hw_overdraw", "force_msaa", "disable_overlays", "media_category",
            "debug_monitoring_category", "strict_mode", "debug_applications_category", "immediately_destroy_activities", "app_process_limit_title",
            "show_all_anrs", "inactive_apps_title", "force_allow_on_external", "force_resizable_activities")

        private val space = Regex("[\\s\\u00A0\\u200E\\u200F]+")
        fun plain(value: String): String = value.replace(space, " ").trim().lowercase(java.util.Locale.ROOT)

        /** [word] asks the settings app for its own text. The words of plain Android stand in where a phone does not answer. */
        fun of(word: (String) -> String?): PageLabels {
            fun set(name: String, vararg known: String) = (listOfNotNull(word(name)) + known).map(::plain).filter { it.isNotEmpty() }.toSet()
            return PageLabels(
                buildNumber = set("build_number", "Build number", "رقم الإصدار"),
                developerOptions = set("development_settings_title", "Developer options", "خيارات المطورين"),
                debugging = set("enable_adb_wireless", "Wireless debugging", "تصحيح الأخطاء اللاسلكي"),
                useDebugging = set("wireless_debugging_main_switch_title", "Use wireless debugging", "استخدام ميزة \"تصحيح الأخطاء اللاسلكي\""),
                pairWithCode = set("adb_pair_method_code_title", "Pair device with pairing code", "إقران الجهاز باستخدام رمز الإقران"),
                pairingFailed = set("adb_pairing_device_dialog_failed_title", "Pairing unsuccessful"),
                below = (belowDebugging.mapNotNull(word) + listOf("Networking", "Input", "Drawing", "Hardware accelerated rendering", "Monitoring", "Apps",
                    "Disable adb authorization timeout", "Select mock location app", "Mobile data always active", "Window animation scale"))
                    .map(::plain).filter { it.isNotEmpty() }.toSet())
        }
    }
}

/** Decides the next touch on Android's own pages. It never looks at anything but the page it is given. */
internal object PairingPage {
    /** [DEBUGGING]: a saved pairing only needs the switch. [CODE]: Android has to show a new code. */
    enum class Need { NOTHING, BUILD_NUMBER, DEBUGGING, CODE }
    /** [ASK_AGAIN] turns the switch off, so that Android asks about the network once more when it comes on. */
    enum class Touch { BUILD_NUMBER, SWITCH, OPEN_DEBUGGING, PAIR, ASK_AGAIN, CLOSE_FAILURE, SCROLL }
    sealed interface Step {
        data object Wait : Step
        data class Tap(val node: Int, val touch: Touch) : Step
        data class Code(val digits: String, val port: Int?) : Step
    }

    /** Its only button closes the message; which of the three it is differs. */
    private val closeButtons = setOf("android:id/button1", "android:id/button2", "android:id/button3")
    private val address = Regex("""(?:\d{1,3}(?:\.\d{1,3}){3}|\[?[0-9a-fA-F:]*:[0-9a-fA-F:]*]?):(\d{4,5})""")

    /**
     * [debugging]: Android's switch as the phone reports it, null where it does not. [pageFirst]: Android 17 reports it on
     * before the network is allowed. A page that opened then would cover the question about the network, however late that
     * comes. So the page with the code is opened first and the switch used there, where nothing else has to open.
     */
    fun next(nodes: List<PageNode>, labels: PageLabels, need: Need, debugging: Boolean?, pageFirst: Boolean = false): Step {
        // The page that asks for the screen lock belongs to the settings too. It is the person's alone.
        if (need == Need.NOTHING || nodes.any(PageNode::password)) return Step.Wait
        fun find(words: Set<String>) = nodes.indices.firstOrNull { nodes[it].text?.let(PageLabels::plain) in words }
        if (need == Need.BUILD_NUMBER) {
            val row = find(labels.buildNumber)?.let { clickable(nodes, it) } ?: return Step.Wait
            return Step.Tap(row, Touch.BUILD_NUMBER)
        }
        if (need == Need.CODE) {
            code(nodes, onListPage = find(labels.pairWithCode) != null)?.let { return it }
            if (find(labels.pairingFailed) != null)
                return nodes.indexOfFirst { it.id in closeButtons && it.clickable }.takeIf { it >= 0 }?.let { Step.Tap(it, Touch.CLOSE_FAILURE) } ?: Step.Wait
        }
        val main = mainSwitch(nodes, labels)
        if (main != null || find(labels.useDebugging) != null) {
            val on = debugging ?: main?.let { nodes[it].checked }
            if (on == false) return main?.let { Step.Tap(tappable(nodes, it) ?: it, Touch.SWITCH) } ?: Step.Wait
        }
        find(labels.pairWithCode)?.let { label ->
            if (need != Need.CODE) return Step.Wait
            val row = clickable(nodes, label) ?: label
            // Android 17 leaves the switch on while the network is not allowed, and only this row says so.
            if (!nodes[label].enabled || !nodes[row].enabled)
                return main?.let { Step.Tap(tappable(nodes, it) ?: it, Touch.ASK_AGAIN) } ?: Step.Wait
            return if (nodes[row].clickable) Step.Tap(row, Touch.PAIR) else Step.Wait
        }
        // The page of Wireless debugging has these words as its title, and there they are no row.
        for (label in nodes.indices) {
            if (nodes[label].text?.let(PageLabels::plain) !in labels.debugging) continue
            val row = clickable(nodes, label) ?: continue
            val control = nodes.indices.firstOrNull { nodes[it].checkable && within(nodes, it, row) }
            val on = debugging ?: control?.let { nodes[it].checked }
            return when {
                pageFirst && need == Need.CODE -> Step.Tap(row, Touch.OPEN_DEBUGGING)
                on == false && control != null -> Step.Tap(tappable(nodes, control, below = row) ?: row, Touch.SWITCH)
                on == false || need == Need.CODE -> Step.Tap(row, Touch.OPEN_DEBUGGING)
                else -> Step.Wait
            }
        }
        // Android was asked to open the page at the row. A slow phone ends up beside it.
        val developerPage = nodes.any { node -> listOfNotNull(node.text, node.description).any { PageLabels.plain(it) in labels.developerOptions } }
        if (developerPage && (need == Need.CODE || debugging != true))
            list(nodes)?.let { return Step.Tap(it, Touch.SCROLL) }
        return Step.Wait
    }

    /** The page shows rows that stand below the one looked for. Android asked to open at a row often ends up there. */
    fun past(nodes: List<PageNode>, labels: PageLabels): Boolean = nodes.any { it.text?.let(PageLabels::plain) in labels.below }

    /**
     * The window with the code, by the names plain Android gives its two lines. Where a manufacturer has renamed them, the
     * only six digits beside an address count; the page behind the window lists devices, and their names could look the same.
     */
    private fun code(nodes: List<PageNode>, onListPage: Boolean): Step.Code? {
        fun named(name: String) = nodes.firstOrNull { it.id?.endsWith(":id/$name") == true }?.text
        val port = port(named("ip_addr")) ?: nodes.firstNotNullOfOrNull { port(it.text) }
        digits(named("pairing_code"))?.let { return Step.Code(it, port) }
        if (onListPage || port == null) return null
        return nodes.mapNotNull { digits(it.text) }.distinct().singleOrNull()?.let { Step.Code(it, port) }
    }

    /** Some languages write other digits than 0 to 9. */
    internal fun digits(value: String?): String? = value?.filterNot { it.isWhitespace() || it == '\u200E' || it == '\u200F' }
        ?.takeIf { it.length == 6 }?.map { Character.digit(it, 10) }?.takeIf { all -> all.none { it < 0 } }?.joinToString("")

    internal fun port(value: String?): Int? = value?.trim('\u200E', '\u200F', ' ')?.let(address::matchEntire)
        ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1024..65535 }

    /** The list with the rows. The frame around it can be scrolled as well, and that only folds the title. */
    private fun list(nodes: List<PageNode>): Int? = nodes.indices.filter { nodes[it].scrollable }.let { all ->
        all.firstOrNull { frame -> all.none { it != frame && within(nodes, it, frame) } } }

    private fun parents(nodes: List<PageNode>, node: Int) = generateSequence(node) { nodes[it].parent.takeIf { up -> up >= 0 } }
    private fun within(nodes: List<PageNode>, node: Int, ancestor: Int) = parents(nodes, node).any { it == ancestor }
    private fun clickable(nodes: List<PageNode>, node: Int): Int? = parents(nodes, node).firstOrNull { nodes[it].clickable }

    /** The switch itself or the frame around it, but not the row [below] which it stands: that one opens a page. */
    private fun tappable(nodes: List<PageNode>, control: Int, below: Int? = null): Int? =
        parents(nodes, control).takeWhile { it != below }.firstOrNull { nodes[it].clickable }

    /** The switch at the head of the page of Wireless debugging. Some manufacturers write only "On" or "Off" beside it. */
    private fun mainSwitch(nodes: List<PageNode>, labels: PageLabels): Int? {
        val named = nodes.indices.firstOrNull { nodes[it].text?.let(PageLabels::plain) in labels.useDebugging }
        if (named != null) return switchNear(nodes, named)
        val title = nodes.indices.any { node -> clickable(nodes, node) == null &&
            listOfNotNull(nodes[node].text, nodes[node].description).any { PageLabels.plain(it) in labels.debugging } }
        return if (title) nodes.indices.singleOrNull { nodes[it].checkable } else null
    }

    private fun switchNear(nodes: List<PageNode>, label: Int): Int? = parents(nodes, label).take(5).firstNotNullOfOrNull { up ->
        nodes.indices.firstOrNull { nodes[it].checkable && within(nodes, it, up) }
    }
}

/**
 * Looks for a row both ways. Android may open its page below the row as well, and down there is only the end. Rows that are
 * known to stand below it turn the search back at once: to the end and back takes about twenty seconds. That is believed
 * until the page ends; a manufacturer may have put the rows in another order.
 */
internal class RowSearch {
    var back = false
        private set
    private var ended = false

    /** [scroll] moves the page, back to its beginning or on, and says whether it moved. */
    fun look(past: Boolean = false, scroll: (back: Boolean) -> Boolean): Boolean {
        if (past && !ended) back = true
        if (scroll(back)) return true
        ended = true
        back = !back
        return scroll(back)
    }
}

/**
 * Android says that a page was scrolled before the new rows are there, on a slow phone long before. Who scrolls on until then
 * reads the old rows twice and jumps over the next ones. So the page has to arrive and to stand still first. A page that has
 * just opened gets a moment more, because Android itself goes to the row it was asked for.
 */
internal class PageRest {
    private var seen: List<String>? = null
    private var since = 0L
    private var left: List<String>? = null
    private var leftAt = 0L

    /** Whether what was read is another page than the one that was scrolled. */
    fun arrived(page: List<String>): Boolean = page != left

    fun ready(page: List<String>, now: Long): Boolean {
        if (seen == null) leftAt = now
        if (page != seen) { seen = page; since = now }
        return now - leftAt >= ARRIVES_MS || arrived(page) && now - since >= if (left == null) OPENED_MS else STILL_MS
    }

    fun scrolled(now: Long) { left = seen; leftAt = now }

    companion object {
        const val OPENED_MS = 1_000L
        const val STILL_MS = 250L
        /** Something on the page may change all the time, and a page at its end does not move. */
        const val ARRIVES_MS = 3_000L
    }
}

/**
 * Keeps the reader from tapping without an end. After [PATIENCE_MS] without a step, or when a step was tried often enough,
 * the person is asked to do it, as if there were no reader. It goes on by itself when a page lets it.
 */
internal class PairingPace {
    private class Count(var times: Int = 0, var at: Long = Long.MIN_VALUE / 2)
    private val touches = mutableMapOf<PairingPage.Touch, Count>()
    private val codes = mutableMapOf<String, Int>()
    private var attempt: String? = null
    private var movedAt = 0L
    private var exhausted = false
    private var shutSince = 0L
    private var shutSeen = Long.MIN_VALUE / 2

    /** Whether this is a new attempt. */
    @Synchronized fun begin(attempt: String, now: Long): Boolean {
        if (attempt == this.attempt) return false
        this.attempt = attempt
        touches.clear(); codes.clear(); exhausted = false; movedAt = now
        return true
    }

    @Synchronized fun mayTap(touch: PairingPage.Touch, now: Long): Boolean {
        // Android's question about the network comes a moment after the switch. Another page would open over it.
        if (touch == PairingPage.Touch.OPEN_DEBUGGING || touch == PairingPage.Touch.PAIR)
            touches[PairingPage.Touch.SWITCH]?.let { if (now - it.at < QUESTION_MS) return false }
        if (touch == PairingPage.Touch.ASK_AGAIN) {
            // The row is off for a moment after every "Allow" as well.
            if (now - shutSeen > SHUT_GAP_MS) shutSince = now
            shutSeen = now
            if (now - shutSince < SHUT_MS) return false
        }
        val count = touches.getOrPut(touch) { Count() }
        if (now - count.at < pauseMs(touch)) return false
        if (count.times >= most(touch)) { exhausted = true; return false }
        // Android asks anew after either of them, and the answer gets its whole time.
        if (touch == PairingPage.Touch.SWITCH || touch == PairingPage.Touch.ASK_AGAIN) shutSeen = Long.MIN_VALUE / 2
        count.times++; count.at = now; movedAt = now; exhausted = false
        return true
    }

    /** A code that Android refused is not worth a third try. */
    @Synchronized fun mayEnter(code: PairingPage.Step.Code, now: Long): Boolean {
        val times = codes.getOrDefault("${code.digits}:${code.port}", 0)
        if (times >= 2 || codes.size >= 4 && times == 0) { exhausted = true; return false }
        codes["${code.digits}:${code.port}"] = times + 1
        movedAt = now; exhausted = false
        return true
    }

    /** Android went on: its next page or its window is there. A slow phone gets the whole time for that one as well. */
    @Synchronized fun moved(now: Long) { movedAt = now }

    @Synchronized fun helpless(now: Long): Boolean = exhausted || now - movedAt > PATIENCE_MS

    private fun pauseMs(touch: PairingPage.Touch): Long = when (touch) {
        PairingPage.Touch.BUILD_NUMBER -> 150L
        PairingPage.Touch.SCROLL -> 700L
        // Android asks about the network after the first touch, and a second one would take the switch back.
        PairingPage.Touch.SWITCH -> 8_000L
        else -> 2_500L
    }

    private fun most(touch: PairingPage.Touch): Int = when (touch) {
        PairingPage.Touch.BUILD_NUMBER -> 16
        PairingPage.Touch.SCROLL -> 30 // To the end of the longest page and back.
        PairingPage.Touch.SWITCH -> 3
        PairingPage.Touch.ASK_AGAIN -> 2
        else -> 6
    }

    companion object {
        const val PATIENCE_MS = 15_000L
        const val QUESTION_MS = 2_500L
        const val SHUT_MS = 6_000L
        private const val SHUT_GAP_MS = 2_000L
    }
}
