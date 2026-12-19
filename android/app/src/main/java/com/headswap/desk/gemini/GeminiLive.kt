package com.headswap.desk.gemini

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.service.notification.StatusBarNotification
import android.view.Display
import com.headswap.desk.AppLog
import com.headswap.desk.cluster.ClusterNavigationListener
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.dex.DexSetupActivity
import com.headswap.desk.dex.DexState

/**
 * Tracks the Gemini Live session from its ongoing notification, exposes its own Hold/End actions to
 * the car screen, and returns the phone to NewEra's dimmed screen once Live has started.
 * Main thread only. Nothing is persisted.
 */
internal object GeminiLive {
    data class Control(val title: String, val kind: GeminiLivePolicy.ControlKind, val intent: PendingIntent)
    data class Session(val key: String, val packageName: String, val title: String, val controls: List<Control>)

    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()
    private var app: Context? = null
    private val dim = Runnable { returnToDimmedPhone() }

    var session: Session? = null
        private set

    val listenerAvailable: Boolean get() = ClusterNavigationListener.connected != null

    fun observe(listener: () -> Unit): () -> Unit {
        onMain { listeners += listener }
        return { onMain { listeners -= listener } }
    }

    /** Re-reads active notifications, e.g. when the car desktop opens after Live already started. */
    fun resync(context: Context) = onMain {
        app = context.applicationContext
        val listener = ClusterNavigationListener.connected ?: return@onMain update(null, context)
        val live = runCatching { listener.activeNotifications.orEmpty().asSequence().mapNotNull(::parse).firstOrNull() }.getOrNull()
        update(live, context, allowDim = false)
    }

    fun posted(context: Context, sbn: StatusBarNotification) {
        if (sbn.packageName !in GeminiLivePolicy.PACKAGES) return
        onMain {
            app = context.applicationContext
            val parsed = runCatching { parse(sbn) }.getOrNull()
            when {
                parsed != null -> update(parsed, context)
                session?.key == sbn.key -> update(null, context)
            }
        }
    }

    fun removed(sbn: StatusBarNotification) {
        if (sbn.packageName !in GeminiLivePolicy.PACKAGES) return
        onMain { if (session?.key == sbn.key) update(null, app) }
    }

    fun listenerDisconnected() = onMain { update(null, app) }

    /** Sends one of the Live notification's own actions. Android remains the authority on what it does. */
    fun send(control: Control): Boolean = runCatching {
        val options = ActivityOptions.makeBasic().apply {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                @Suppress("DEPRECATION")
                setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            }
        }
        control.intent.send(null, 0, null, null, null, null, options.toBundle())
        AppLog.i("GEMINI LIVE: sent ${control.kind}", false)
        true
    }.getOrElse { AppLog.i("GEMINI LIVE: action failed (${it.javaClass.simpleName})", false); false }

    private fun parse(sbn: StatusBarNotification): Session? {
        if (sbn.user != Process.myUserHandle()) return null
        val n = sbn.notification ?: return null
        val extras = n.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.take(128)
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.take(256)
        val actions = n.actions.orEmpty().filter { it.actionIntent != null && !it.title.isNullOrBlank() }
        if (!GeminiLivePolicy.isLiveNotification(sbn.packageName, n.flags, n.category,
                extras?.getString(Notification.EXTRA_TEMPLATE), title, text, actions.size)) return null
        val controls = actions.take(3).map {
            val label = it.title.toString().take(32)
            Control(label, GeminiLivePolicy.controlKind(label), it.actionIntent)
        }
        return Session(sbn.key, sbn.packageName, title?.takeIf { it.isNotBlank() } ?: "Gemini Live", controls)
    }

    private fun update(next: Session?, context: Context?, allowDim: Boolean = true) {
        val previous = session
        if (previous == next) return
        session = next
        if ((previous == null) != (next == null)) AppLog.i("GEMINI LIVE: session=${next != null}", false)
        val ctx = context ?: app
        if (ctx != null && allowDim && GeminiLivePolicy.shouldDim(previous != null, next != null,
                DexState.running, DexPrefs(ctx).geminiLiveDim)) {
            main.removeCallbacks(dim)
            main.postDelayed(dim, GeminiLivePolicy.DIM_DELAY_MS)
        }
        if (next == null) main.removeCallbacks(dim)
        listeners.toList().forEach { runCatching(it) }
    }

    /** Brings NewEra's phone window back over Gemini so it can draw its existing black curtain. */
    private fun returnToDimmedPhone() {
        val context = app ?: return
        if (session == null || !DexState.running) return
        val intent = Intent(context, DexSetupActivity::class.java)
            .putExtra(DexSetupActivity.EXTRA_DIM_FOR_GEMINI_LIVE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY)
        runCatching { context.startActivity(intent, options.toBundle()) }
            .onSuccess { AppLog.i("GEMINI LIVE: returning phone to dimmed screen", false) }
            .onFailure { AppLog.i("GEMINI LIVE: dim refused (${it.javaClass.simpleName})", false) }
    }

    private fun onMain(action: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post(action) }
}
