package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import com.headswap.desk.dex.DexSetupActivity
import com.unity3d.ads.BannerAd
import com.unity3d.ads.BannerConfiguration
import com.unity3d.ads.BannerShowListener
import com.unity3d.ads.BannerSize
import com.unity3d.ads.InitializationConfiguration
import com.unity3d.ads.InitializationListener
import com.unity3d.ads.LoadConfiguration
import com.unity3d.ads.LoadListener
import com.unity3d.ads.RewardedAd
import com.unity3d.ads.UnityAds
import com.unity3d.ads.UnityAdsError
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The demo app of LevelPlay fills from its own network only, but most ads of NewEra come from Unity's. This asks that one
 * directly, with the same calls its adapter makes: as Unity's public sample game and in test mode, so nothing is counted.
 */
object UnityAdsProbe {
    private const val SAMPLE_GAME = "14851"

    @JvmStatic fun run(probe: Instrumentation) {
        val result = Bundle()
        try {
            check(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish") { "Only for a disposable emulator" }
            val started = CountDownLatch(1)
            var answer = "no answer"
            probe.runOnMainSync {
                UnityAds.initialize(InitializationConfiguration.Builder(SAMPLE_GAME).withContext(probe.targetContext.applicationContext).withTestMode(true).build(),
                    InitializationListener { error -> answer = error?.let { "${it.code} ${it.message}" } ?: "started"; started.countDown() })
            }
            started.await(60, TimeUnit.SECONDS)
            check(answer == "started") { answer }
            result.putString("video", listOf("rewardedVideo", "video").joinToString("; ") { "$it ${video(probe, it)}" })
            result.putString("banner", listOf("banner", "bannerads").joinToString("; ") { "$it ${banner(probe, it)}" })
            result.putString("unity-ads", "PASS started")
        } catch (failure: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(failure))
        }
        probe.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    private fun video(probe: Instrumentation, placement: String): String {
        val answered = CountDownLatch(1)
        var answer = "no answer"
        probe.runOnMainSync {
            RewardedAd.load(LoadConfiguration.Builder(placement).build(), LoadListener { ad, error ->
                answer = if (ad != null) "loaded" else "none: ${error?.code} ${error?.message}"
                answered.countDown()
            })
        }
        answered.await(35, TimeUnit.SECONDS)
        return answer
    }

    private fun banner(probe: Instrumentation, placement: String): String {
        val page = probe.startActivitySync(Intent(probe.targetContext, DexSetupActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        val answered = CountDownLatch(1)
        var answer = "no answer"
        var banner: BannerAd? = null
        try {
            probe.runOnMainSync {
                BannerAd.load(BannerConfiguration.Builder(placement, BannerSize(320, 50), object : BannerShowListener {
                    override fun onImpression(banner: BannerAd) = Unit
                    override fun onClicked(banner: BannerAd) = Unit
                    override fun onFailedToShow(banner: BannerAd, error: UnityAdsError) { answer = "not shown: ${error.code} ${error.message}" }
                }).build(), LoadListener { ad, error ->
                    banner = ad
                    answer = if (ad != null) "loaded" else "none: ${error?.code} ${error?.message}"
                    answered.countDown()
                })
            }
            answered.await(35, TimeUnit.SECONDS)
            banner?.let { ad ->
                probe.runOnMainSync {
                    val density = page.resources.displayMetrics.density
                    page.setContentView(FrameLayout(page).apply {
                        addView(ad.view, FrameLayout.LayoutParams((320 * density).toInt(), (50 * density).toInt(), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
                    })
                }
                Thread.sleep(3_000)
                probe.runOnMainSync {
                    check(ad.view.isShown && ad.view.height > 0) { "$placement loaded, but its place stayed empty" }
                    answer += ", ${ad.view.width} x ${ad.view.height} on the page"
                }
            }
        } finally {
            probe.runOnMainSync { page.finish() }
        }
        return answer
    }
}
