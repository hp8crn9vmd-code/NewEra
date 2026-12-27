package com.headswap.desk.link

import android.content.Context
import android.net.wifi.WifiManager
import com.headswap.desk.AppLog

/**
 * Keeps the Wi-Fi of the phone from dozing between two packets while a car is connected over it. A dozing phone gets
 * what the car sends only with the next beacon of its network, about 100 ms later: a finger on the screen, for example.
 * From HeadSwap, which holds it for its wireless box. Android itself decides when the lock counts: some versions want
 * the app on a lit phone screen for it.
 */
internal class WifiAwake(private val context: Context) {
    private var lock: WifiManager.WifiLock? = null

    fun hold() {
        if (lock != null) return
        try {
            lock = context.applicationContext.getSystemService(WifiManager::class.java)
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "newera:car")
                ?.apply { setReferenceCounted(false); acquire() }
        } catch (e: Exception) { AppLog.i("service: Android does not keep the Wi-Fi awake (${e.javaClass.simpleName})", false) }
    }

    fun release() {
        runCatching { lock?.let { if (it.isHeld) it.release() } }
        lock = null
    }
}
