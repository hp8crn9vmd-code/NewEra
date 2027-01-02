package com.headswap.desk.notify

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.view.Display
import com.headswap.desk.AppLog
import com.headswap.desk.PhoneCalls
import com.headswap.desk.aa.CallStateSource
import com.headswap.desk.cluster.ClusterNavigationListener
import com.headswap.desk.dex.DexPrefs
import java.util.concurrent.Executors

/**
 * The notifications and calls of the phone, for as long as a car page watches. Without one nothing is read. They come
 * through Android's own door for this, [ClusterNavigationListener], so no app has to be open for them, not even the
 * phone app. Everything here stays in memory only. Changes on the main thread.
 */
internal object CarNotices {
    /** The page on the car screen. */
    interface Watcher {
        val displayId: Int
        fun changed()
        /** A card may slide in. */
        fun peek(notice: Notice)
        fun calls(calls: List<CarCall>)
        /** The bell was tapped. */
        fun toggle()
        fun open(key: String)
    }

    /** The ways back into the app, and what it looks like. */
    class Ways(val pkg: String, val open: PendingIntent?, val actions: List<Notification.Action>, val reply: Notification.Action?,
        /** Android takes the notification away once it has been opened. */
        val closes: Boolean, val picture: Bitmap?, val icon: Bitmap?, val answer: PendingIntent? = null, val end: PendingIntent? = null)

