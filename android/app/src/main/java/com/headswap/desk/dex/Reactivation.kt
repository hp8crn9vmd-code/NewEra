package com.headswap.desk.dex

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.provider.Settings
import com.headswap.desk.AppLog
import com.headswap.desk.BridgeService
import com.headswap.desk.BuildConfig

/** Android ends the activation with every restart. If the user allowed it, NewEra starts it again without a hand. */
internal object Reactivation {
    const val ACTION_WIFI = "com.headswap.desk.reactivation.WIFI"

    /** One restart, or one version of NewEra. */
    fun occasion(context: Context): String =
        "boot${runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(0)}-v${BuildConfig.VERSION_CODE}"

    /** A screen or broadcast can start the same quiet attempt. Waiting in the background requires Stay activated. */
    @Synchronized fun begin(context: Context, foreground: Boolean = false) {
        val prefs = DexPrefs(context)
        val key = occasion(context)
        val mayTurnOn = WirelessDebugging.mayTurnOn(context)
        val automatic = mayTurnOn || foreground && (prefs.keepActivated || prefs.autoConnectUsb)
        if (!AutoReactivationPolicy.eligible(automatic,
                prefs.useDelegated && prefs.activationMethod == ActivationMethod.WIFI, prefs.hasPaired, prefs.initialSetupCompleted,
                DelegatedDesktopAccess.isReady(context), PhonePairingService.active || BridgeService.alive || DexState.running,
                prefs.autoReactivationKey, key)) {
            disarm(context)
            return
        }
        if (!AutoReactivationPolicy.reachable(IndependentRecoveryAccess.recoveryEndpoint(context) != null,
                WirelessDebugging.onWifi(context), WirelessDebugging.isOn(context), mayTurnOn)) {
            if (mayTurnOn) arm(context)
            return
        }
        disarm(context)
        try {
            if (PhonePairingService.startUnattended(context) != null) {
                prefs.autoReactivationKey = AutoReactivationPolicy.startedKey(prefs.autoReactivationKey, key)
                AppLog.i("PHONE reactivation submitted ($key)", false)
            }
        } catch (error: IllegalStateException) {
            AppLog.i("PHONE reactivation refused: ${error.javaClass.simpleName}", false)
            if (!foreground) PhonePairingService.askToOpen(context)
        } catch (error: SecurityException) {
            AppLog.i("PHONE reactivation refused: ${error.javaClass.simpleName}", false)
            if (!foreground) PhonePairingService.askToOpen(context)
        }
    }

    /** Preserve the one retry across process death, without overriding a manual stop or another boot. */
    @Synchronized fun deferUntilWifi(context: Context): Boolean {
        val prefs = DexPrefs(context)
        val retry = AutoReactivationPolicy.wifiRetryKey(prefs.autoReactivationKey, occasion(context)) ?: return false
        prefs.autoReactivationKey = retry
        return true
    }

    @Synchronized fun waitForWifiRetry(context: Context) {
        if (WirelessDebugging.mayTurnOn(context) && isWaitingForWifiRetry(context)) arm(context)
    }

    fun isWaitingForWifiRetry(context: Context): Boolean {
        val prefs = DexPrefs(context)
        return (prefs.keepActivated || prefs.autoConnectUsb) &&
            AutoReactivationPolicy.isWaitingForWifi(prefs.autoReactivationKey, occasion(context))
    }

    private fun intent(context: Context, flags: Int): PendingIntent? = PendingIntent.getBroadcast(context, 74,
        Intent(context, ReactivationReceiver::class.java).setAction(ACTION_WIFI), flags or PendingIntent.FLAG_MUTABLE)

    private fun arm(context: Context) {
        if (intent(context, PendingIntent.FLAG_NO_CREATE) != null) return
        runCatching {
            context.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                checkNotNull(intent(context, PendingIntent.FLAG_UPDATE_CURRENT)))
        }.onFailure {
            disarm(context)
            AppLog.e("PHONE reactivation: waiting for Wi-Fi", it)
        }
    }

    fun disarm(context: Context) {
        val waiting = intent(context, PendingIntent.FLAG_NO_CREATE) ?: return
        runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(waiting) }
        waiting.cancel()
    }
}

/** Disabled in the manifest. [WirelessDebugging.keep] enables it together with the permission. */
class ReactivationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Reactivation.ACTION_WIFI)) return
        AppLog.init(context)
        Reactivation.begin(context.applicationContext)
    }
}
