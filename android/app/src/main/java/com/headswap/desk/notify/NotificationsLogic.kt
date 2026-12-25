// Adapted from YegorkaPomidorka/headswap, revision 8ab72c8, GPL-3.0.
package com.headswap.desk.notify

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * A phone notification for the HU screen, without Android types and images (avatars and icons are held by [NotifItem]).
 * Nothing gets into logs except the package and the count: text and senders are the user's personal data.
 */
data class NotifEntry(
    val key: String,
    val pkg: String,
    /** Who: sender, chat name or title. */
    val who: String,
    val text: String,
    val postTime: Long,
    /** Channel importance (NotificationManager.IMPORTANCE_*). */
    val importance: Int,
)

/** What the filter needs from StatusBarNotification; platform fields and flags are parsed in the listener. */
data class NotifRaw(
    val pkg: String,
    val flags: Int,
    val clearable: Boolean,
    /** Notification.EXTRA_TEMPLATE. */
    val template: String?,
    val category: String?,
    val title: String,
    val text: String,
)

object NotificationsLogic {
    // Notification.FLAG_*
    const val FLAG_ONGOING = 0x2
    const val FLAG_NO_CLEAR = 0x20
    const val FLAG_GROUP_SUMMARY = 0x200
    /** NotificationManager.IMPORTANCE_DEFAULT: from it on the notification makes a sound, and the tab makes sense. */
    const val IMPORTANCE_DEFAULT = 3
    const val CATEGORY_CALL = "call"
    private val MEDIA_TEMPLATES = setOf(
        "android.app.Notification\$MediaStyle",
        "android.app.Notification\$DecoratedMediaCustomViewStyle",
    )

    /** The list is bounded: each entry has its own images. */
    const val MAX_ITEMS = 50
    private const val BASE_MS = 4000L
    private const val PER_CHUNK_MS = 1000L
    private const val CHUNK = 40
    private const val MAX_MS = 10_000L

    /**
     * Whether to show a notification in the list: skip ongoing, non-dismissable, group summaries, players, calls, our
     * own and empty ones.
     */
    fun accept(n: NotifRaw, ownPackage: String): Boolean {
        if (n.pkg == ownPackage) return false
        if (n.flags and (FLAG_ONGOING or FLAG_NO_CLEAR or FLAG_GROUP_SUMMARY) != 0) return false
        if (!n.clearable) return false
        if (n.template in MEDIA_TEMPLATES) return false
        if (n.category == CATEGORY_CALL) return false
        return n.title.isNotBlank() || n.text.isNotBlank()
    }

    /**
     * What to show as a row: [who] - who, [text] - what about. MessagingStyle: a private chat - the sender and their
     * message, a group - the chat name and "sender: message". Regular: title and text (if there is no text, the title
     * becomes the text, and "who" is the app name).
     */
    fun compose(
        appLabel: String, title: String, text: String,
        messagingText: String?, messagingSender: String?, conversationTitle: String?,
    ): Pair<String, String> {
        if (!messagingText.isNullOrBlank()) {
            val sender = messagingSender?.trim().orEmpty()
            val chat = conversationTitle?.trim().orEmpty()
            return if (chat.isNotEmpty()) {
                chat to (if (sender.isNotEmpty()) "$sender: $messagingText" else messagingText)
            } else {
                (sender.ifEmpty { title.trim().ifEmpty { appLabel } }) to messagingText
            }
        }
        val t = title.trim()
        val body = text.trim()
        if (body.isEmpty()) return appLabel to t
        return t.ifEmpty { appLabel } to body
    }

    /**
     * Whether the tab slides out. [initial] - initial fill (listener connection, reconnection): old notifications are
     * not shown. While the shade is open there is no tab; nor while the launcher is not on the HU screen ([onScreen]):
     * the tab timer lives in the overlay, without it a morning message would slide out in the evening on connect. A new
     * key or changed text - yes.
     */
    fun shouldHeadsUp(prev: NotifEntry?, next: NotifEntry, initial: Boolean, shadeOpen: Boolean, onScreen: Boolean = true): Boolean {
        if (initial || shadeOpen || !onScreen) return false
        if (next.importance < IMPORTANCE_DEFAULT) return false
        return prev == null || prev.text != next.text
    }

    /** How long to keep the tab: 4 s plus a second per 40 characters, no more than 10 s. */
    fun showMs(text: String): Long = min(MAX_MS, BASE_MS + PER_CHUNK_MS * (text.length / CHUNK))

    /** Newest on top; with equal time - by key, so the order does not jump. */
    fun sorted(items: List<NotifEntry>): List<NotifEntry> =
        items.sortedWith(compareByDescending<NotifEntry> { it.postTime }.thenBy { it.key })

    /**
     * The list after [item] arrives: replaces the entry with the same key, keeps time order and the [MAX_ITEMS] limit.
     */
    fun upsert(list: List<NotifEntry>, item: NotifEntry): List<NotifEntry> =
        sorted(list.filter { it.key != item.key } + item).take(MAX_ITEMS)

    fun time(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).format(Instant.ofEpochMilli(ms).atZone(zone))
}