    private val main = Handler(Looper.getMainLooper())
    /** A messenger opens its sound some moments after the answer. */
    private const val SOUND_AFTER_MS = 4_000L
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "newera-notices").apply { isDaemon = true } }
    @Volatile private var watcher: Watcher? = null
    @Volatile private var reader: NoticeReader? = null
    private var app: Context? = null
    private var phone: CallStateSource? = null
    private var phoneState = CallStateSource.IDLE
    private var phoneApps = emptySet<String>()
    private val all = LinkedHashMap<String, Notice>()
    private val told = LinkedHashMap<String, CarCall>()
    private val ways = HashMap<String, Ways>()
    /** As the driver sees them. */
    @Volatile var notices: List<Notice> = emptyList()
        private set
    var calls: List<CarCall> = emptyList()
        private set
    /** What has come and the driver has not looked at, by its key. */
    @Volatile var unseen: Set<String> = emptySet()
        private set
    val fresh get() = unseen.isNotEmpty()
    /** The number at the bell: as many as the cards behind it. */
    val waiting get() = NoticeStack.pile(notices).size
    fun seen() { if (fresh) { unseen = emptySet(); watcher?.changed() } }
    /** Android has given NewEra access to the notifications. */
    val connected: Boolean get() = ClusterNavigationListener.connected != null

    fun watch(context: Context, next: Watcher) {
        if (watcher === next) return
        forget()
        app = context.applicationContext
        watcher = next
        settingsChanged()
    }

    fun unwatch(old: Watcher) { if (watcher === old) { watcher = null; forget(); app = null } }

    /** The person has changed what the car may show. */
    fun settingsChanged() {
        val context = app ?: return
        val prefs = DexPrefs(context)
        forget()
        if (prefs.huNotificationsEnabled || prefs.carCalls) { reader = NoticeReader(context); resync() }
        if (prefs.carCalls) {
            phoneApps = phoneApps(context)
            phone = PhoneCalls(context).also { source -> source.start { state -> main.post { if (phone === source) { phoneState = state; callsChanged() } } } }
        }
        watcher?.let { it.changed(); it.calls(calls) }
    }

    fun ways(key: String): Ways? = ways[key]
    fun enabled(displayId: Int): Boolean = watcher?.displayId == displayId && app?.let { DexPrefs(it).huNotificationsEnabled } == true
    fun page(displayId: Int): Watcher? = watcher?.takeIf { it.displayId == displayId }

    private fun forget() {
        phone?.stop(); phone = null
        phoneState = CallStateSource.IDLE
        reader = null
        unseen = emptySet()
        all.clear(); told.clear(); ways.clear()
        notices = emptyList(); calls = emptyList()
    }

    // ---------------------------------------------------------------- from Android, on any thread

    fun listenerConnected() { main.post(::resync) }
    fun listenerDisconnected() { main.post { if (reader != null) { all.clear(); told.clear(); ways.clear(); arrange(); callsChanged() } } }

    fun posted(sbn: StatusBarNotification, ranking: RankingMap?) = read(sbn, ranking, first = false)

    fun removed(sbn: StatusBarNotification) {
        if (reader == null) return
        // Behind what is still being read.
        worker.execute { main.post { if (reader != null) drop(sbn.key) } }
    }

    fun ranked(ranking: RankingMap) {
        if (reader == null) return
        main.post {
            val place = Ranking()
            var moved = false
            for ((key, notice) in all.entries.toList()) if (ranking.getRanking(key, place)) {
                val next = notice.copy(silent = place.importance < NoticeRules.DEFAULT)
                if (next != notice) { all[key] = next; moved = true }
            }
            if (moved) arrange()
        }
    }

    private fun read(sbn: StatusBarNotification, ranking: RankingMap?, first: Boolean) {
        val with = reader ?: return
        worker.execute {
            val place = Ranking()
            val read = runCatching { with.read(sbn, place.takeIf { ranking?.getRanking(sbn.key, it) == true }) }
                .onFailure { AppLog.i("NOTICES one could not be read: ${it.javaClass.simpleName}", false) }.getOrNull()
            main.post { if (reader === with) take(sbn.key, read, first) }
        }
    }

    private fun resync() {
        val listener = ClusterNavigationListener.connected
        if (reader == null || listener == null) { watcher?.changed(); return }
        val context = app ?: return
        // Android hands these over in one piece, and that can take a moment.
        worker.execute {
            val now = runCatching { listener.activeNotifications.orEmpty().filter { it.packageName != context.packageName } }.getOrDefault(emptyList())
            val ranking = runCatching { listener.currentRanking }.getOrNull()
            AppLog.i("NOTICES ${now.size} on the phone", false)
            now.takeLast(NoticeRules.MOST * 2).forEach { read(it, ranking, first = true) }
        }
    }

    // ---------------------------------------------------------------- state

    private fun take(key: String, read: NoticeReader.Read?, first: Boolean) {
        val prefs = app?.let(::DexPrefs) ?: return
        val before = all[key]
        if (read == null) { drop(key); return }
        ways[key] = read.ways
        if (read.call != null && prefs.carCalls) told[key] = read.call else if (told.remove(key) == null && read.call != null) { ways -= key; return }
        if (read.notice != null && prefs.huNotificationsEnabled) {
            all[key] = read.notice
            if (!first && !read.notice.silent && (before == null || before.text != read.notice.text)) unseen += key
            arrange()
            if (!first && NoticeRules.peeks(before, read.notice, read.facts, System.currentTimeMillis())) watcher?.peek(read.notice)
        } else if (all.remove(key) != null) arrange()
        callsChanged()
    }

    private fun drop(key: String) {
        ways -= key
        unseen -= key
        if (all.remove(key) != null) arrange()
        if (told.remove(key) != null) callsChanged()
    }

    private fun arrange() {
        val next = NoticeRules.sorted(all.values)
        if (next.isEmpty()) unseen = emptySet()
        if (next == notices) return
        notices = next
        watcher?.changed()
    }

    private fun callsChanged() {
        val enabled = app?.let { DexPrefs(it).carCalls } == true
        val next = if (!enabled) emptyList() else CallRules.shown(told.values, phoneState == CallStateSource.RINGING,
            phoneState == CallStateSource.OFFHOOK, phoneApps)
        if (next == calls) return
        if (calls.isEmpty()) com.headswap.desk.link.bt.CarReachState.onCall?.invoke()
        val begun = next.any { it.state == CarCall.State.RUNNING } && calls.none { it.state == CarCall.State.RUNNING }
        calls = next
        watcher?.calls(next)
        if (begun) main.postDelayed(::noteSound, SOUND_AFTER_MS)
    }

    /**
     * Where the voices of a call come out is decided by Android and the app that calls, not by NewEra: with the car on
     * Bluetooth it is the car. The log says it, for the day somebody hears nothing.
     */
    private fun noteSound() {
        val audio = app?.takeIf { calls.any { it.state == CarCall.State.RUNNING } }?.getSystemService(AudioManager::class.java) ?: return
        val to = runCatching { audio.communicationDevice?.type }.getOrNull()
        val bluetooth = runCatching { audio.availableCommunicationDevices.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET } }.getOrDefault(false)
        AppLog.i("CALLS the voices go to device type $to, mode ${audio.mode}, Bluetooth offered: $bluetooth", false)
    }

    fun ofPhone(call: CarCall) = call.pkg in phoneApps

    /** Whose notification tells about a call of the phone itself. */
    private fun phoneApps(context: Context): Set<String> = setOfNotNull(
        runCatching { context.getSystemService(android.telecom.TelecomManager::class.java).let { listOf(it.defaultDialerPackage, it.systemDialerPackage) } }
            .getOrNull()?.get(0), "com.android.incallui", "com.samsung.android.incallui", "com.android.dialer", "com.google.android.dialer",
        "com.samsung.android.dialer", "com.android.server.telecom")

    // ---------------------------------------------------------------- what the driver does

    /** Swiped away in the car is swiped away on the phone. */
    fun dismiss(keys: List<String>) {
        val mine = keys.filter { all[it]?.clearable == true }
        if (mine.isNotEmpty()) runCatching { ClusterNavigationListener.connected?.cancelNotifications(mine.toTypedArray()) }
    }

    /** After it was opened. Android does this itself only for taps in its own shade. */
    fun opened(key: String) { if (ways[key]?.closes == true) dismiss(listOf(key)) }

    /** A button of the app that works without a page. False if it has to open one, or could not be reached. */
    fun act(context: Context, action: Notification.Action): Boolean = action.actionIntent?.let { !it.isActivity && send(context, it) } ?: false

    /** [suggested]: one of the short answers, not the driver's own words. */
    fun reply(context: Context, key: String, words: String, suggested: Boolean): Boolean {
        val action = ways[key]?.reply ?: return false
        val inputs = action.remoteInputs.orEmpty()
        val answer = Bundle().apply { inputs.filter { it.allowFreeFormInput }.forEach { putCharSequence(it.resultKey, words) } }
        val filled = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(inputs, filled, answer)
        RemoteInput.setResultsSource(filled, if (suggested) RemoteInput.SOURCE_CHOICE else RemoteInput.SOURCE_FREE_FORM_INPUT)
        return send(context, action.actionIntent ?: return false, filled)
    }

    /** Whatever page this brings belongs on the phone: in the car it would lie over the map. */
    @Suppress("DEPRECATION") // MODE_BACKGROUND_ACTIVITY_START_ALLOWED: Android 14 and 15 know no other
    internal fun send(context: Context, intent: PendingIntent, filled: Intent? = null): Boolean = runCatching {
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY)
        if (Build.VERSION.SDK_INT >= 34) options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        intent.send(context, 0, filled, null, null, null, options.toBundle())
    }.onFailure { AppLog.i("NOTICES an app did not take the answer: ${it.javaClass.simpleName}", false) }.isSuccess
}
