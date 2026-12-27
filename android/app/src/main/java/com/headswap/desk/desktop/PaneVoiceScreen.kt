package com.headswap.desk.desktop

import android.app.Activity
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import android.os.Process
import android.provider.MediaStore
import android.view.MotionEvent
import com.headswap.desk.dex.ChildEditKeys
import com.headswap.desk.dex.canBeStarted
import com.headswap.desk.embed.EmbeddedSessionRegistry
import com.headswap.desk.voice.ScreenField
import com.headswap.desk.voice.VoiceScreen

/** The app in a [DesktopAppPane], reached the way a finger and a keyboard reach it. */
internal class PaneVoiceScreen(private val activity: Activity, private val packageName: String, private val handle: Int,
    private val shown: () -> Boolean) : VoiceScreen {
    private val uid = Process.myUid()

    private fun requireShown() = check(shown()) { "Another app was chosen" }

    override fun fields(): List<ScreenField>? { requireShown(); return EmbeddedSessionRegistry.fields(handle) }

    override fun tap(field: ScreenField) {
        requireShown()
        val x = field.centerX.toFloat(); val y = field.centerY.toFloat()
        EmbeddedSessionRegistry.touch(uid, handle, MotionEvent.ACTION_DOWN, x, y)
        try { Thread.sleep(TAP_MS) } finally { EmbeddedSessionRegistry.touch(uid, handle, MotionEvent.ACTION_UP, x, y) }
    }

    override fun press(key: VoiceScreen.Key) {
        requireShown()
        EmbeddedSessionRegistry.edit(handle, when (key) {
            VoiceScreen.Key.SELECT_ALL -> ChildEditKeys.SELECT_ALL
            VoiceScreen.Key.END -> ChildEditKeys.END
            VoiceScreen.Key.PASTE -> ChildEditKeys.PASTE
            VoiceScreen.Key.ENTER -> ChildEditKeys.ENTER
        })
    }

    override fun open(door: VoiceScreen.Door, words: String): Boolean {
        requireShown()
        val query = when (door) {
            VoiceScreen.Door.MAP -> Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(words)))
            VoiceScreen.Door.SEARCH -> Intent(Intent.ACTION_SEARCH).putExtra(SearchManager.QUERY, words)
            VoiceScreen.Door.PLAY -> Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(SearchManager.QUERY, words)
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        }.setPackage(packageName)
        val info = activity.packageManager.queryIntentActivities(query, 0).firstOrNull()?.activityInfo ?: return false
        // Only what the author opened to every app.
        if (!info.canBeStarted() || !info.permission.isNullOrEmpty()) return false
        return runCatching {
            EmbeddedSessionRegistry.launchQuery(activity, handle, query.setComponent(ComponentName(info.packageName, info.name)), shown)
        }.isSuccess
    }

    // The context of the car screen: on newer versions of Android the desktop has a clipboard apart from the phone's.
    private val clipboard get() = activity.getSystemService(ClipboardManager::class.java)

    override fun clipboard(words: String?) {
        if (words == null) { runCatching { clipboard.clearPrimaryClip() }; return }
        clipboard.setPrimaryClip(ClipData.newPlainText("NewEra", words).apply {
            description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        })
    }

    override fun pause(millis: Long) = Thread.sleep(millis)

    private companion object { const val TAP_MS = 45L }
}
