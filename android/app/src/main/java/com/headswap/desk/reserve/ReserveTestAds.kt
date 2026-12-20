package com.headswap.desk.reserve

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.headswap.desk.BridgeService
import com.headswap.desk.CarLifeState
import com.startapp.sdk.adsbase.Ad
import com.startapp.sdk.adsbase.StartAppAd
import com.startapp.sdk.adsbase.StartAppSDK
import com.startapp.sdk.adsbase.adlisteners.AdDisplayListener
import com.startapp.sdk.adsbase.adlisteners.AdEventListener
import java.util.UUID

/** Direct Start.io rewarded video controller. All transitions run on the main thread.
 * Historical class name retained for compatibility with Reserve UI and tier access.
 */
class ReserveTestAds(
    private val activity: Activity,
    private val safeToShow: () -> Boolean,
    private val safeForPrivacy: () -> Boolean = safeToShow,
    private val onStatus: (String) -> Unit
) {
    private val testStore = ReserveTestStore(activity)
    private val localStore = LocalReserveStore(activity)
    private val preferences = activity.getSharedPreferences("startio_privacy_v1", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private var closed = false
    private var busy = false
    private var generation = 0L
    private var currentAd: StartAppAd? = null
    private var receipt: RewardReceipt? = null
    private var lease: String? = null
    private var dialog: AlertDialog? = null
    private val timeout = Runnable { if (busy && !closed) finish("Recharge timed out · try again", closeAd = true) }
    private val safetyMonitor = object : Runnable {
        override fun run() {
            if (!busy || closed || lease == null) return
            if (!transportSafe()) finish("Recharge cancelled · disconnect the car first", closeAd = true)
            else main.postDelayed(this, 250L)
        }
    }

    private fun remaining() = if (PRODUCTION_ENABLED) localStore.remainingSeconds() else testStore.remaining()
    private fun canRecharge() = if (PRODUCTION_ENABLED) localStore.canRecharge()
        else remaining() <= ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS
    private fun credit(id: String) = if (PRODUCTION_ENABLED) localStore.recordEarnedReward(id) else testStore.recordTestReward(id)
    private fun allowed() = preferences.getBoolean("allowed", false)
    private fun current(attempt: Long) = !closed && busy && generation == attempt
    private fun alive() = !closed && !activity.isFinishing && !activity.isDestroyed
    // During the SDK's own fullscreen Activity the host legitimately loses focus.
    private fun transportSafe() = alive() && runCatching {
        !BridgeService.alive && !CarLifeState.running &&
            activity.getSystemService(UsbManager::class.java).accessoryList.isNullOrEmpty() &&
            !activity.getSystemService(KeyguardManager::class.java).isDeviceLocked
    }.getOrDefault(false)
    private fun safe() = transportSafe() && activity.hasWindowFocus() && safeToShow()
    private fun privacySafe() = transportSafe() && activity.hasWindowFocus() && safeForPrivacy()
    fun isBusy() = busy
    fun cancel() {
        if (!busy || closed) return
        dialog?.dismiss()
        dialog = null
        finish(if (receipt?.credited == true) "Reserve recharged · all apps unlocked" else "Recharge cancelled", closeAd = true)
    }
    fun privacyOptionsRequired() = true

    private fun armTimeout(ms: Long = 60_000L) {
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, ms)
    }

    private fun finish(status: String, closeAd: Boolean = false) {
        main.removeCallbacks(timeout)
        main.removeCallbacks(safetyMonitor)
        generation++
        busy = false
        receipt?.cancel()
        receipt = null
        val ad = currentAd
        currentAd = null
        if (closeAd) runCatching { ad?.close() }
        lease?.let { ReserveAdLease.release(it) }
        lease = null
        if (!closed) onStatus(status)
    }

    fun close() {
        check(Looper.myLooper() == Looper.getMainLooper())
        closed = true
        dialog?.dismiss()
        dialog = null
        finish("", closeAd = true)
    }

    fun showPrivacyOptions() {
        if (busy || !privacySafe()) return
        busy = true
        val attempt = ++generation
        onStatus("Privacy options")
        privacyDialog(attempt, recharge = false)
    }

    private fun persistChoice(allow: Boolean): Boolean {
        val now = System.currentTimeMillis()
        if (!preferences.edit().putBoolean("allowed", allow).putLong("chosen_at", now).commit()) return false
        // Always decline personalized ads. Revocation prevents future app-initiated ad requests.
        if (initialized) runCatching { applyPrivacy(now) }
        return true
    }

    private fun privacyDialog(attempt: Long, recharge: Boolean) {
        if (!current(attempt) || !(if (recharge) safe() else privacySafe())) {
            finish("Privacy options unavailable")
            return
        }
        // This is separate from permission to personalize ads, which is always false.
        dialog = AlertDialog.Builder(activity)
            .setTitle("Advertising privacy")
            .setMessage("Reward videos are served by Start.io. Its SDK may process device identifiers, IP address, device and app information, approximate location and ad interactions, and share information with advertising partners. NewEra requests non-personalized ads and opts out of sale under the US privacy setting.\n\nYou can decline and continue using Maps and Phone. You can change this choice here at any time. Turning ads off stops new NewEra ad requests; an already initialized SDK may continue some processing until the app is restarted. Review the advertising privacy notice before choosing.")
            .setPositiveButton("Allow reward videos") { _, _ ->
                if (current(attempt)) {
                    if (!persistChoice(true)) finish("Privacy setting could not be saved")
                    else if (recharge) awaitReady(attempt) { load(attempt) }
                    else finish("Reward videos enabled")
                }
            }
            .setNegativeButton("Disable ads") { _, _ ->
                if (current(attempt)) finish(if (persistChoice(false)) "Reward videos disabled · Basic available" else "Privacy setting could not be saved")
            }
            .setNeutralButton("Privacy notice") { _, _ ->
                if (current(attempt)) {
                    finish("Review privacy · then choose Privacy options")
                    runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_URL))) }
                }
            }
            .setOnCancelListener { if (current(attempt)) finish("Privacy choice unchanged") }
            .create()
        dialog?.setOnDismissListener { dialog = null }
        dialog?.show()
    }

    fun rechargeWhenFocused() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (busy || closed || !alive()) return
        if (!canRecharge()) {
            onStatus(if (remaining() > ReservePolicy.CAPACITY_SECONDS - ReservePolicy.REWARD_SECONDS) "Reserve full" else "Reserve storage unavailable (LEDGER)")
            return
        }
        busy = true
        val attempt = ++generation
        onStatus("Preparing reward video")
        awaitReady(attempt) {
            if (allowed()) load(attempt) else privacyDialog(attempt, recharge = true)
        }
    }

    fun recharge() = rechargeWhenFocused()

    private fun awaitReady(attempt: Long, next: () -> Unit) {
        val deadline = SystemClock.elapsedRealtime() + 3_000L
        fun poll() {
            if (!current(attempt)) return
            if (!alive()) finish("Recharge cancelled", closeAd = true)
            else if (safe()) next()
            else if (SystemClock.elapsedRealtime() >= deadline)
                finish("Recharge unavailable · phone or connection not ready", closeAd = true)
            else main.postDelayed({ poll() }, 100L)
        }
        poll()
    }

    private fun applyPrivacy(timestamp: Long) {
        StartAppSDK.setUserConsent(activity, "pas", timestamp, false)
        StartAppSDK.getExtras(activity).edit().putString("IABUSPrivacy_String", "1YYN").apply()
    }

    private fun load(attempt: Long) {
        if (!current(attempt) || !safe() || !allowed() || !canRecharge()) {
            finish("Recharge cancelled")
            return
        }
        val id = UUID.randomUUID().toString()
        if (!ReserveAdLease.acquire(id)) {
            finish("A reward video is already in progress")
            return
        }
        lease = id
        receipt = RewardReceipt()
        armTimeout()
        main.post(safetyMonitor)
        onStatus(if (PRODUCTION_ENABLED) "Loading reward video" else "Loading test video")
        try {
            // The manifest removes automatic SDK initialization; no SDK request without opt-in.
            if (!initialized) {
                StartAppSDK.init(activity, APP_ID, false)
                StartAppAd.disableSplash()
                StartAppSDK.setTestAdsEnabled(!PRODUCTION_ENABLED)
                applyPrivacy(preferences.getLong("chosen_at", System.currentTimeMillis()))
                initialized = true
            } else {
                applyPrivacy(preferences.getLong("chosen_at", System.currentTimeMillis()))
            }
            val ad = StartAppAd(activity)
            currentAd = ad
            ad.loadAd(StartAppAd.AdMode.REWARDED_VIDEO, object : AdEventListener {
                override fun onReceiveAd(loaded: Ad) {
                    main.post { if (current(attempt)) awaitReady(attempt) { show(attempt, id, ad) } }
                }
                override fun onFailedToReceiveAd(failed: Ad?) {
                    main.post {
                        if (current(attempt)) {
                            val failure = AdIntegrity.classify(failed?.errorMessage)
                            Log.w(TAG, "Start.io load failed: ${failure.name}")
                            finish(failure.message)
                        }
                    }
                }
            })
        } catch (error: RuntimeException) {
            Log.w(TAG, "Start.io load failed: ${error.javaClass.simpleName}")
            if (current(attempt)) finish("Video temporarily unavailable (START-LOAD)", closeAd = true)
        }
    }

    private fun show(attempt: Long, id: String, ad: StartAppAd) {
        if (!current(attempt)) return
        if (!safe() || !allowed() || !canRecharge()) {
            finish("Recharge cancelled", closeAd = true)
            return
        }
        val reward = receipt ?: return finish("Reward unavailable")
        if (!reward.beginShow()) return
        armTimeout(240_000L)
        try {
            ad.setVideoListener {
                main.post {
                    if (current(attempt) && allowed() && transportSafe()) {
                        reward.complete { credit(id) }
                        if (reward.credited) onStatus("Reserve recharged · all apps unlocked")
                    }
                }
            }
            onStatus("Reward video playing")
            val shown = ad.showAd(object : AdDisplayListener {
                override fun adDisplayed(shown: Ad) {}
                override fun adClicked(clicked: Ad) {}
                override fun adNotDisplayed(failed: Ad) {
                    main.post { if (current(attempt)) finish("Video unavailable (START-SHOW)", closeAd = true) }
                }
                override fun adHidden(hidden: Ad) {
                    // Never reward dismissal. A short grace window accepts an already queued
                    // completion event for this exact attempt, then invalidates all callbacks.
                    main.postDelayed({
                        if (current(attempt)) finish(when {
                            reward.credited -> "Reserve recharged · all apps unlocked"
                            reward.attempted -> "Reward storage failed (LEDGER)"
                            else -> "Video closed · no reward recorded"
                        })
                    }, 500L)
                }
            })
            if (!shown && current(attempt)) finish("Video unavailable (START-SHOW)", closeAd = true)
        } catch (error: RuntimeException) {
            Log.w(TAG, "Start.io show failed: ${error.javaClass.simpleName}")
            if (current(attempt)) finish("Video unavailable (START-SHOW)", closeAd = true)
        }
    }

    companion object {
        internal val PRODUCTION_ENABLED = com.headswap.desk.BuildConfig.RESERVE_PRODUCTION_ADS
        private const val APP_ID = "211757064"
        private const val TAG = "DriveReserveAds"
        private const val PRIVACY_URL = "https://github.com/hp8crn9vmd-code/NewEra/blob/main/docs/ADVERTISING_PRIVACY.md"
        // Only read/write on the main thread, after explicit consent.
        private var initialized = false
    }
}
