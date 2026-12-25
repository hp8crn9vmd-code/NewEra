package com.headswap.desk.reserve

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.inmobi.ads.InMobiInterstitial
import com.inmobi.ads.listeners.InterstitialAdEventListener
import com.inmobi.sdk.InMobiSdk
import com.inmobi.sdk.SdkInitializationListener
import org.json.JSONObject

/**
 * InMobi SDK boundary; consent, safety and reward accounting belong to the caller.
 * Only called on the main thread, and only after the user allowed reward videos.
 * The account ID and placement ID are public publisher identifiers, not secrets.
 */
internal object InMobiRewardEngine {
    const val SDK_VERSION = "11.6.0"
    const val ACCOUNT_ID = "32bf86e77de9411ca2648b95c3d77449"
    const val PLACEMENT_ID = 10000947115L
    // Test or live ads are chosen in the InMobi dashboard (placement Test Mode), not in this code.
    val ENABLED = ACCOUNT_ID.length == 32

    enum class State { NOT_STARTED, WAITING, READY, FAILED }
    var state = State.NOT_STARTED
        private set
    /** Category or class name only; never the account ID or raw SDK payloads. */
    var lastError: String? = null
        private set
    private val waiting = mutableListOf<(String?) -> Unit>()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** [done] receives null when ready, otherwise a short local error description. */
    fun initialize(context: Context, done: (String?) -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        when (state) {
            State.READY -> return done(null)
            State.WAITING -> { waiting += done; return }
            // A failed start may be network related: unlike Start.io, InMobi allows calling init again.
            State.NOT_STARTED, State.FAILED -> Unit
        }
        state = State.WAITING
        waiting += done
        try {
            // Only reached after explicit opt-in. GDPR applicability is left to InMobi (not claimed either way).
            val consent = JSONObject().put(InMobiSdk.IM_GDPR_CONSENT_AVAILABLE, true)
            // Detailed InMobi log lines, read back only by this app for the local Ad diagnostics (SdkLogTail).
            runCatching { InMobiSdk.setLogLevel(InMobiSdk.LogLevel.DEBUG) }
            // A Kotlin interface, not a fun interface: no SAM lambda.
            InMobiSdk.init(context.applicationContext, ACCOUNT_ID, consent, object : SdkInitializationListener {
                override fun onInitializationComplete(error: Error?) {
                    main.post { settle(error?.let { describe(it) }) }
                }
            })
        } catch (error: RuntimeException) {
            settle(error.javaClass.simpleName)
        }
    }

    private fun settle(error: String?) {
        if (state != State.WAITING) return
        state = if (error == null) State.READY else State.FAILED
        lastError = error
        val callbacks = waiting.toList()
        waiting.clear()
        callbacks.forEach { it(error) }
    }

    /** Revocation: stop personalised processing by an SDK that already started in this process. */
    fun revokeConsent() {
        if (state != State.READY) return
        runCatching { InMobiSdk.updateGDPRConsent(JSONObject().put(InMobiSdk.IM_GDPR_CONSENT_AVAILABLE, false)) }
    }

    fun create(activity: Activity, listener: InterstitialAdEventListener) =
        InMobiInterstitial(activity, PLACEMENT_ID, listener)

    private fun describe(error: Throwable): String =
        AdIntegrity.diagnosticHint(error.message) ?: error.javaClass.simpleName
}
