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
    /** The caller of the running call, as Android's broadcast names them. It can come before the state changes, or after it. */
    private var heard = ""
    private var outgoing = false
    var board = CallBoard.EMPTY
        private set

    private val refresh = Runnable { refresh() }
    /** Carries the number of a caller for an app that may read the call log. */
    private val numbers = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(context: Context, intent: Intent) {
            // The end of a call is told with its number too. The next caller must not get it.
            if (intent.getStringExtra(TelephonyManager.EXTRA_STATE) == TelephonyManager.EXTRA_STATE_IDLE) { heard = ""; return }
            val told = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).orEmpty()
            if (told.isEmpty() || told == heard) return
            heard = told
            if (state != CallStateSource.IDLE && told != number) { number = told; refresh() }
        }
    }

    fun start() {
        CarCallService.listener = ::refresh
        if (!observing) {
            observing = simple.start { next ->
                if (state != next) {
                    if (state == CallStateSource.IDLE) {
                        stateAt = SystemClock.elapsedRealtime()
                        if (next == CallStateSource.RINGING) { outgoing = false; number = heard } else if (number.isEmpty()) number = heard
                    }
                    state = next
                    if (next == CallStateSource.IDLE) { number = ""; heard = ""; outgoing = false }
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
        heard = ""
        board = CallBoard.EMPTY
    }

    /** What was just called from the car. Without the service Android does not tell the number again. */
    fun placed(called: String) { number = called; outgoing = true }

    private fun refresh() {
        main.removeCallbacks(refresh)
        val known = CarCallService.board()
        val wait = patience(CarCallService.allowed(app), app.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED,
            number.isNotEmpty(), SystemClock.elapsedRealtime() - stateAt)
        val next = when {
            known != null && !known.idle -> known
            state == CallStateSource.IDLE -> CallBoard.EMPTY
            wait > 0 -> { main.postDelayed(refresh, wait); CallBoard.EMPTY }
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

    internal companion object {
        /** The one call of the simple source. */
        private const val SIMPLE = 0

        /**
         * How long a call that has just begun may still wait for more than "Phone call". The service needs a moment, on a busy
         * phone a long one, and without it the number comes on its own. A caller without a name is worth more patience than one
         * who could be shown already; after that the call is shown with what is known.
         */
        fun patience(service: Boolean, log: Boolean, named: Boolean, since: Long): Long {
            val most = when { service -> if (named) 1_200L else 2_500L; log && !named -> 1_000L; else -> 0L }
            return (most - since).coerceAtLeast(0)
        }
    }
}
