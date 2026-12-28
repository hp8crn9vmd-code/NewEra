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

    /** From a broadcast, without a page. Without Wi-Fi it waits for one, but keeps nothing running for that. */
    fun begin(context: Context) {
        val prefs = DexPrefs(context)
        if (!AutoReactivationPolicy.unattended(WirelessDebugging.mayTurnOn(context),
                prefs.useDelegated && prefs.activationMethod == ActivationMethod.WIFI, prefs.hasPaired, prefs.initialSetupCompleted,
                DelegatedDesktopAccess.isReady(context), PhonePairingService.active || BridgeService.alive || DexState.running)) {
            disarm(context)
            return
        }
        if (!WirelessDebugging.onWifi(context) && IndependentRecoveryAccess.recoveryEndpoint(context) == null) { arm(context); return }
        disarm(context)
        AppLog.i("PHONE reactivation begins (${occasion(context)})", false)
        try { PhonePairingService.startUnattended(context) }
        catch (error: Exception) { // Android does not let every app start from the background.
            AppLog.i("PHONE reactivation refused: ${error.javaClass.simpleName}", false)
            PhonePairingService.askToOpen(context)
        }
    }

    private fun intent(context: Context, flags: Int): PendingIntent? = PendingIntent.getBroadcast(context, 74,
        Intent(context, ReactivationReceiver::class.java).setAction(ACTION_WIFI), flags or PendingIntent.FLAG_MUTABLE)

    private fun arm(context: Context) {
        runCatching {
            context.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                checkNotNull(intent(context, PendingIntent.FLAG_UPDATE_CURRENT)))
        }.onFailure { AppLog.e("PHONE reactivation: waiting for Wi-Fi", it) }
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
