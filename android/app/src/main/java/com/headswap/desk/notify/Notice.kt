package com.headswap.desk.notify

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One notification of the phone as the driver sees it. Its pictures and the ways into its app are kept apart, see
 * [CarNotices.Ways]. What it says is private: it is never logged and never written to the memory of the phone.
 */
internal data class Notice(
    val key: String,
    val pkg: String,
    val app: String,
    /** The sender, the conversation or the title. */
    val who: String,
    val text: String,
    val time: Long,
    /** What Android puts together. */
    val group: String = "",
    /** Stands for the others of its group, and is seen only without them. */
    val summary: Boolean = false,
    /** Android shows it without a sound, below the others. */
    val silent: Boolean = false,
    val clearable: Boolean = true,
    /** Percent, [ENDLESS] or [NONE]. */
    val progress: Int = NONE,
    /** The buttons that the app gives it, without the answer. */
    val actions: List<String> = emptyList(),
    val answerable: Boolean = false,
    /** Short answers that Android or the app suggests. */
    val replies: List<String> = emptyList(),
    /** The place that Android gives it. */
    val rank: Int = 0,
) {
    companion object { const val NONE = -2; const val ENDLESS = -1 }
}

/** What the rules need to know about a notification of Android. */
internal data class NoticeFacts(
    val pkg: String,
    val flags: Int = 0,
    val template: String? = null,
    val category: String? = null,
    val title: String = "",
    val text: String = "",
    /** NotificationManager.IMPORTANCE_*, as the person has set it for this channel. */
    val importance: Int = NoticeRules.DEFAULT,
    /** False while Do not disturb holds it back. */
    val interrupts: Boolean = true,
    val peekSuppressed: Boolean = false,
    /** The app is paused, for example by Digital Wellbeing. */
    val suspended: Boolean = false,
    /** Notification.GROUP_ALERT_* */
    val groupAlert: Int = 0,
    val grouped: Boolean = false,
    /** Notification.when, 0 if the app gives none. */
    val saidAt: Long = 0,
)

/** The rules of Android for its own shade and for the cards that slide in, as far as a car screen needs them. */
internal object NoticeRules {
    // Notification.FLAG_*
    const val ONLY_ALERT_ONCE = 0x8
    const val AUTO_CANCEL = 0x10
    const val GROUP_SUMMARY = 0x200
    // NotificationManager.IMPORTANCE_*
    const val DEFAULT = 3
    const val HIGH = 4
    private const val ALERT_SUMMARY = 1
    private const val ALERT_CHILDREN = 2
    private val MEDIA = setOf("android.app.Notification\$MediaStyle", "android.app.Notification\$DecoratedMediaCustomViewStyle")
    const val MOST = 60
    private const val OLD_MS = 24 * 60 * 60_000L

    /** Music has its own place in the car, a call its own card, and NewEra need not tell about itself. */
    fun shown(facts: NoticeFacts, own: String): Boolean = facts.pkg != own && facts.template !in MEDIA &&
        facts.category != "transport" && !CallRules.isCall(facts.template, facts.category) && (facts.title.isNotBlank() || facts.text.isNotBlank())

    /** Whether the card slides in. [before]: what this notification said until now. */
    fun peeks(before: Notice?, now: Notice, facts: NoticeFacts, at: Long): Boolean {
        if (facts.importance < HIGH || !facts.interrupts || facts.peekSuppressed || facts.suspended) return false
        if (before != null && facts.flags and ONLY_ALERT_ONCE != 0) return false
        // Apps renew a notification for other reasons too. A card that says the same again only distracts.
        if (before != null && before.who == now.who && before.text == now.text) return false
        val summary = facts.flags and GROUP_SUMMARY != 0
        if (facts.groupAlert == ALERT_SUMMARY && facts.grouped && !summary) return false
        if (facts.groupAlert == ALERT_CHILDREN && summary) return false
        return facts.saidAt <= 0 || at - facts.saidAt < OLD_MS
    }

    /**
     * Who and what. A conversation: the sender and the message, in a group its name and "sender: message". Anything else:
     * title and text. Without a text the title is the text, and the app is who says it.
     */
    fun compose(app: String, title: String, text: String, message: String?, sender: String?, conversation: String?): Pair<String, String> {
        if (!message.isNullOrBlank()) {
            val from = sender?.trim().orEmpty()
            val chat = conversation?.trim().orEmpty()
            return if (chat.isNotEmpty() && chat != from) chat to (if (from.isEmpty()) message else "$from: $message")
                else from.ifEmpty { title.trim().ifEmpty { app } } to message
        }
        if (text.isBlank()) return app to title.trim()
        return title.trim().ifEmpty { app } to text.trim()
    }

    /** The list as Android orders it: first what makes a sound, then the silent ones. */
    fun sorted(all: Collection<Notice>): List<Notice> =
        all.sortedWith(compareBy<Notice> { it.silent }.thenBy { it.rank }.thenByDescending { it.time }.thenBy { it.key }).take(MOST)

    /** What is seen: a summary only if none of its group is there. The groups keep the place of their first one. */
    fun groups(all: List<Notice>): List<List<Notice>> {
        val told = all.filter { !it.summary }.map { it.group }.toSet()
        return all.filter { !it.summary || it.group !in told }.groupBy { Triple(it.pkg, it.group, it.silent) }.values.toList()
    }

    fun count(all: List<Notice>): Int = groups(all).sumOf { it.size }

    /** As long as it takes to read: 5 seconds and one more for 40 letters. */
    fun showMs(text: String): Long = minOf(14_000L, 8_000L + 1_000L * (text.length / 40))

    fun ago(time: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val minutes = (now - time) / 60_000
        val then = Instant.ofEpochMilli(time).atZone(zone)
        return when {
            time <= 0 -> ""
            minutes < 1 -> "Now"
            minutes < 60 -> "$minutes min"
            then.toLocalDate() == LocalDate.ofInstant(Instant.ofEpochMilli(now), zone) -> DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).format(then)
            else -> DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH).format(then)
        }
    }

    fun textAllowed(context: android.content.Context) = com.headswap.desk.dex.DexPrefs(context).noticeText
    fun shownAs(notice: Notice, context: android.content.Context) = if (textAllowed(context)) notice else covered(notice)

    /** What the card says when the person does not want others in the car to read along. */
    fun covered(notice: Notice): Notice = notice.copy(who = notice.app, text = "New message", replies = emptyList())
}
