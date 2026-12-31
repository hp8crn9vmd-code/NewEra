package com.headswap.desk.dex

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import android.provider.Settings
import com.headswap.desk.AppLog
import com.headswap.desk.BrandArtwork
import com.headswap.desk.BridgeService
import com.headswap.desk.BuildConfig
import com.headswap.desk.R

/** Android ends the activation with every restart and update. NewEra starts it again without a hand, always. */
internal object Reactivation {
    const val ACTION_WIFI = "com.headswap.desk.reactivation.WIFI"
    const val ACTION_REMIND = "com.headswap.desk.reactivation.REMIND"
    /** After a restart most phones join a known network by themselves within this time. */
    private const val REMIND_AFTER_RESTART_MS = 20_000L
    /** An update comes while the phone is in use: what is not connected by now needs a hand. */
    private const val REMIND_AFTER_UPDATE_MS = 6_000L
    /** The present attempt was started by an open page. */
    @Volatile private var fromPage = false

    /** One restart, or one version of NewEra. */
    fun occasion(context: Context): String =
        "boot${runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(0)}-v${BuildConfig.VERSION_CODE}"

    /**
     * A screen or broadcast can start the same quiet attempt. Without Wi-Fi it waits for a network, and [remind] tells the
     * person that nothing else is missing.
     */
    @Synchronized fun begin(context: Context, foreground: Boolean = false, remind: Boolean = false, updated: Boolean = false) {
        val prefs = DexPrefs(context)
        WirelessDebugging.stayActivated(context)
        val key = occasion(context)
        val mayTurnOn = WirelessDebugging.mayTurnOn(context)
        if (!AutoReactivationPolicy.eligible(mayTurnOn || foreground,
                prefs.useDelegated && prefs.activationMethod == ActivationMethod.WIFI, prefs.hasPaired, prefs.initialSetupCompleted,
                DelegatedDesktopAccess.isReady(context), PhonePairingService.active || BridgeService.alive || DexState.running,
                AutoReactivationPolicy.tried(prefs.autoReactivationKey, key, foreground))) {
            disarm(context)
            return
        }
        val localPort = IndependentRecoveryAccess.recoveryEndpoint(context) != null
        val onWifi = WirelessDebugging.onWifi(context)
        if (!AutoReactivationPolicy.reachable(localPort, onWifi, WirelessDebugging.isOn(context), mayTurnOn)) {
            // The page can be left for Android's Wi-Fi list, and NewEra goes on by itself once a network is there.
            if (!foreground || mayTurnOn) arm(context)
            if (AutoReactivationPolicy.asksForWifi(localPort, onWifi, mayTurnOn, foreground, prefs.wifiAskedKey == key)) {
                if (remind) {
                    prefs.wifiAskedKey = key
                    WifiReminder.show(context)
                } else remindLater(context, if (updated) REMIND_AFTER_UPDATE_MS else REMIND_AFTER_RESTART_MS)
            }
            return
        }
        disarm(context)
        try {
            if (PhonePairingService.startUnattended(context) != null) {
                prefs.autoReactivationKey = key
                fromPage = foreground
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

    private fun intent(context: Context, flags: Int): PendingIntent? = PendingIntent.getBroadcast(context, 74,
        Intent(context, ReactivationReceiver::class.java).setAction(ACTION_WIFI), flags or PendingIntent.FLAG_MUTABLE)

    private fun arm(context: Context) {
        runCatching {
            context.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                checkNotNull(intent(context, PendingIntent.FLAG_UPDATE_CURRENT)))
        }.onFailure { AppLog.e("PHONE reactivation: waiting for Wi-Fi", it) }
    }

    /** The network went away between the start of an attempt and its end. */
    fun wifiWasMissing(context: Context): Boolean = WirelessDebugging.mayTurnOn(context) && !WirelessDebugging.onWifi(context) &&
        IndependentRecoveryAccess.recoveryEndpoint(context) == null

    /** It did not work while nobody was there. Opening NewEra is then enough for another try. */
    fun failed(context: Context) {
        if (!fromPage) DexPrefs(context).autoReactivationKey = AutoReactivationPolicy.openOnly(occasion(context))
    }

    /** Such an attempt does not count: the next network starts it again. */
    @Synchronized fun waitForWifi(context: Context) {
        DexPrefs(context).apply { autoReactivationKey = null; wifiAskedKey = occasion(context) }
        arm(context)
        WifiReminder.show(context)
    }

    private fun reminder(context: Context, flags: Int): PendingIntent? = PendingIntent.getBroadcast(context, 75,
        Intent(context, ReactivationReceiver::class.java).setAction(ACTION_REMIND), flags or PendingIntent.FLAG_IMMUTABLE)

    private fun remindLater(context: Context, delayMs: Long) {
        runCatching {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val at = SystemClock.elapsedRealtime() + delayMs
            val reminder = checkNotNull(reminder(context, PendingIntent.FLAG_UPDATE_CURRENT))
            // Android moves an inexact alarm by up to three quarters of its time. An app that may run in the background gets the exact one.
            if (alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, reminder)
            else alarms.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, reminder)
        }.onFailure { AppLog.e("PHONE reactivation: Wi-Fi reminder", it) }
    }

    fun disarm(context: Context) {
        reminder(context, PendingIntent.FLAG_NO_CREATE)?.let {
            context.getSystemService(AlarmManager::class.java).cancel(it)
            it.cancel()
        }
        WifiReminder.cancel(context)
        val waiting = intent(context, PendingIntent.FLAG_NO_CREATE) ?: return
        runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(waiting) }
        waiting.cancel()
    }
}

/** The one step that is left to the person after a restart or an update. Once per occasion, and gone when it is done. */
internal object WifiReminder {
    private const val CHANNEL = "newera_wifi"
    private const val ID = 76

    fun show(context: Context) {
        AppLog.i("PHONE reactivation waits for Wi-Fi", false)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Wi-Fi after a restart or an update", NotificationManager.IMPORTANCE_HIGH))
        val text = "NewEra then activates itself. Any network will do, also one without internet."
        val open = PendingIntent.getActivity(context, ID, Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching {
            manager.notify(ID, Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_headswap).setLargeIcon(BrandArtwork.bitmap(context.resources))
                .setContentTitle("Connect to Wi-Fi").setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(open).setAutoCancel(false).build())
        }.onFailure { AppLog.e("PHONE reactivation: Wi-Fi reminder", it) }
    }

    fun cancel(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)
}

/** Disabled in the manifest. [WirelessDebugging.stayActivated] enables it together with the permission. */
class ReactivationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Reactivation.ACTION_WIFI, Reactivation.ACTION_REMIND)) return
        AppLog.init(context)
        Reactivation.begin(context.applicationContext, remind = intent.action == Reactivation.ACTION_REMIND,
            updated = intent.action == Intent.ACTION_MY_PACKAGE_REPLACED)
    }
}
