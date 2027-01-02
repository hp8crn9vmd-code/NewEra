package com.headswap.desk

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import com.headswap.desk.aa.CallStateSource

/**
 * Whether the phone rings or talks, on any of its SIM cards. Both can come later than the connection to the car: the
 * permission with an activation, and a SIM card some moments after the phone has started, or when it is unlocked. Callbacks
 * on Android's existing main executor.
 */
internal class PhoneCalls(context: Context) : CallStateSource {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val callbacks = mutableListOf<Pair<TelephonyManager, TelephonyCallback>>()
    private var generation = 0
    private var listener: ((Int) -> Unit)? = null
    private var cards: Set<Int>? = null
    private var last: Int? = null
    private var cardsChanged: SubscriptionManager.OnSubscriptionsChangedListener? = null
    private val again = Runnable { begin() }

    /** False while it cannot be known yet. It is looked at again until [stop]. */
    @Synchronized
    override fun start(onState: (Int) -> Unit): Boolean {
        stop()
        listener = onState
        return begin()
    }

    @Synchronized
    private fun begin(): Boolean {
        if (listener == null) return false
        if (app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            main.removeCallbacks(again)
            main.postDelayed(again, PERMISSION_LOOK_MS)
            return false
        }
        main.post(::watchCards) // Some versions of Android make such a listener only on a thread with a queue.
        return listen()
    }

    @Synchronized
    private fun watchCards() {
        if (listener == null || cardsChanged != null) return
        val added = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() { listen() }
        }
        cardsChanged = added
        runCatching { app.getSystemService(SubscriptionManager::class.java)?.addOnSubscriptionsChangedListener(app.mainExecutor, added) }
    }

    @SuppressLint("MissingPermission") // See [begin].
    @Synchronized
    private fun listen(): Boolean {
        val onState = listener ?: return false
        val telephony = app.getSystemService(TelephonyManager::class.java) ?: return false
        val ids = runCatching {
            app.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList
                ?.map { it.subscriptionId }
        }.getOrNull().orEmpty().toSet()
        // Android says it for every change of a card, its name and its network included.
        if (ids == cards && callbacks.isNotEmpty()) return true
        forget()
        cards = ids
        val managers = ids.map(telephony::createForSubscriptionId).ifEmpty { listOf(telephony) }
        val now = CardCalls(managers.size, last)
        val token = generation
        fun tell(news: Int?) { if (news != null) { last = news; onState(news) } }
        main.postDelayed({ synchronized(this) { if (token == generation) tell(now.settle()) } }, SETTLED_MS)
        managers.forEachIndexed { card, manager ->
            val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int): Unit = synchronized(this@PhoneCalls) { if (token == generation) tell(now.said(card, state)) }
            }
            runCatching { manager.registerTelephonyCallback(app.mainExecutor, callback) }
                .onSuccess { callbacks.add(manager to callback) }
                .onFailure { AppLog.i("Phone state unavailable: ${it.javaClass.simpleName}", false) }
        }
        return callbacks.isNotEmpty()
    }

    private fun forget() {
        generation++
        callbacks.forEach { (manager, callback) ->
            runCatching { manager.unregisterTelephonyCallback(callback) }
        }
        callbacks.clear()
    }

    @Synchronized
    override fun stop() {
        main.removeCallbacks(again)
        cardsChanged?.let { old -> runCatching { app.getSystemService(SubscriptionManager::class.java)?.removeOnSubscriptionsChangedListener(old) } }
        cardsChanged = null
        listener = null
        cards = null
        last = null
        forget()
    }

    private companion object { const val PERMISSION_LOOK_MS = 4_000L; const val SETTLED_MS = 1_500L }
}

/** The calls of [cards] SIM cards as one. [last] is what was told before, by other cards. Each answer is the news, or null. */
internal class CardCalls(private val cards: Int, private var last: Int? = null) {
    private val states = HashMap<Int, Int>()
    private var settled = false

    fun said(card: Int, state: Int): Int? { states[card] = state; return news() }
    /** No card waits any longer for the first word of another one. */
    fun settle(): Int? { settled = true; return news() }

    private fun news(): Int? {
        val now = when {
            CallStateSource.RINGING in states.values -> CallStateSource.RINGING
            CallStateSource.OFFHOOK in states.values -> CallStateSource.OFFHOOK
            states.isEmpty() -> return null
            // Every card says once at the beginning how it is. Until the last one has, the call may be on it.
            !settled && states.size < cards -> return null
            else -> CallStateSource.IDLE
        }
        return now.takeIf { it != last }?.also { last = it }
    }
}
