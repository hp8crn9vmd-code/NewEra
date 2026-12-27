package com.headswap.desk

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import com.headswap.desk.aa.CallStateSource

/** One subscription per active SIM, with callbacks on Android's existing main executor. */
internal class PhoneCalls(context: Context) : CallStateSource {
    private val app = context.applicationContext
    private val callbacks = mutableListOf<Pair<TelephonyManager, TelephonyCallback>>()
    private var generation = 0

    @SuppressLint("MissingPermission")
    @Synchronized
    override fun start(onState: (Int) -> Unit): Boolean {
        stop()
        if (app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return false
        val telephony = app.getSystemService(TelephonyManager::class.java) ?: return false
        val ids = runCatching {
            app.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList
                ?.map { it.subscriptionId }
        }.getOrNull().orEmpty()
        val managers = ids.distinct().map(telephony::createForSubscriptionId).ifEmpty { listOf(telephony) }
        val states = mutableMapOf<Int, Int>()
        val token = generation
        var last: Int? = null
        managers.forEachIndexed { index, manager ->
            val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int): Unit = synchronized(this@PhoneCalls) {
                    if (token != generation) return@synchronized
                    states[index] = state
                    val current = when {
                        CallStateSource.RINGING in states.values -> CallStateSource.RINGING
                        CallStateSource.OFFHOOK in states.values -> CallStateSource.OFFHOOK
                        else -> CallStateSource.IDLE
                    }
                    if (current != last) {
                        last = current
                        onState(current)
                    }
                }
            }
            runCatching { manager.registerTelephonyCallback(app.mainExecutor, callback) }
                .onSuccess { callbacks.add(manager to callback) }
                .onFailure { AppLog.i("Phone state unavailable: ${it.javaClass.simpleName}", false) }
        }
        return callbacks.isNotEmpty()
    }

    @Synchronized
    override fun stop() {
        generation++
        callbacks.forEach { (manager, callback) ->
            runCatching { manager.unregisterTelephonyCallback(callback) }
        }
        callbacks.clear()
    }
}
