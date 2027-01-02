package com.headswap.desk.reserve

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.startup.AppInitializer
import com.headswap.desk.AppLog
import com.unity3d.mediation.LevelPlay
import com.unity3d.mediation.LevelPlayAdError
import com.unity3d.mediation.LevelPlayAdInfo
import com.unity3d.mediation.LevelPlayConfiguration
import com.unity3d.mediation.LevelPlayInitError
import com.unity3d.mediation.LevelPlayInitListener
import com.unity3d.mediation.LevelPlayInitRequest
import com.unity3d.mediation.LevelPlayPrivacySettings
import com.unity3d.mediation.rewarded.LevelPlayReward
import com.unity3d.mediation.rewarded.LevelPlayRewardedAd
import com.unity3d.mediation.rewarded.LevelPlayRewardedAdListener
import com.unity3d.services.core.configuration.AdsSdkInitializer

/**
 * Unity LevelPlay, on the phone and only after the user allowed ads. Nothing of it runs before that: the manifest takes
 * its automatic start away. The service may stay silent in every way there is, so each wait here has an end. Lives as
 * long as the process and never holds the page. Main thread only.
 */
internal object PhoneAds {
    const val BANNER = "pjfh9aldwym6pvrt"
    const val REWARDED = "iepszj5a0kz9t9n2"
    const val APP_KEY = "2afec8cc5"
    private const val PREFS = "phone_ads"
    private const val PERSONAL = "personal"
    private const val TEST_PAGE = "test_page"
    private const val ADSTERRA = "adsterra"
    private const val ANSWER_MS = 45_000L
    private const val AGAIN_MS = 120_000L

    private val main = Handler(Looper.getMainLooper())
    var video = Video.IDLE
        private set
    /** The service answered: a banner may be asked for. */
    var ready = false
        private set
    /** Where the banner of the home page stands, for the page of the Drive Reserve. */
    var banner = Banner.IDLE
        private set
    /** The banner of Adsterra is on the home page. */
    var spare = false
    /** What the person sees, whoever it comes from. */
    val bannerSeen get() = if (spare) Banner.READY else banner
    private var ad: LevelPlayRewardedAd? = null
    private var since = 0L
    private var attempt = 0
    private var shownAt = 0L
    private var videoAt = 0L
    /** The service was started so that its test page can open. */
    private var testable = false

    fun allowed(c: Context) = prefs(c).getBoolean("allowed", false)
    fun allow(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("allowed", on).apply()
        AppLog.i("ads: ${if (on) "allowed" else "turned off"}", ui = false)
        attempt++
        ad = null
        video = Video.IDLE
        banner = Banner.IDLE
        TripAd.drop()
    }

    /**
     * The networks may use the interests of the person. Off until the person says so. Without it many networks have nothing
     * to show, so it is the first thing to look at when no ad comes.
     */
    fun personal(c: Context) = prefs(c).getBoolean(PERSONAL, false)
    fun personal(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(PERSONAL, on).apply()
        AppLog.i("ads: personal ${if (on) "allowed" else "not allowed"}", ui = false)
        // The ads that wait were chosen under the other answer.
        if (ready) runCatching { tellNetworks(on) }
        attempt++
        ad = null
        video = Video.IDLE
        banner = Banner.IDLE
        TripAd.drop()
    }

    /** Null: the person allowed ads before Adsterra was among the networks, and has not been asked about it. */
    fun adsterra(c: Context): Boolean? = prefs(c).run { if (contains(ADSTERRA)) getBoolean(ADSTERRA, false) else null }
    fun adsterra(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(ADSTERRA, on).apply()
        AppLog.i("ads: Adsterra ${if (on) "allowed" else "turned off"}", ui = false)
    }
    fun spareSaid(what: String) = AppLog.i("ads: banner · ${Adsterra.NAME} · $what", ui = false)

    private fun tellNetworks(personal: Boolean) {
        LevelPlayPrivacySettings.setGDPRConsent(personal)
        LevelPlayPrivacySettings.setCCPA(!personal) // "Do not sell" is the opposite of the consent.
    }

    enum class TestPage { OPENED, NEXT_START, NOT_YET }

