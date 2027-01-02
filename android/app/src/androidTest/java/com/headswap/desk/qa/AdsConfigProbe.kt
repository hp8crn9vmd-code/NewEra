package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.widget.FrameLayout
import androidx.startup.AppInitializer
import com.headswap.desk.dex.DexSetupActivity
import com.headswap.desk.reserve.PhoneAds
import com.headswap.desk.reserve.TripAd
import com.unity3d.mediation.LevelPlay
import com.unity3d.mediation.LevelPlayAdError
import com.unity3d.mediation.LevelPlayAdInfo
import com.unity3d.mediation.LevelPlayAdSize
import com.unity3d.mediation.LevelPlayConfiguration
import com.unity3d.mediation.LevelPlayInitError
import com.unity3d.mediation.LevelPlayInitListener
import com.unity3d.mediation.LevelPlayInitRequest
import com.unity3d.mediation.LevelPlayPrivacySettings
import com.unity3d.mediation.banner.LevelPlayBannerAdView
import com.unity3d.mediation.banner.LevelPlayBannerAdViewListener
import com.unity3d.mediation.interstitial.LevelPlayInterstitialAd
import com.unity3d.mediation.interstitial.LevelPlayInterstitialAdListener
import com.unity3d.services.core.configuration.AdsSdkInitializer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Which networks the account of NewEra asks for a banner, and what each of them answers, in the words of LevelPlay's own
 * debug log. A network whose adapter is not part of the app never shows an ad, and nothing on the phone says so. One
 * banner is asked for on the home page of NewEra, as the app does it: without a page Unity Ads fails before it asks
 * anybody. First without and then with personal ads, because that decides how many networks answer. Run by hand, not with
 * the others, and on one version of Android only.
 */
object AdsConfigProbe {
    private val telling = Regex("(?i)adapter|network|provider|waterfall|instance|auction|inmobi|adster|unityads|ironsource|error|fail")
    private val tags = Regex("(?i)ironsource|levelplay|mediation|unityads|inmobi|adster|IntegrationHelper")

