package com.headswap.desk.reserve

import android.app.Activity
import android.os.Looper
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.FormError
import com.google.android.ump.UserMessagingPlatform
import java.util.UUID

/**
 * Reward controller. SDK calls and state transitions run on the main thread.
 * The host must supply a conservative, live phone/connection safety predicate.
 * Build-time selection keeps sample and production units and ledgers separate.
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
    private val timeout = Runnable { if (busy && !closed) finish("Recharge timed out · try again") }
    private fun current(attempt: Long) = !closed && busy && generation == attempt
    private fun alive() = !closed && !activity.isFinishing && !activity.isDestroyed

    private fun safe(): Boolean = alive() && activity.hasWindowFocus() && safeToShow()

    private fun armTimeout(duration: Long = 60_000L) {
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, duration)
    }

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

    private fun logConsent(stage: String, error: FormError) {
        // Log only SDK stage/code, never consent strings, advertising IDs or network contents.
        Log.w(TAG, "UMP $stage failed; code=${error.errorCode}")
    }

    fun showPrivacyOptions() {
        if (busy || !safe()) return
        busy = true
        val attempt = ++generation
        onStatus("Privacy options")
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (current(attempt)) {
                if (error != null) logConsent("options", error)
                finish(if (error == null) "Privacy settings updated" else AdIntegrity.privacyMessage(error.errorCode))
            }
        }
    }

    /**
     * Claim the attempt immediately; only advance once the phone is active, focused
     * and still disconnected. Short focus loss while a dialog closes is not an ad failure.
     */
    fun rechargeWhenFocused() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (busy || !alive()) return
        if (!canRecharge()) {
            onStatus(if (remaining() > ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS) "Reserve full" else "Reserve storage unavailable (LEDGER)")
            return
        }
        busy = true
        val attempt = ++generation
        onStatus("Preparing reward video")
        awaitReady(attempt) { requestConsent(attempt) }
    }

    fun recharge() = rechargeWhenFocused()

    private fun awaitReady(attempt: Long, next: () -> Unit) {
        val deadline = SystemClock.elapsedRealtime() + 3_000L
        fun poll() {
            if (!current(attempt)) return
            if (!alive()) finish("Recharge cancelled")
            else if (safe()) next()
            else if (SystemClock.elapsedRealtime() >= deadline)
                finish("Recharge unavailable · phone or connection not ready")
            else main.postDelayed({ poll() }, 100L)
        }
        poll()
    }

    private fun requestConsent(attempt: Long) {
        armTimeout()
        onStatus("Checking privacy settings")
        consent.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
            if (current(attempt)) {
                awaitReady(attempt) {
                    // Do not time out while the user is reading and choosing consent options.
                    main.removeCallbacks(timeout)
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                        if (current(attempt)) afterConsent(attempt, "form", error)
                    }
                }
            }
        }, { error ->
            if (current(attempt)) afterConsent(attempt, "update", error)
        })
    }

    private fun afterConsent(attempt: Long, stage: String, error: FormError?) {
        if (!current(attempt)) return
        if (error != null) logConsent(stage, error)
        // A failed update/form may leave valid consent from a previous session.
        // UMP remains the authority: never request ads if canRequestAds() is false.
        if (!consent.canRequestAds()) {
            finish(if (error != null) AdIntegrity.privacyMessage(error.errorCode) else "Privacy consent unavailable")
            return
        }
        armTimeout()
        awaitReady(attempt) { initialize(attempt) }
    }

    private fun initialize(attempt: Long) {
        if (!consent.canRequestAds()) {
            finish("Privacy consent unavailable")
            return
        }
        onStatus("Preparing ad service")
        MobileAds.initialize(activity) {
            activity.runOnUiThread {
                if (current(attempt)) awaitReady(attempt) {
                    if (consent.canRequestAds()) load(attempt)
                    else finish("Privacy consent unavailable")
                }
            }
        }
    }

    private fun load(attempt: Long) {
        armTimeout()
        onStatus(if (PRODUCTION_ENABLED) "Loading reward video" else "Loading test video")
        RewardedAd.load(activity, if (PRODUCTION_ENABLED) PRODUCTION_UNIT else TEST_UNIT, AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdFailedToLoad(error: LoadAdError) {
                    if (current(attempt)) {
                        Log.w(TAG, "Ad load failed; domain=${error.domain}, code=${error.code}")
                        finish("${AdIntegrity.classify(error.domain, error.code).message} (AD-${error.code})")
                    }
                }
                override fun onAdLoaded(ad: RewardedAd) {
                    if (current(attempt)) awaitReady(attempt) { show(attempt, ad) }
                }
            })
    }

    private fun show(attempt: Long, ad: RewardedAd) {
        if (!current(attempt)) return
        if (!safe() || !consent.canRequestAds() || !canRecharge()) {
            finish("Recharge cancelled")
            return
        }
        if (PRODUCTION_ENABLED && (ad.rewardItem.amount != 12 || !ad.rewardItem.type.equals("Access Hours", ignoreCase = true))) {
            finish("Reward unit configuration mismatch (AD-REWARD)")
            return
        }
        main.removeCallbacks(timeout)
        val requestId = UUID.randomUUID().toString()
        var creditAttempted = false
        var credited = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                if (current(attempt)) finish(if (credited) "Reserve recharged · all apps unlocked" else if (creditAttempted) "Reward storage failed (LEDGER)" else "No reward recorded")
            }
            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                if (current(attempt)) {
                    Log.w(TAG, "Ad show failed; domain=${error.domain}, code=${error.code}")
                    finish("Video unavailable (SHOW-${error.code})")
                }
            }
        }
        onStatus("Reward video playing")
        try {
            ad.show(activity) {
                if (!creditAttempted) {
                    creditAttempted = true
                    credited = credit(requestId)
                    if (!closed && !current(attempt) && credited) onStatus("Reserve recharged · all apps unlocked")
                }
            }
        } catch (error: RuntimeException) {
            Log.w(TAG, "Ad show threw ${error.javaClass.simpleName}")
            if (current(attempt)) finish("Video unavailable (SHOW)")
        }
    }

    companion object {
        internal val PRODUCTION_ENABLED = com.headswap.desk.BuildConfig.RESERVE_PRODUCTION_ADS
        private const val TAG = "DriveReserveAds"
        private const val PRODUCTION_UNIT = "ca-app-pub-3607960472847022/7531375076"
        private const val TEST_UNIT = "ca-app-pub-3940256099942544/5224354917"
    }
}
