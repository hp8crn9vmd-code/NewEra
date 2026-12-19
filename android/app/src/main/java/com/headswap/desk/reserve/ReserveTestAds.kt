package com.headswap.desk.reserve

import android.app.Activity
import android.os.Looper
import android.os.Handler
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import java.util.UUID

/**
 * Test-only controller. All calls and callbacks run on the main thread.
 * The host must supply a conservative, live phone/connection safety predicate.
 * Production path is compiled but disabled pending acceptance tests.
 */
class ReserveTestAds(
    private val activity: Activity,
    private val safeToShow: () -> Boolean,
    private val onStatus: (String) -> Unit
) {
    private val testStore = ReserveTestStore(activity)
    private val localStore = LocalReserveStore(activity)
    private fun remaining() = if (PRODUCTION_ENABLED) localStore.remainingSeconds() else testStore.remaining()
    private fun canRecharge() = if (PRODUCTION_ENABLED) localStore.canRecharge() else remaining() <= ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS
    private fun credit(id: String) = if (PRODUCTION_ENABLED) localStore.recordEarnedReward(id) else testStore.recordTestReward(id)
    fun isBusy(): Boolean = busy
    private val consent = UserMessagingPlatform.getConsentInformation(activity)
    private var busy = false
    private var closed = false
    private val main = Handler(Looper.getMainLooper())
    private var generation = 0L
    private val timeout = Runnable { if (busy && !closed) finish("Recharge timed out") }
    private fun current(attempt: Long) = !closed && busy && generation == attempt

    private fun safe(): Boolean =
        !closed && !activity.isFinishing && !activity.isDestroyed &&
            activity.hasWindowFocus() && safeToShow()

    private fun finish(status: String) {
        main.removeCallbacks(timeout)
        generation++
        busy = false
        if (!closed) onStatus(status)
    }

    fun close() {
        check(Looper.myLooper() == Looper.getMainLooper())
        closed = true
        generation++
        busy = false
        main.removeCallbacks(timeout)
    }

    fun privacyOptionsRequired(): Boolean =
        consent.privacyOptionsRequirementStatus ==
            com.google.android.ump.ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun showPrivacyOptions() {
        if (busy || !safe()) return
        busy = true
        val attempt = ++generation
        onStatus("Privacy options")
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (current(attempt)) finish(if (error == null) "Privacy settings updated" else "Privacy options unavailable")
        }
    }

    fun rechargeWhenFocused() {
        val deadline = android.os.SystemClock.elapsedRealtime() + 3000L
        fun attempt() {
            if (closed || busy) return
            if (safe()) recharge()
            else if (android.os.SystemClock.elapsedRealtime() < deadline) main.postDelayed({ attempt() }, 100L)
            else onStatus("Recharge unavailable: phone or connection not ready")
        }
        attempt()
    }

    fun recharge() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (busy || closed) return
        if (!safe()) { onStatus("Recharge unavailable"); return }
        if (!canRecharge()) {
            onStatus("Reserve full"); return
        }
        busy = true
        val attempt = ++generation
        main.postDelayed(timeout, 60_000L)
        onStatus("Checking privacy settings")
        consent.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            if (!current(attempt)) Unit
            else if (!safe()) finish("Recharge cancelled")
            else {
                main.removeCallbacks(timeout)
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                if (!current(attempt)) Unit
                else if (error != null || !consent.canRequestAds()) finish("Privacy consent unavailable")
                else {
                    main.postDelayed(timeout, 60_000L)
                    awaitFocus(attempt)
                }
                }
            }
        }, { if (current(attempt)) finish("Privacy check unavailable") })
    }

    private fun awaitFocus(attempt: Long) {
        if (!current(attempt)) return
        if (safe()) initialize(attempt)
        else main.postDelayed({ awaitFocus(attempt) }, 100L)
    }

    private fun initialize(attempt: Long) {
        MobileAds.initialize(activity) {
            activity.runOnUiThread {
                if (!current(attempt)) Unit
                else if (!safe() || !consent.canRequestAds()) finish("Recharge cancelled")
                else load(attempt)
            }
        }
    }

    private fun load(attempt: Long) {
        onStatus(if (PRODUCTION_ENABLED) "Loading reward video" else "Loading test video")
        RewardedAd.load(activity, if (PRODUCTION_ENABLED) PRODUCTION_UNIT else TEST_UNIT, AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdFailedToLoad(error: LoadAdError) {
                    if (current(attempt)) finish(AdIntegrity.classify(error.domain, error.code).message)
                }
                override fun onAdLoaded(ad: RewardedAd) {
                    if (!current(attempt)) return
                    if (!safe() || !consent.canRequestAds() ||
                        !canRecharge()) {
                        finish("Recharge cancelled"); return
                    }
                    main.removeCallbacks(timeout)
                    val requestId = UUID.randomUUID().toString()
                    var credited = false
                    ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                        override fun onAdDismissedFullScreenContent() {
                            if (current(attempt)) finish(if (credited) "Reserve recharged" else "No reward recorded")
                        }
                        override fun onAdFailedToShowFullScreenContent(error: AdError) {
                            if (current(attempt)) finish("Video unavailable")
                        }
                    }
                    ad.show(activity) {
                        if (!credited) {
                            credited = credit(requestId)
                        }
                    }
                }
            })
    }

    companion object {
        internal const val PRODUCTION_ENABLED = false
        private const val PRODUCTION_UNIT = "ca-app-pub-3607960472847022/7531375076"
        private const val TEST_UNIT = "ca-app-pub-3940256099942544/5224354917"
    }
}
