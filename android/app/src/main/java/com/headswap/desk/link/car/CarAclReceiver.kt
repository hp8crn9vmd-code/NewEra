package com.headswap.desk.link.car

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.headswap.desk.AppLog
import com.headswap.desk.BridgeService
import com.headswap.desk.BuildConfig
import com.headswap.desk.R
import com.headswap.desk.link.diag.WLog

/**
 * Autostart trigger: ACL_CONNECTED/DISCONNECTED of the chosen car ([CarProfile]) start and stop waiting over Wi-Fi.
 * Disabled in the manifest (enabled=false), [CarProfile.enableTrigger] enables it once a car is chosen. Other devices
 * are ignored. On Android 12+ without BLUETOOTH_CONNECT the system does not deliver these broadcasts.
 */
class CarAclReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != BluetoothDevice.ACTION_ACL_CONNECTED && action != BluetoothDevice.ACTION_ACL_DISCONNECTED) return
        if (!BuildConfig.WIRELESS_BETA || !WirelessPrefs(context).enabled) return
        val mac = CarProfile(context).btMac ?: return
        AppLog.init(context)      // the broadcast may bring the process up before the activity and the service
        val addr = try { device(intent)?.address } catch (_: SecurityException) { return }
        if (!CarMac.same(addr, mac)) {
            if (ignoreLog.tryAcquire()) WLog.ev(WLog.TRIGGER, "ignore", "action" to action.substringAfterLast('.'))
            return
        }
        if (action == BluetoothDevice.ACTION_ACL_CONNECTED) {
            if (WirelessCarLife.unavailableReason(context) != null) return
            WLog.ev(WLog.TRIGGER, "acl-connected", "dev" to WLog.maskMac(addr))
            try {
                if (com.headswap.desk.dex.DexPrefs(context).autoConnectUsb)
                    context.startForegroundService(Intent(context, BridgeService::class.java).setAction(BridgeService.ACTION_WIFI_B_AUTO))
            } catch (e: Exception) {      // ForegroundServiceStartNotAllowedException etc.: a start from the background without exemptions is forbidden
                AppLog.e("ACL: starting the service", e)
                WLog.ev(WLog.TRIGGER, "fgs-fail", "err" to e.javaClass.simpleName)
                runCatching { offerByHand(context) }
            }
        } else {
            WLog.ev(WLog.TRIGGER, "acl-disconnected", "dev" to WLog.maskMac(addr))
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
            // no service - nothing to stop; a startService of an idle service from the background is not needed
            if (!BridgeService.alive) return
            try {
                context.startService(Intent(context, BridgeService::class.java).setAction(BridgeService.ACTION_WIFI_B_AUTO_OFF))
            } catch (e: Exception) {
                AppLog.e("ACL: stopping the service", e)
                WLog.ev(WLog.TRIGGER, "fgs-fail", "err" to e.javaClass.simpleName, "action" to "off")
            }
        }
    }

    /** A tap on a notification may always start the connection. Without it the driver would wait for nothing. */
    private fun offerByHand(context: Context) {
        val notifications = context.getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.wl_near_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val connect = PendingIntent.getForegroundService(context, 7, Intent(context, BridgeService::class.java).setAction(BridgeService.ACTION_WIFI_B_AUTO),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        notifications.notify(NOTIFICATION, Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_headswap)
            .setContentTitle(context.getString(R.string.wl_near_title))
            .setContentText(context.getString(R.string.wl_near_text))
            .setContentIntent(connect)
            .setAutoCancel(true)
            .setTimeoutAfter(OFFERED_MS)
            .build())
    }

    private fun device(intent: Intent): BluetoothDevice? =
        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)

    private companion object {
        const val CHANNEL = "car_near"
        const val NOTIFICATION = 7
        const val OFFERED_MS = 5 * 60_000L
        /** A phone has many other devices (headphones, watches): log them no more than once a minute. */
        val ignoreLog = MinInterval(60_000L) { SystemClock.elapsedRealtime() }
    }
}
