package com.headswap.desk.notify

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import com.headswap.desk.AppLog
import com.headswap.desk.dex.DelegatedDesktopInstrumentation
import java.util.concurrent.Executors

/**
 * Answers and ends the call of the card. First the way that the app itself offers, as a tap in Android's own shade does.
 * For a call of the phone there is a second one: Android's telephone service, with the rights of the activation.
 */
internal class CallControl(private val context: Context, private val ownPage: (String) -> Unit, private val failed: (String) -> Unit) {
    private var muted = false
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)

    fun answer(call: CarCall) = take(call, CarNotices.ways(call.key)?.answer, answer = true)
    fun end(call: CarCall) = take(call, CarNotices.ways(call.key)?.end, answer = false)

    private fun take(call: CarCall, intent: android.app.PendingIntent?, answer: Boolean) {
        if (intent == null || !CarNotices.send(context, intent)) return byAndroid(call, answer)
        // Android before 14 hands such a tap to the app behind everything else that waits. Nobody lets a caller wait for that.
        if (CarNotices.ofPhone(call)) main.postDelayed({ if (CallRules.stays(call, CarNotices.calls)) byAndroid(call, answer) }, SECOND_WAY_MS)
    }

    private fun byAndroid(call: CarCall, answer: Boolean) {
        phone.execute {
            val done = runCatching { DelegatedDesktopInstrumentation.lending(RIGHTS) { telecom(answer) } }.getOrDefault(false)
            AppLog.i("CALLS ${if (answer) "answer" else "end"} through Android: $done", false)
            if (!done) context.mainExecutor.execute {
                if (call.key != CarCall.PHONE) ownPage(call.key) else failed(if (answer) "Answer it on the phone" else "End it on the phone")
            }
        }
    }

    @Suppress("DEPRECATION", "MissingPermission") // The only way for an app that is not the phone app. The right is lent for this moment.
    private fun telecom(answer: Boolean): Boolean {
        val service = context.getSystemService(TelecomManager::class.java) ?: return false
        if (!answer) return service.endCall()
        if (!service.isInCall) return false
        service.acceptRingingCall()
        return true
    }

    val isMuted: Boolean get() = runCatching { audio.isMicrophoneMute }.getOrDefault(false)

    /** False if the phone ignores it: some let only their own phone app do this. */
    fun mute(on: Boolean): Boolean {
        runCatching { audio.isMicrophoneMute = on }
        val done = isMuted == on
        if (done) muted = on
        return done
    }

    /** The next call must not begin without a voice. */
    fun over() { if (muted) { muted = false; runCatching { audio.isMicrophoneMute = false } } }

    private companion object {
        const val SECOND_WAY_MS = 2_000L
        /** What the shell of Android holds for calls. */
        val RIGHTS = listOf("android.permission.ANSWER_PHONE_CALLS", "android.permission.READ_PHONE_STATE")
        val phone = Executors.newSingleThreadExecutor { Thread(it, "newera-call").apply { isDaemon = true } }
    }
}
