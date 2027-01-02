package com.headswap.desk.voice

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import com.headswap.desk.AppLog

/** The way of the words into another app. Marked as sensitive, so that Android does not show them. */
internal object VoiceClipboard {
    /**
     * Android hands the keys over one by one and waits for the keyboard and the app in between. While a keyboard still
     * starts, the app gets to the paste key only seconds later, and an empty clipboard would lose the words.
     */
    private const val KEPT_MS = 10_000L
    private val main = Handler(Looper.getMainLooper())
    private var forget: Runnable? = null

    /**
     * Not for the main thread.
     * @param context of the car screen: on newer versions of Android the desktop has a clipboard apart from the phone's
     */
    @Synchronized fun put(context: Context, words: String) {
        forget?.let(main::removeCallbacks)
        forget = null
        val clip = ClipData.newPlainText(LABEL, words).apply {
            description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        again(Thread::sleep) { manager(context).setPrimaryClip(clip) }
    }

    /**
     * Android 13 looks up a setting of its own while it takes the words, and now and then mistakes the app for itself there
     * ("Package android does not belong to …"). That passes as soon as Android has looked it up for somebody else.
     */
    internal fun again(pause: (Long) -> Unit, action: () -> Unit) {
        for (wait in PAUSES) try { return action() } catch (refused: SecurityException) {
            AppLog.i("VOICE the clipboard was refused, once more in $wait ms", false)
            pause(wait)
        }
        action()
    }

    private val PAUSES = longArrayOf(100, 250, 500, 1_000)

    /** The words are on their way. They go as soon as no app can still be waiting for them. */
    @Synchronized fun release(context: Context) {
        forget?.let(main::removeCallbacks)
        val clipboard = manager(context)
        forget = Runnable { runCatching {
            // What somebody has copied in the meantime stays. Android does not tell it to an app in the background.
            val label = clipboard.primaryClipDescription?.label
            if (label == null || label == LABEL) clipboard.clearPrimaryClip()
        } }.also { main.postDelayed(it, KEPT_MS) }
    }

    private fun manager(context: Context) = context.getSystemService(ClipboardManager::class.java)
    private const val LABEL = "NewEra"
}
