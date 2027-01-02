package com.headswap.desk.reserve

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.headswap.desk.AppLog
import com.headswap.desk.BrandArtwork
import com.headswap.desk.BuildConfig
import com.headswap.desk.CarLifeState
import com.headswap.desk.R
import com.headswap.desk.dex.DexSetupActivity
import com.headswap.desk.dex.WirelessDebugging
import com.headswap.desk.reserve.ReservePolicy.Account
import com.headswap.desk.reserve.ReservePolicy.Moment
import com.headswap.desk.reserve.ReservePolicy.Trip

/** Keeps the Drive Reserve on this phone. The rules are in [ReservePolicy]. */
internal object DriveReserve {
    const val EMPTY = "The Drive Reserve is empty. Park, then recharge it in NewEra on the phone."
    private const val PREFS = "drive_time"
    private const val CHANNEL = "drive_time"
    private const val NOTIF_ID = 41
    private const val RECORD = "newera_drive_time"

    /** Test builds ask for no ads and therefore count no time. */
    @Volatile var counted = !BuildConfig.DEBUG

    /** A video covers the phone: no connection starts behind it. */
    @Volatile var showing = false

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The date of the network cannot be changed on the phone. Without it the date of the phone has to do. */
    private fun now(c: Context): Moment {
        val elapsed = SystemClock.elapsedRealtime()
        val network = networkAhead()
        return Moment(Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, -1),
            elapsed, network?.let { elapsed + it } ?: System.currentTimeMillis(), network != null)
    }

    fun moment(c: Context): Moment = now(c)

    /** How far the network's date is ahead of the time since the start. Both go at the same pace, and the page asks several times a second. */
    @Synchronized private fun networkAhead(): Long? {
        val elapsed = SystemClock.elapsedRealtime()
        if (askedNetworkAt < 0 || elapsed - askedNetworkAt >= NETWORK_AGAIN_MS) {
            askedNetworkAt = elapsed
            networkAhead = runCatching { SystemClock.currentNetworkTimeClock().millis() - SystemClock.elapsedRealtime() }.getOrNull()
        }
        return networkAhead
    }
    private const val NETWORK_AGAIN_MS = 5_000L
    private var askedNetworkAt = -1L
    private var networkAhead: Long? = null

    private fun account(c: Context, now: Moment): Account? {
        val p = prefs(c)
        val kept = ReservePolicy.account(p.getString("account", null)) ?: before(p)
            ?: record(c)?.let { ReservePolicy.unsealed(it, phone(c), now) }?.also { if (counted) save(c, it) }
        if (kept == null || !counted) return kept
        return ReservePolicy.settled(kept, now)?.also { save(c, it) } ?: kept
    }
    /** Up to 0.0.51. */
    private fun before(p: SharedPreferences): Account? {
        val at = p.getString("at", null)?.split(' ')?.map { it.toLongOrNull() ?: return null }?.takeIf { it.size == 3 } ?: return null
        return Account(p.getLong("balance", 0L), Moment(at[0].toInt(), at[1], at[2]))
    }

    private fun save(c: Context, account: Account): Boolean {
        val saved = prefs(c).edit().putString("account", ReservePolicy.line(account)).remove("balance").remove("at").remove("free")
            .remove("trip_open").commit()
        if (WirelessDebugging.permitted(c)) record(c, account)
        return saved
    }

    /**
     * The same numbers in Android's own settings. They stay when NewEra is removed or its data is cleared, so the first
     * hours do not come again. They never leave the phone.
     */
    private fun record(c: Context): String? = runCatching { Settings.Global.getString(c.contentResolver, RECORD) }.getOrNull()
    private fun record(c: Context, account: Account) {
        runCatching { check(Settings.Global.putString(c.contentResolver, RECORD, ReservePolicy.sealed(account, phone(c)))) }
            .onFailure { AppLog.i("drive time: not kept in Android's settings, ${it.javaClass.simpleName}", ui = false) }
    }
    @SuppressLint("HardwareIds") // Never sent and never written down; it only goes into the seal.
    private fun phone(c: Context) = Settings.Secure.getString(c.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()

    /** Asked by the running activation: writes down that time has passed. True if only the activation can write the record. */
    @Synchronized fun recordDue(c: Context): Boolean {
        if (!counted || CarLifeState.running) return false
        val now = now(c)
        val account = account(c, now) ?: return false
        if (!ReservePolicy.behind(record(c)?.let { ReservePolicy.unsealed(it, phone(c), now) }, account)) return false
        if (!WirelessDebugging.permitted(c)) return true
        record(c, account)
        return false
    }
    @Synchronized fun writeRecord(c: Context) { account(c, now(c))?.let { record(c, it) } }

    private fun trip(c: Context): Trip? = ReservePolicy.trip(prefs(c).getString("trip", null))
    private fun <T> at(c: Context, rule: (Account?, Moment) -> T): T = now(c).let { rule(account(c, it), it) }

    @Synchronized fun left(c: Context): Long = at(c, ReservePolicy::left)
    @Synchronized fun advanceWait(c: Context): Long = at(c, ReservePolicy::advanceWait)
    /** Hours that were lent and are not paid back yet. */
    @Synchronized fun owed(c: Context): Long = account(c, now(c))?.owed ?: 0L

    /** Every start of a connection asks here, by the cable, over the air and by hand. */
    @Synchronized fun allowed(c: Context): Boolean =
        !counted || ReservePolicy.mayStart(CarLifeState.running, showing, left(c), ReservePolicy.onTheRoad(trip(c), now(c)))

    @Synchronized fun addVideo(c: Context): Boolean = added(c, at(c, ReservePolicy::afterVideo), "video")
    @Synchronized fun takeAdvance(c: Context): Boolean = at(c, ReservePolicy::afterAdvance)?.let { added(c, it, "advance") } ?: false

    private fun added(c: Context, account: Account, why: String): Boolean {
        val saved = save(c, account)
        AppLog.i("drive time: $why, now ${ReservePolicy.text(account.balance)}, owed ${ReservePolicy.text(account.owed)}${if (saved) "" else ", not saved"}", ui = false)
        if (saved) forget(c)
        return saved
    }

    private val clock by lazy { Handler(Looper.getMainLooper()) }

    /** The car is connected. The first trip also starts the count. */
    @Synchronized fun tripStarted(c: Context) {
        if (!counted) return
        val now = now(c)
        if (account(c, now) == null) save(c, ReservePolicy.begin(null, now))
        TripAd.began(now)
        goesOn(c.applicationContext)
    }
    /** Written down on the way too: however NewEra ends, it is known how long ago that was. */
    @Synchronized private fun goesOn(app: Context) {
        mark(app)
        clock.removeCallbacksAndMessages(null)
        clock.postDelayed({ if (CarLifeState.running) goesOn(app) }, ReservePolicy.CHECK)
    }
    @Synchronized fun tripEnded(c: Context) {
        clock.removeCallbacksAndMessages(null)
        if (!counted) return
        mark(c)
        TripAd.ended(c, now(c))
    }
    private fun mark(c: Context) {
        val now = now(c)
        val trip = ReservePolicy.marked(trip(c), ReservePolicy.left(account(c, now), now), now)
        prefs(c).edit().putString("trip", ReservePolicy.line(trip)).apply()
    }

    /** The car asked for a connection and got none. Without a word on the phone that would look like a fault. */
    fun remind(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Drive Reserve", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, NOTIF_ID, Intent(c, DexSetupActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(NOTIF_ID, Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_stat_headswap)
            .setLargeIcon(BrandArtwork.bitmap(c.resources)).setContentTitle("The Drive Reserve is empty")
            .setContentText("Park, then tap here to recharge it.").setContentIntent(open).setOnlyAlertOnce(true).setAutoCancel(true).build())
    }
    fun forget(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
}