    /**
     * LevelPlay's own page with every network of this app and a test ad from each, for the person who runs the ads. The
     * service has to know before its start that the page will be used, so the first tap may only prepare the next start.
     */
    fun openTestPage(host: Activity): TestPage {
        if (testable && ready) {
            prefs(host).edit().remove(TEST_PAGE).apply()
            LevelPlay.launchTestSuite(host.applicationContext)
            return TestPage.OPENED
        }
        prefs(host).edit().putBoolean(TEST_PAGE, true).apply()
        return if (testable) TestPage.NOT_YET else TestPage.NEXT_START
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Called again and again while the home page is in front. [wanted]: there is room for another video. */
    fun tick(c: Context, wanted: Boolean) {
        if (!allowed(c) || DriveReserve.showing) return
        val waited = SystemClock.elapsedRealtime() - since
        when (video) {
            Video.LOADING -> if (waited > ANSWER_MS) failed(c, "no answer", null, "")
            // An ad that waited too long is worth nothing any more.
            Video.READY -> if (ad?.isAdReady() != true) again()
            Video.NONE, Video.OFFLINE -> if (waited > AGAIN_MS) again()
            Video.IDLE -> if (!ready) start(c.applicationContext) else if (wanted) load(c.applicationContext)
        }
    }

    fun again() {
        if (video == Video.LOADING) return
        ad = null
        video = Video.IDLE
    }

    private fun waiting(): Int { video = Video.LOADING; since = SystemClock.elapsedRealtime(); return ++attempt }

    private fun start(app: Context) {
        val mine = waiting()
        try {
            AppInitializer.getInstance(app).initializeComponent(AdsSdkInitializer::class.java)
            tellNetworks(personal(app))
            if (prefs(app).getBoolean(TEST_PAGE, false)) { LevelPlay.setMetaData("is_test_suite", "enable"); testable = true }
            LevelPlay.init(app, LevelPlayInitRequest.Builder(APP_KEY).build(), object : LevelPlayInitListener {
                override fun onInitSuccess(configuration: LevelPlayConfiguration) = onMain {
                    AppLog.i("ads: started", ui = false)
                    ready = true
                    if (mine == attempt) video = Video.IDLE
                }
                override fun onInitFailed(error: LevelPlayInitError) = onMain { if (mine == attempt) failed(app, "start", error.errorCode, error.errorMessage) }
            })
        } catch (e: Exception) { failed(app, "start", null, e.toString()) }
    }

    private fun load(app: Context) {
        val mine = waiting()
        try {
            val item = LevelPlayRewardedAd(REWARDED)
            ad = item
            item.setListener(object : LevelPlayRewardedAdListener {
                private var paid = false
                override fun onAdLoaded(adInfo: LevelPlayAdInfo) = onMain {
                    if (mine == attempt && ad === item) { video = Video.READY; AppLog.i("ads: video ready · ${adInfo.adNetwork}", ui = false) }
                }
                override fun onAdLoadFailed(error: LevelPlayAdError) = onMain { if (mine == attempt) failed(app, "video", error.getErrorCode(), error.getErrorMessage()) }
                override fun onAdDisplayed(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdDisplayFailed(error: LevelPlayAdError, adInfo: LevelPlayAdInfo) = onMain {
                    finished()
                    failed(app, "showing", error.getErrorCode(), error.getErrorMessage())
                }
                // It may come after the video was closed, and it counts once.
                override fun onAdRewarded(reward: LevelPlayReward, adInfo: LevelPlayAdInfo) = onMain {
                    if (!paid) { paid = true; DriveReserve.addVideo(app) }
                }
                override fun onAdClosed(adInfo: LevelPlayAdInfo) = onMain { finished() }
                override fun onAdClicked(adInfo: LevelPlayAdInfo) = Unit
                override fun onAdInfoChanged(adInfo: LevelPlayAdInfo) = Unit
            })
            item.loadAd()
        } catch (e: Exception) { failed(app, "video", null, e.toString()) }
    }

    fun show(page: Activity) {
        val item = ad?.takeIf { video == Video.READY && it.isAdReady() } ?: return again()
        ad = null
        video = Video.IDLE
        covers()
        videoAt = shownAt
        try { item.showAd(page) } catch (e: Exception) { finished(); failed(page, "showing", null, e.toString()) }
    }

    /** An ad lies over the page from now on, until [finished]. */
    fun covers() { DriveReserve.showing = true; shownAt = SystemClock.elapsedRealtime() }
    /** How long ago a video was watched. Null: none since NewEra was started. */
    fun sinceVideo(): Long? = if (videoAt == 0L) null else SystemClock.elapsedRealtime() - videoAt

    /**
     * The home page is in front again since [resumedAt]. If the video did not say that it ended, or never came, it is over
     * all the same: otherwise no connection could start until NewEra is closed.
     */
    fun pageInFront(resumedAt: Long) {
        if (!DriveReserve.showing) return
        val now = SystemClock.elapsedRealtime()
        if (VideoEndPolicy.over(shownAt, resumedAt, now)) finished()
    }

    fun finished() { DriveReserve.showing = false }

    private fun failed(c: Context, stage: String, code: Int?, message: String) {
        ad = null
        attempt++
        since = SystemClock.elapsedRealtime()
        video = ReserveOfferPolicy.missing(code, online(c))
        note(stage, code, message)
    }

    fun bannerFailed(c: Context, code: Int?, message: String) {
        banner = if (ReserveOfferPolicy.missing(code, online(c)) == Video.OFFLINE) Banner.OFFLINE else Banner.NONE
        note("banner", code, message)
    }
    fun bannerAsked() { banner = Banner.LOADING; AppLog.i("ads: banner asked for", ui = false) }
    fun bannerReady(network: String) { banner = Banner.READY; AppLog.i("ads: banner ready · $network", ui = false) }
    /** It was taken away because the page was left for long, or the car came in. That is no answer of the service. */
    fun bannerGone() { if (banner == Banner.READY || banner == Banner.LOADING) banner = Banner.IDLE }

    /** The codes of the ad service stand in the log. On the page they would only look like a fault of NewEra. */
    fun note(stage: String, code: Int?, message: String) = AppLog.i("ads: " +
        listOfNotNull(stage, code?.toString(), ReserveOfferPolicy.clean(message).ifEmpty { null }).joinToString(" · "), ui = false)

    private fun online(c: Context): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    private fun onMain(work: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) work() else main.post(work) }
}

internal object VideoEndPolicy {
    private const val SETTLE_MS = 3_000L
    private const val OPEN_MS = 20_000L

    fun over(shownAt: Long, resumedAt: Long, now: Long) =
        if (resumedAt > shownAt) now - resumedAt > SETTLE_MS else now - shownAt > OPEN_MS
}
