package com.headswap.desk.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import com.headswap.desk.PhoneCalls
import com.headswap.desk.aa.CallStateSource

/**
 * The calls of the phone for the car screen, from the better of two sources. [CarCallService] knows everything about a call.
 * Without it Android only tells that there is one: then it can be answered and ended, and nothing more. Main thread only.
 */
internal class CallDesk(context: Context, private val changed: (CallBoard) -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val simple = PhoneCalls(app)
    private var observing = false
    private var state = CallStateSource.IDLE
    private var stateAt = 0L
    private var number = ""
    private var outgoing = false
    var board = CallBoard.EMPTY
        private set

    private val refresh = Runnable { refresh() }
    /** Carries the number of a caller for an app that may read the call log. */
    private val numbers = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(context: Context, intent: Intent) {
            val heard = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER) ?: return
            if (heard.isNotEmpty() && heard != number) { number = heard; refresh() }
        }
    }

    fun start() {
        CarCallService.listener = ::refresh
        if (!observing) {
            observing = simple.start { next ->
                if (state != next) {
                    if (state == CallStateSource.IDLE) { stateAt = SystemClock.elapsedRealtime(); if (next == CallStateSource.RINGING) { outgoing = false; number = "" } }
                    state = next
                    if (next == CallStateSource.IDLE) { number = ""; outgoing = false }
                    refresh()
                }
            }
            if (observing) app.registerReceiver(numbers, IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED), Context.RECEIVER_EXPORTED)
        }
        refresh()
    }

    fun stop() {
        CarCallService.listener = null
        main.removeCallbacks(refresh)
        if (observing) { simple.stop(); app.unregisterReceiver(numbers) }
        observing = false
        state = CallStateSource.IDLE
        number = ""
        board = CallBoard.EMPTY
    }

    /** What was just called from the car. Without the service Android does not tell the number again. */
    fun placed(called: String) { number = called; outgoing = true }

    private fun refresh() {
        main.removeCallbacks(refresh)
        val known = CarCallService.board()
        val next = when {
            known != null && !known.idle -> known
            state == CallStateSource.IDLE -> CallBoard.EMPTY
            // The better source needs a moment. Without this wait a call would show without its name first.
            CarCallService.allowed(app) && SystemClock.elapsedRealtime() - stateAt < WAIT_MS -> { main.postDelayed(refresh, WAIT_MS); CallBoard.EMPTY }
            else -> CallBoard(listOf(CarCall(SIMPLE, if (state == CallStateSource.RINGING) CarCall.State.RINGING else CarCall.State.ACTIVE, number, outgoing = outgoing)))
        }
        if (next == board) return
        board = next
        changed(next)
    }

    /** False if Android refused. */
    fun answer(call: CarCall): Boolean = act(call, { CarCallService.answer(call.id) }) { it.acceptRingingCall(); true }
    fun decline(call: CarCall): Boolean = act(call, { CarCallService.decline(call.id) }) { it.endCall() }
    fun end(call: CarCall): Boolean = act(call, { CarCallService.end(call.id) }) { it.endCall() }

    @SuppressLint("MissingPermission")
    private fun act(call: CarCall, full: () -> Unit, simple: (TelecomManager) -> Boolean): Boolean = runCatching {
        if (call.id != SIMPLE) { full(); return@runCatching true }
        if (app.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return@runCatching false
        val telecom = app.getSystemService(TelecomManager::class.java) ?: return@runCatching false
        @Suppress("DEPRECATION") simple(telecom)
    }.getOrDefault(false)

    private companion object {
        /** The one call of the simple source. */
        const val SIMPLE = 0
        const val WAIT_MS = 1_200L
    }
}
