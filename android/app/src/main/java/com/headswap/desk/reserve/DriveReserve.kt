package com.headswap.desk.reserve

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import com.headswap.desk.AppLog
import com.headswap.desk.BrandArtwork
import com.headswap.desk.BuildConfig
import com.headswap.desk.CarLifeState
import com.headswap.desk.R
import com.headswap.desk.dex.DexSetupActivity
import com.headswap.desk.reserve.ReservePolicy.Account
import com.headswap.desk.reserve.ReservePolicy.Moment
import com.headswap.desk.reserve.ReservePolicy.Trip

/** Keeps the drive time on this phone. The rules are in [ReservePolicy]. */
internal object DriveReserve {
    const val EMPTY = "No drive time left. Park, then add some in NewEra on the phone."
    private const val PREFS = "drive_time"
    private const val CHANNEL = "drive_time"
    private const val NOTIF_ID = 41

    /** Test builds ask for no ads and therefore count no time. */
    @Volatile var counted = !BuildConfig.DEBUG

    /** A video covers the phone: no connection starts behind it. */
    @Volatile var showing = false

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun now(c: Context) = Moment(Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, -1),
        SystemClock.elapsedRealtime(), System.currentTimeMillis())

    private fun moment(text: String?): Moment? = text?.split(' ')?.takeIf { it.size == 3 }?.let {
        Moment(it[0].toIntOrNull() ?: return null, it[1].toLongOrNull() ?: return null, it[2].toLongOrNull() ?: return null)
    }
    private fun text(m: Moment) = "${m.boot} ${m.elapsed} ${m.wall}"

    private fun account(c: Context): Account? = prefs(c).let { p ->
        moment(p.getString("at", null))?.let { Account(p.getLong("balance", 0L), it, moment(p.getString("free", null)), p.getLong("owed", 0L)) }
    }
    private fun save(c: Context, account: Account) = prefs(c).edit().putLong("balance", account.balance).putString("at", text(account.at))
        .putString("free", account.advance?.let(::text)).putLong("owed", account.owed).commit()
    private fun trip(c: Context): Trip? = prefs(c).let { p -> moment(p.getString("trip", null))?.let { Trip(it, p.getBoolean("trip_open", false)) } }

    @Synchronized fun left(c: Context): Long = ReservePolicy.left(account(c), now(c))
    @Synchronized fun advanceWait(c: Context): Long = ReservePolicy.advanceWait(account(c), now(c))
    /** Hours that were lent and are not paid back yet. */
    @Synchronized fun owed(c: Context): Long = account(c)?.owed ?: 0L

    /** Every start of a connection asks here, by the cable, over the air and by hand. */
    @Synchronized fun allowed(c: Context): Boolean =
        !counted || ReservePolicy.mayStart(CarLifeState.running, showing, left(c), ReservePolicy.onTheRoad(trip(c), now(c)))

    @Synchronized fun addVideo(c: Context): Boolean = added(c, ReservePolicy.afterVideo(account(c), now(c)), "video")
    @Synchronized fun takeAdvance(c: Context): Boolean = ReservePolicy.afterAdvance(account(c), now(c))?.let { added(c, it, "advance") } ?: false

    private fun added(c: Context, account: Account, why: String): Boolean {
        val saved = save(c, account)
        AppLog.i("drive time: $why, now ${ReservePolicy.text(account.balance)}, owed ${ReservePolicy.text(account.owed)}${if (saved) "" else ", not saved"}", ui = false)
        if (saved) forget(c)
        return saved
    }

    /** The car is connected. The first trip also starts the count. */
    @Synchronized fun tripStarted(c: Context) {
        if (!counted) return
        if (account(c) == null) save(c, ReservePolicy.begin(null, now(c)))
        mark(c, open = true)
    }
    @Synchronized fun tripEnded(c: Context) { if (counted) mark(c, open = false) }
    private fun mark(c: Context, open: Boolean) = prefs(c).edit().putString("trip", text(now(c))).putBoolean("trip_open", open).apply()

    /** The car asked for a connection and got none. Without a word on the phone that would look like a fault. */
    fun remind(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Drive time", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, NOTIF_ID, Intent(c, DexSetupActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(NOTIF_ID, Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat_headswap)
            .setLargeIcon(BrandArtwork.bitmap(c.resources)).setContentTitle("No drive time left")
            .setContentText("Park, then tap here to add some.").setContentIntent(open).setOnlyAlertOnce(true).setAutoCancel(true).build())
    }
    fun forget(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
}
