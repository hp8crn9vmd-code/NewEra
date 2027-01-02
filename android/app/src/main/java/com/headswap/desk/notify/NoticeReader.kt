package com.headswap.desk.notify

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Bundle
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.newera.launcher.apps.EnglishLabels

/** Turns a notification of Android into a [Notice] or a [CarCall]. Loading pictures takes its time: off the main thread. */
internal class NoticeReader(private val context: Context) {
    class Read(val notice: Notice?, val call: CarCall?, val facts: NoticeFacts, val ways: CarNotices.Ways)

    private val labels = EnglishLabels(context)
    private val apps = HashMap<String, Pair<String, Bitmap?>>()
    private val size = (64 * context.resources.displayMetrics.density).toInt().coerceIn(96, 192)

    fun read(sbn: StatusBarNotification, ranking: Ranking?): Read? {
        val n = sbn.notification ?: return null
        val extras = n.extras ?: return null
        val title = extras.text(Notification.EXTRA_TITLE, 256)
        val text = extras.text(Notification.EXTRA_BIG_TEXT, LONGEST).ifBlank { extras.text(Notification.EXTRA_TEXT, LONGEST) }
            .ifBlank { extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.takeLast(4)?.joinToString("\n")?.take(LONGEST).orEmpty() }
        val template = extras.getString(Notification.EXTRA_TEMPLATE)
        val importance = ranking?.importance ?: NotificationManager.IMPORTANCE_DEFAULT
        val facts = NoticeFacts(sbn.packageName, n.flags, template, n.category, title, text, importance,
            interrupts = ranking?.matchesInterruptionFilter() ?: true,
            peekSuppressed = (ranking?.suppressedVisualEffects ?: 0) and NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK != 0,
            suspended = ranking?.isSuspended ?: false, groupAlert = n.groupAlertBehavior, grouped = n.group != null, saidAt = n.`when`)
        if (CallRules.isCall(template, n.category)) return call(sbn, n, extras, title, text, facts)
        if (!NoticeRules.shown(facts, context.packageName)) return null

        val (app, icon) = app(sbn.packageName)
        val messages = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        val last = messages?.messages?.lastOrNull()
        val (who, what) = NoticeRules.compose(app, title, text, last?.text?.toString()?.take(LONGEST), last?.person?.name?.toString()?.take(256),
            extras.text(Notification.EXTRA_CONVERSATION_TITLE, 256).takeIf { messages?.isGroupConversation != false || it.isBlank() })
        val all = n.actions.orEmpty().filter { it.actionIntent != null }
        val reply = all.firstOrNull { it.answers() }
        val own = all.filter { !it.answers() && !it.isContextual && !it.title.isNullOrBlank() && it.semanticAction != Notification.Action.SEMANTIC_ACTION_CALL }.take(3)
        val suggested = if (reply == null) emptyList() else (ranking?.smartReplies.orEmpty() +
            reply.remoteInputs.orEmpty().flatMap { it.choices.orEmpty().asList() }).map { it.toString().trim() }
            .filter { it.isNotEmpty() && it.length <= 24 }.distinct().take(2)
        val most = extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        val progress = when {
            extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE) -> Notice.ENDLESS
            most > 0 -> (extras.getInt(Notification.EXTRA_PROGRESS) * 100L / most).toInt().coerceIn(0, 100)
            else -> Notice.NONE
        }
        val notice = Notice(sbn.key, sbn.packageName, app, who, what, if (n.`when` > 0) n.`when` else sbn.postTime, sbn.groupKey.orEmpty(),
            summary = n.flags and NoticeRules.GROUP_SUMMARY != 0, silent = importance < NotificationManager.IMPORTANCE_DEFAULT,
            clearable = sbn.isClearable, progress = progress, actions = own.map { it.title.toString().trim().take(40) },
            answerable = reply != null, replies = suggested, rank = ranking?.rank ?: 0)
        val picture = picture(last?.person?.icon?.toIcon(context)) ?: picture(n.getLargeIcon())
        return Read(notice, null, facts, CarNotices.Ways(sbn.packageName, n.contentIntent, own, reply,
            closes = n.flags and NoticeRules.AUTO_CANCEL != 0, picture, icon))
    }

    private fun call(sbn: StatusBarNotification, n: Notification, extras: Bundle, title: String, text: String, facts: NoticeFacts): Read? {
        fun intent(name: String) = extras.getParcelable(name, PendingIntent::class.java)
        val counts = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val buttons = n.actions.orEmpty().filter { it.actionIntent != null && !it.title.isNullOrBlank() }.take(3)
        val state = CallRules.state(CallFacts(facts.template, n.category, extras.getInt(Notification.EXTRA_CALL_TYPE), n.fullScreenIntent != null,
            counts, sbn.isOngoing, buttons.size)) ?: return null
        val (app, icon) = app(sbn.packageName)
        val answer = intent(Notification.EXTRA_ANSWER_INTENT)
        val end = intent(if (state == CarCall.State.RINGING) Notification.EXTRA_DECLINE_INTENT else Notification.EXTRA_HANG_UP_INTENT)
            ?: intent(Notification.EXTRA_HANG_UP_INTENT)
        val person = extras.getParcelable(Notification.EXTRA_CALL_PERSON, android.app.Person::class.java)
        val unsaid = answer == null && end == null
        val call = CarCall(sbn.key, sbn.packageName, app, person?.name?.toString()?.take(256) ?: title.ifBlank { text.ifBlank { app } }, state,
            video = extras.getBoolean(Notification.EXTRA_CALL_IS_VIDEO), since = if (counts && state == CarCall.State.RUNNING) n.`when` else 0,
            canAnswer = answer != null, canEnd = end != null,
            actions = if (unsaid) buttons.map { it.title.toString().trim().take(40) } else emptyList())
        return Read(null, call, facts, CarNotices.Ways(sbn.packageName, n.contentIntent ?: n.fullScreenIntent, if (unsaid) buttons else emptyList(), null, closes = false,
            picture(person?.icon) ?: picture(n.getLargeIcon()), icon, answer, end))
    }

    private fun Notification.Action.answers() = remoteInputs.orEmpty().any { it.allowFreeFormInput }

    private fun Bundle.text(name: String, most: Int) = getCharSequence(name)?.toString()?.trim()?.take(most).orEmpty()

    /** An update may bring another name or icon; the reader lives only as long as the car page. */
    private fun app(name: String) = apps.getOrPut(name) {
        val manager = context.packageManager
        val info = runCatching { manager.getApplicationInfo(name, 0) }.getOrNull()
        (info?.let { runCatching { labels.of(it).take(128) }.getOrNull() } ?: name) to
            info?.let { runCatching { bitmap(it.loadIcon(manager)) }.getOrNull() }
    }

    private fun picture(icon: Icon?): Bitmap? = runCatching { icon?.loadDrawable(context)?.let(::bitmap) }.getOrNull()

    private fun bitmap(from: Drawable): Bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
        from.setBounds(0, 0, size, size)
        from.draw(Canvas(it))
    }

    private companion object { const val LONGEST = 1_500 }
}
