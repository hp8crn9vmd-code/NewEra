package com.headswap.desk.link

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import com.headswap.desk.AppLog

/**
 * Keeps the Wi-Fi of the phone from dozing between two packets while a car is connected over it. A dozing phone gets
 * what the car sends only with the next beacon of its network, about 100 ms later: a finger on the screen, for example.
 * From HeadSwap, which holds both for its wireless box. The one for low latency counts only with the app on a lit phone
 * screen. The other one also works in the dark, but Android 14 and later treat it like the first.
 */
internal class WifiAwake(private val context: Context) {
    private var locks = emptyList<WifiManager.WifiLock>()

    fun hold() {
        if (locks.isNotEmpty()) return
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return
        @Suppress("DEPRECATION")
        val modes = if (Build.VERSION.SDK_INT >= 34) listOf(WifiManager.WIFI_MODE_FULL_LOW_LATENCY)
            else listOf(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, WifiManager.WIFI_MODE_FULL_HIGH_PERF)
        locks = modes.mapNotNull { mode ->
            try { wifi.createWifiLock(mode, "newera:car$mode").apply { setReferenceCounted(false); acquire() } }
            catch (e: Exception) { AppLog.i("service: Android does not keep the Wi-Fi awake ($mode, ${e.javaClass.simpleName})", false); null }
        }
    }

    fun release() {
        locks.forEach { runCatching { if (it.isHeld) it.release() } }
        locks = emptyList()
    }
}