    @JvmStatic fun run(probe: Instrumentation) {
        val result = Bundle()
        try {
            check(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish") { "Only for a disposable emulator" }
            if (Build.VERSION.SDK_INT != 35) {
                result.putString("ads-config", "NOT_RUN: Android 15 only")
                probe.finish(Activity.RESULT_OK, result)
                return
            }
            val app = probe.targetContext.applicationContext
            val started = CountDownLatch(1)
            var start = "no answer"
            result.putString("heldBefore", ProviderHold.of(probe.uiAutomation))
            val page = probe.startActivitySync(Intent(app, DexSetupActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            probe.runOnMainSync {
                AppInitializer.getInstance(app).initializeComponent(AdsSdkInitializer::class.java)
                LevelPlay.setAdaptersDebug(true)
                LevelPlay.init(app, LevelPlayInitRequest.Builder(PhoneAds.APP_KEY).build(), object : LevelPlayInitListener {
                    override fun onInitSuccess(configuration: LevelPlayConfiguration) { start = "started"; started.countDown() }
                    override fun onInitFailed(error: LevelPlayInitError) { start = "${error.errorCode} ${error.errorMessage}"; started.countDown() }
                })
            }
            started.await(60, TimeUnit.SECONDS)
            result.putString("start", start)
            // LevelPlay's own look at the adapters in the app and their versions.
            probe.runOnMainSync { LevelPlay.validateIntegration(app) }
            if (start == "started") for (personal in listOf(false, true)) {
                probe.runOnMainSync { LevelPlayPrivacySettings.setGDPRConsent(personal); LevelPlayPrivacySettings.setCCPA(!personal) }
                val kind = if (personal) "personal" else "general"
                result.putString("banner-$kind", (1..3).joinToString("; ") { if (it > 1) Thread.sleep(3_000); banner(probe, page) })
                result.putString("full-screen-$kind", fullScreen(probe))
                result.putString("held-$kind", ProviderHold.of(probe.uiAutomation))
                log().forEachIndexed { index, line -> result.putString("$kind%03d".format(index), line) }
                probe.waitForIdleSync()
            }
            probe.runOnMainSync { page.finish() }
            Thread.sleep(2_000)
            result.putString("networks", networks())
        } catch (failure: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(failure))
        }
        probe.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    private fun banner(probe: Instrumentation, page: Activity): String {
        val answered = CountDownLatch(1)
        var answer = "no answer"
        var view: LevelPlayBannerAdView? = null
        probe.runOnMainSync {
            view = LevelPlayBannerAdView(page, PhoneAds.BANNER, LevelPlayBannerAdView.Config.Builder().setAdSize(LevelPlayAdSize.BANNER).build()).apply {
                setBannerListener(object : LevelPlayBannerAdViewListener {
                    override fun onAdLoaded(adInfo: LevelPlayAdInfo) { answer = "came from ${adInfo.adNetwork}"; answered.countDown() }
                    override fun onAdLoadFailed(error: LevelPlayAdError) { answer = "none: ${error.getErrorCode()} ${error.getErrorMessage()}"; answered.countDown() }
                })
            }
            val density = page.resources.displayMetrics.density
            page.addContentView(checkNotNull(view), FrameLayout.LayoutParams((320 * density).toInt(), (50 * density).toInt(), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
            view?.loadAd()
        }
        answered.await(60, TimeUnit.SECONDS)
        if (answer.startsWith("came")) { Thread.sleep(3_000); probe.runOnMainSync { answer += ", ${view?.width} x ${view?.height}, seen=${view?.isShown}" } }
        probe.runOnMainSync { view?.destroy(); (view?.parent as? android.view.ViewGroup)?.removeView(view) }
        return answer
    }

    /** Only asked for, never shown: what counts is whether the account knows the ad unit and which network answers. */
    private fun fullScreen(probe: Instrumentation): String {
        val answered = CountDownLatch(1)
        var answer = "no answer"
        probe.runOnMainSync {
            LevelPlayInterstitialAd(TripAd.UNIT).apply {
                setListener(object : LevelPlayInterstitialAdListener {
                    override fun onAdLoaded(adInfo: LevelPlayAdInfo) { answer = "came from ${adInfo.adNetwork}"; answered.countDown() }
                    override fun onAdLoadFailed(error: LevelPlayAdError) { answer = "none: ${error.getErrorCode()} ${error.getErrorMessage()}"; answered.countDown() }
                    override fun onAdDisplayed(adInfo: LevelPlayAdInfo) = Unit
                })
                loadAd()
            }
        }
        answered.await(60, TimeUnit.SECONDS)
        return answer
    }

    /**
     * The networks that the account of NewEra has for this app, as LevelPlay received them, and for which kinds of ads.
     * Names only, no keys. LevelPlay has no function for it, so this reads its own list: the class is the one of 9.8.0.
     */
    private fun networks(): String = runCatching {
        val holder = Class.forName("com.ironsource.de")
        val one = holder.declaredMethods.first { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType == holder }
            .apply { isAccessible = true }.invoke(null)
        val all = holder.declaredMethods.first { it.parameterCount == 0 && java.util.Map::class.java.isAssignableFrom(it.returnType) }
            .apply { isAccessible = true }.invoke(one) as Map<*, *>
        all.values.filterIsInstance<com.ironsource.mediationsdk.model.NetworkSettings>().joinToString("; ") {
            fun keys(settings: org.json.JSONObject?) = settings?.keys()?.asSequence()?.toList().orEmpty().joinToString(",")
            "${it.providerInstanceName} (${it.providerTypeForReflection}): app[${keys(it.applicationSettings)}] banner[${keys(it.bannerSettings)}] full[${keys(it.interstitialSettings)}] video[${keys(it.rewardedVideoSettings)}]"
        }.ifEmpty { "none" }
    }.getOrElse { "not readable: $it" }

    /** Without addresses and long identifiers: the log of the check is public. */
    private fun log(): List<String> = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "tag", "--pid=${Process.myPid()}")).inputStream
        .bufferedReader().readLines().filter { tags.containsMatchIn(it.substringBefore(':')) && telling.containsMatchIn(it) }
        .map { line -> line.replace(Regex("https?://\\S+"), "…").replace(Regex("[0-9A-Fa-f-]{20,}|[0-9A-Za-z+/=_-]{40,}"), "…").replace("error=", "error:").take(420) }
        .distinct().takeLast(160)
}
