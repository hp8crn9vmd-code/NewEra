package com.headswap.desk.reserve

import android.app.Activity
import android.os.Handler
import android.os.Looper
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

/**
 * Google AdMob boundary; NewEra's own consent, safety and reward accounting belong to the caller.
 * Only called on the main thread, and only after the user allowed reward videos.
 * The app ID (in the manifest) and unit IDs are public publisher identifiers, not secrets.
 */
internal object AdMobRewardEngine {
    const val SDK_VERSION = "25.6.0"
    const val PRODUCTION_UNIT = "ca-app-pub-3607960472847022/7531375076"
    /** Google's public sample rewarded unit: always test ads, no revenue. */
    const val TEST_UNIT = "ca-app-pub-3940256099942544/5224354917"

    private const val CODE_NETWORK = 2
    private const val CODE_NO_FILL = 3
    private const val UMP_CONFIGURATION = 3

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private enum class State { NOT_STARTED, WAITING, READY }
    private var state = State.NOT_STARTED
    private val waiting = mutableListOf<() -> Unit>()

    fun unit(production: Boolean) = if (production) PRODUCTION_UNIT else TEST_UNIT

    private fun consent(activity: Activity) = UserMessagingPlatform.getConsentInformation(activity)

    /** Google decides by region whether its own consent form applies. [done] receives null or a short error. */
    fun updateConsent(activity: Activity, done: (String?) -> Unit) {
        consent(activity).requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(),
            { main.post { done(null) } },
            { error -> main.post { done(consentError(error.errorCode, error.message)) } })
    }

    fun showConsentFormIfRequired(activity: Activity, done: (String?) -> Unit) =
        UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
            main.post { done(error?.let { consentError(it.errorCode, it.message) }) }
        }

    /** Google's form is the only authority here: when this is false, no AdMob request is made. */
    fun canRequestAds(activity: Activity) = consent(activity).canRequestAds()

    fun privacyFormRequired(activity: Activity) = consent(activity).privacyOptionsRequirementStatus ==
        ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    fun showPrivacyForm(activity: Activity, done: () -> Unit) =
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { main.post { done() } }

    fun initialize(activity: Activity, done: () -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (state == State.READY) return done()
        waiting += done
        if (state == State.WAITING) return
        state = State.WAITING
        try {
            MobileAds.initialize(activity.applicationContext) {
                main.post {
                    state = State.READY
                    val callbacks = waiting.toList()
                    waiting.clear()
                    callbacks.forEach { it() }
                }
            }
        } catch (error: RuntimeException) {
            state = State.NOT_STARTED
            waiting.clear()
            throw error
        }
    }

    fun load(activity: Activity, production: Boolean, callback: RewardedAdLoadCallback) =
        RewardedAd.load(activity, unit(production), AdRequest.Builder().build(), callback)

    fun loadError(error: LoadAdError): String = describe(error.code, error.message)

    internal fun describe(code: Int, message: String?): String {
        val name = when (code) {
            CODE_NO_FILL -> "NO_FILL"
            CODE_NETWORK -> "NETWORK"
            1 -> "INVALID_REQUEST"
            0 -> "INTERNAL"
            else -> "ERROR"
        }
        return "No video · $name ($code)" +
            (AdIntegrity.diagnosticHint(message)?.let { " · AdMob says: $it" } ?: "")
    }

    internal fun consentError(code: Int, message: String?): String =
        (if (code == UMP_CONFIGURATION) "Google consent message not set up in AdMob (UMP-3)"
        else "Google consent check failed (UMP-$code)") +
            (AdIntegrity.diagnosticHint(message)?.let { " · $it" } ?: "")
}
