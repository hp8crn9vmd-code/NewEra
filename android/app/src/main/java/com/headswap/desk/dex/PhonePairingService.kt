package com.headswap.desk.dex

import carlife.phone.protocol.*
import carlife.phone.security.HuAuth
import carlife.phone.session.Handshake
import carlife.phone.session.ProtocolHandshake
import carlife.phone.session.OutCmd

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.headswap.desk.AppLog
import com.headswap.desk.BridgeService
import com.headswap.desk.BrandArtwork
import com.headswap.desk.R
import com.headswap.desk.StayAwake
import kotlinx.coroutines.runBlocking
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.Executors

/** The code is transient. A notification reply never carries an address, command or requested permission. */
internal object PairingReplyPolicy {
    fun code(value: CharSequence?): String? = value?.toString()?.filterNot(Char::isWhitespace)
        ?.takeIf { it.length == 6 && it.all { c -> c in '0'..'9' } }
    fun accepts(expected: String?, actual: String?, waiting: Boolean): Boolean =
        waiting && !expected.isNullOrEmpty() && expected == actual
}

internal enum class PairingNotificationBlock { APP, PROGRESS_CHANNEL, CODE_CHANNEL }

internal object PairingNotificationPolicy {
    /** A missing channel will be created by the service; an existing user-blocked channel stays blocked. */
    fun block(appAllowed: Boolean, progressImportance: Int?, codeImportance: Int?, needsCode: Boolean): PairingNotificationBlock? = when {
        !appAllowed -> PairingNotificationBlock.APP
        progressImportance == NotificationManager.IMPORTANCE_NONE -> PairingNotificationBlock.PROGRESS_CHANNEL
        needsCode && codeImportance == NotificationManager.IMPORTANCE_NONE -> PairingNotificationBlock.CODE_CHANNEL
        else -> null
    }
}

/** User-started foreground activation continues while Android's one-time pairing sheet stays open. */
class PhonePairingService : Service() {
    enum class Phase { IDLE, CHECKING, WAITING_CODE, PAIRING, PREPARING_RECOVERY, RECOVERING_DESKTOP, DISPATCHED, READY, FAILED, CANCELLED }
    data class Snapshot(val phase: Phase, val message: String, val attempt: String?, val inAppOnly: Boolean = false)
    private val main = Handler(Looper.getMainLooper())
    private val attemptLock = Any()
    // Closing a TLS/ADB stream may flush or wait for I/O. Never do it on the
    // notification/UI thread; the attempt gate invalidates work synchronously.
    private val cancellation = Executors.newSingleThreadExecutor { task ->
        Thread(task, "headswap-pairing-cancel").apply { isDaemon = true }
    }
    @Volatile private var discovery: DexDiscovery? = null
    private val discoveryGeneration = AtomicLong()
    private val savedRetry = SavedAdbRetryGate()
    private val awake = StayAwake(this, "newera:activation")
    @Volatile private var pairing: DexEndpoint? = null
    @Volatile private var connection: DexEndpoint? = null
    /** Found by [AdbLoopbackPortScan]; mDNS updates without a connect service must not erase it. */
    @Volatile private var scannedConnection: DexEndpoint? = null
    @Volatile private var cancelled = false
    @Volatile private var waitingCode = false
    /** Android has to show a new code. While a saved pairing is still being checked, one is only possible. */
    @Volatile private var codeWanted = false
    /** From the same window as the code, so that it does not have to be searched for on the network. */
    @Volatile private var readPort: Int? = null
    /** Elapsed time of the last accepted pairing; a fresh pairing never asks for another code at once. */
    @Volatile private var pairedAt = -1L
    /** How often the key of that pairing has been tried beside the question for a new code. */
    private var lateKeyTries = 0
    /** Since when the saved pairing gets no answer. Trying it again in between does not begin the wait anew. */
    private var savedSilentSince = -1L
    /** Once per activation: Wireless debugging was on, nothing answered, and NewEra switched it off and on. */
    private var startedAnewAt = -1L
    @Volatile private var dispatched = false
    @Volatile private var destroyed = false
    @Volatile private var finished = false
    private var worker: Thread? = null
    private var replyToken: String? = null
    private var codeGate: PhonePairingAttemptGate? = null
    @Volatile private var pairingRequest: PairingRequest? = null
    @Volatile private var coordinator: DesktopActivationCoordinator.Request? = null
    private var inAppOnly = false
    /** After a restart: nobody reads the phone, so nothing is asked and nothing waits for long. */
    @Volatile private var unattended = false
    private var resumingCommitted = false
    private var completionReceiptStarted = Long.MIN_VALUE
    private var attemptStarted = 0L
    private var postedPrompt: String? = null
    private var postedFor: Prompt? = null
    private var prompt: Prompt? = null
    private val stages = PairingStageTracker()
    @Volatile private var nextStageLook = 0L
    private lateinit var notifications: NotificationManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        currentInstance = this
        notifications = getSystemService(NotificationManager::class.java)
        createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> {
                // START is sent with startForegroundService. A settings change can race the
                // caller's gate: acknowledge its FGS obligation even when rejecting it below.
                // REPLY/CANCEL use ordinary service PendingIntents and impose no such obligation.
                if (replyToken == null) {
                    PairingContinuationStore.clear(this)
                    attemptStarted = SystemClock.elapsedRealtime()
                    replyToken = UUID.randomUUID().toString()
                    codeGate = PhonePairingAttemptGate(checkNotNull(replyToken))
                }
                startForeground(PROGRESS_ID, progress(status.ifBlank { "Preparing activation…" }), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
                if (finished || destroyed) {
                    // A queued START may still reach this instance between finish and onDestroy.
                    // It needs an FGS acknowledgement but cannot reopen a terminal attempt.
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                if (worker != null) return START_NOT_STICKY
                val prefs = DexPrefs(this)
                val forcePair = intent.getBooleanExtra(FORCE_PAIR, false)
                resumingCommitted = intent.getBooleanExtra(RESUME_COMMITTED, false)
                if (resumingCommitted && !DelegatedDesktopAccess.isReady(this)) {
                    finish("NewEra access ended. Tap “Activate” to grant it again.")
                    return START_NOT_STICKY
                }
                val step = DesktopActivationCoordinator.currentStep(this)
                if (!prefs.useDelegated || ((BridgeService.alive || DexState.running) &&
                    (forcePair || step in setOf(DesktopReadinessPolicy.Step.ACQUIRE_GRANTS,
                        DesktopReadinessPolicy.Step.APPLY_MODE, DesktopReadinessPolicy.Step.RECONFIGURATION_REQUIRED)))) {
                    if (intent.getBooleanExtra(UNATTENDED, false)) cancelled = true // The car came first; nobody asked for this.
                    finish("Stop the connection before changing activation.")
                    return START_NOT_STICKY
                }
                unattended = intent.getBooleanExtra(UNATTENDED, false)
                inAppOnly = unattended || intent.getBooleanExtra(IN_APP_ONLY, false)
                if (!inAppOnly && !DesktopActivationCoordinator.isReady(this) && notificationBlock(this, forcePair || !prefs.hasPaired) != null) {
                    finish("Activation notifications are off. Open NewEra and choose in-app entry.")
                    return START_NOT_STICKY
                }
                cancelled = false
                active = true
                completionReceiptStarted = PhoneActivationStatus.read(this).let {
                    if (it.activationBinding == PhoneCommittedActivationPolicy.Binding.CURRENT) it.startedElapsedMs else Long.MIN_VALUE
                }
                PhoneActivationStatus.clearFinished(this)
                publish(Phase.CHECKING, "Checking NewEra readiness…")
                if (!unattended && PhonePairingPromptPolicy.offer(DesktopActivationCoordinator.isReady(this), forcePair,
                        step == DesktopReadinessPolicy.Step.RECONFIGURATION_REQUIRED)) {
                    // A phone that was never paired always needs a code: post the entry right away,
                    // together with the Wireless debugging page the app opens.
                    showCode(null, optional = prefs.hasPaired && !forcePair)
                }
                startWorker(forcePair)
            }
            REPLY -> {
                val token = intent.getStringExtra(TOKEN)
                val value = PairingReplyPolicy.code(RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CODE))
                // Never log the code/token. Distinguish delivery from a later pairing failure.
                AppLog.i("PHONE notification reply received: validCode=${value != null} activeWorker=${worker != null}", false)
                when {
                    token != null && value != null && acceptCode(token, value) -> Unit
                    token != null && value != null && resumeReply(token, value) -> Unit
                    token != null && token == codeGate?.token() && value == null ->
                        showCode("Exactly 6 digits from the open pairing dialog are required.", reopen = false)
                    worker == null || finished || cancelled || destroyed -> {
                        AppLog.i("PHONE notification reply expired: activation attempt no longer active", false)
                        notifications.cancel(CODE_ID)
                        notifyResult(this, if (DesktopActivationCoordinator.isReady(this))
                            "NewEra is already activated. You can connect the car."
                        else "The activation attempt was interrupted or expired. Open NewEra and tap “Activate” again.")
                    }
                    else -> {
                        AppLog.i("PHONE notification reply ignored: stale prompt or code already in progress", false)
                        // A delayed old reply cannot alter the current attempt. Reposting its
                        // current notification acknowledges SystemUI's send spinner only.
                        notifications.activeNotifications.firstOrNull { it.id == CODE_ID }?.notification?.let {
                            notifications.notify(CODE_ID, it)
                        }
                    }
                }
                if (worker == null) stopSelf()
            }
            // By then the shade is closed, and the notification comes up over Android's window again.
            BRING_UP -> if (worker == null) stopSelf()
                else main.postDelayed({ postAttempt { presentCode(asked = true, again = true) } }, 700)
            CANCEL -> {
                if (worker == null) stopSelf()
                else cancelAttempt(intent.getStringExtra(TOKEN))
            }
            else -> if (worker == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    /** Only a fresh user reply can resume a process lost by Android; nothing restarts in the background. */
    private fun resumeReply(token: String, value: String): Boolean {
        if (worker != null || finished || cancelled || destroyed || !DexPrefs(this).useDelegated ||
            BridgeService.alive || DexState.running || PhoneActivationStatus.read(this).phase == PhoneActivationStatus.Phase.PENDING)
            return false
        val saved = PairingContinuationStore.consume(this, token) ?: return false
        if (DesktopActivationCoordinator.isReady(this)) return false
        replyToken = saved.attempt
        attemptStarted = saved.started
        codeGate = PhonePairingAttemptGate(saved.attempt, saved.prompt)
        check(codeGate?.offer(token, value) == true)
        try {
            startForeground(PROGRESS_ID, progress("Continuing activation…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (_: RuntimeException) {
            codeGate?.cancel()
            notifyResult(this, "Android stopped the service. Open NewEra and repeat activation; the saved pairing remains.")
            return false
        }
        active = true
        inAppOnly = false
        waitingCode = false
        completionReceiptStarted = PhoneActivationStatus.read(this).let {
            if (it.activationBinding == PhoneCommittedActivationPolicy.Binding.CURRENT) it.startedElapsedMs else Long.MIN_VALUE
        }
        PhoneActivationStatus.clearFinished(this)
        publish(Phase.PAIRING, "Code accepted. Continuing pairing…")
        notifications.notify(CODE_ID, codeNotification("Code accepted", "Continuing the pairing…", allowReply = false))
        AppLog.i("PHONE notification reply resumed interrupted input", false)
        startWorker(forcePair = false)
        return true
    }

    private fun cancelAttempt(token: String?): Boolean {
        val (cancelledWorker, requests) = synchronized(attemptLock) {
            if (token == null || token != replyToken || dispatched || cancelled || finished || destroyed) return false
            // Said at once: closing a connection may take a moment, and the tap has to be seen. The last word is the worker's.
            publish(snapshot.phase, "Cancelling…")
            cancelled = true
            codeGate?.cancel()
            waitingCode = false
            PairingContinuationStore.clear(this)
            worker to arrayOf(pairingRequest, coordinator)
        }
        if (unattended) Reactivation.cancelled(applicationContext)
        cancelledWorker?.interrupt()
        closeOffMain(*requests)
        return true
    }

    private fun closeOffMain(vararg requests: AutoCloseable?) {
        val captured = requests.filterNotNull().distinct()
        if (captured.isEmpty()) return
        synchronized(attemptLock) {
            // Destruction already queued the currently owned requests. A late
            // in-app reply must not submit work to an executor being shut down;
            // the worker's use/finally remains the final owner of each request.
            if (cancellation.isShutdown) return
            cancellation.execute { captured.forEach { runCatching { it.close() } } }
        }
    }

    private class PairingInputSubmitted : Exception()

    /** After a restart or an update the screen is off: a phone that sleeps would leave the activation standing half way. */
    private fun startWorker(forcePair: Boolean) {
        awake.hold(AWAKE_MS)
        worker = Thread({ activate(forcePair) }, "headswap-desk-activation").also { it.start() }
    }

    private fun activate(forcePair: Boolean) {
        var failure: String? = null
        try {
            val prefs = DexPrefs(this)
            val needs = DesktopReadinessPolicy.Requirements(prefs.usbPlaybackAudio, prefs.desktopPanelControl)
            if (forcePair) pairWithNotification()
            else if (!DelegatedDesktopAccess.isReady(this)) turnOnDebugging()
            while (true) {
                checkActive()
                codeGate?.takeCode()?.let { pairWithNotification(initialCode = it) }
                if (!DelegatedDesktopAccess.isReady(this)) awaitWifi()
                savedRetry.markTried(knownConnectEndpoints(), PhoneAdbEndpointRequest.environment(this), SystemClock.elapsedRealtime())
                try {
                    val result = DesktopActivationCoordinator.request(applicationContext, needs, explicit = true,
                        allowAcquireGrants = !resumingCommitted, quiet = unattended) {
                        !cancelled && !destroyed && !finished && codeGate?.hasCode() != true
                    }.use { request ->
                        coordinator = request
                        try {
                            request.ensureReady({ connection }, delayedScanFallback(), ::ensureDiscovery, { stage ->
                                when (stage) {
                                    DesktopActivationCoordinator.Stage.CHECKING -> update("Checking saved access…", Phase.CHECKING)
                                    DesktopActivationCoordinator.Stage.PREPARING_RECOVERY -> update("Setting up driving without Wi-Fi…", Phase.PREPARING_RECOVERY)
                                    DesktopActivationCoordinator.Stage.RECOVERING_DESKTOP -> update("Preparing desktop…", Phase.RECOVERING_DESKTOP)
                                    DesktopActivationCoordinator.Stage.DISPATCHED -> update(if (HiddenAccess.open) "Enabling access…" else "Enabling access. NewEra will now restart…", Phase.DISPATCHED)
                                }
                                if (stage != DesktopActivationCoordinator.Stage.DISPATCHED) showCode(null, optional = true)
                            }, {
                                synchronized(attemptLock) {
                                    checkActive()
                                    if (codeGate?.complete() != true) throw PairingInputSubmitted()
                                    waitingCode = false
                                    dispatched = true
                                    PairingContinuationStore.clear(this)
                                    // Its work is done, and where Android starts NewEra anew it would connect the reader to that one.
                                    AutomaticPairing.finished(this)
                                }
                                postAttempt { notifications.cancel(CODE_ID) }
                            })
                        } finally { coordinator = null }
                    }
                    if (result == DesktopActivationCoordinator.Result.READY) {
                        val completed = synchronized(attemptLock) {
                            checkActive()
                            if (codeGate?.complete() != true) false else {
                                check(DesktopActivationCoordinator.isReady(this)) { "Desktop readiness has changed. Repeat activation." }
                                completeCommittedActivation(this, completionReceiptStarted)
                                true
                            }
                        }
                        if (!completed) continue
                        waitingCode = false
                        update("NewEra is ready to connect.", Phase.READY)
                        return
                    }
                    // Only where NewEra goes on through its activation does this worker see the end of it.
                    val given = awaitAccess()
                    completionReceiptStarted = given.startedElapsedMs
                    if (DesktopActivationCoordinator.isReady(this)) {
                        synchronized(attemptLock) {
                            checkActive()
                            completeCommittedActivation(this, completionReceiptStarted)
                        }
                        update("NewEra is ready to connect.", Phase.READY)
                        return
                    }
                    if (resumingCommitted) throw DesktopPreparationException("Access granted, but the desktop isn't ready yet. Repeat activation.")
                    prepareWithAccess()
                } catch (error: Exception) {
                    checkActive()
                    // Closing the current request only interrupts its probe. The same worker then pairs.
                    if (!dispatched && codeGate?.hasCode() == true) continue
                    when {
                        error is DesktopActivationCoordinator.PairingRequired -> pairWithNotification()
                        error is DexAccessException && !dispatched && PhonePairingPromptPolicy.canRetryWithCode(error.reason) ->
                            if (error.reason !in setOf(DexAccessReason.AUTHORIZATION_REJECTED, DexAccessReason.PAIR_REJECTED))
                                waitForSavedConnectionOrCode()
                            else if (PhonePairingPromptPolicy.keyStillBeingStored(sincePairing())) Thread.sleep(500)
                            else pairWithNotification(if (pairedAt < 0) "Android no longer accepts the saved pairing."
                                else "Android has not kept this pairing.", reminded = lateKeyTries > 0)
                        error is DesktopPreparationException && error.canPair && !dispatched ->
                            waitForSavedConnectionOrCode()
                        else -> throw error
                    }
                }
            }
        } catch (_: InterruptedException) {
            synchronized(attemptLock) { cancelled = true }
        } catch (error: Exception) {
            AppLog.i("PHONE notification activation failed: ${DexAccessDiagnostics.safeTrace(error)}")
            failure = when (error) {
                is DexAccessException, is DesktopPreparationException -> error.message
                else -> "Couldn't prepare NewEra. Check Wi-Fi and wireless debugging, then repeat activation."
            }
        } finally {
            coordinator = null
            val attempt = replyToken
            main.post {
                if (!destroyed && replyToken == attempt) {
                    if (!cancelled || !dispatched) finish(failure) else stopSelf()
                }
            }
        }
    }

    private fun awaitAccess(): PhoneActivationStatus.Snapshot {
        val deadline = SystemClock.elapsedRealtime() + PhoneActivationPolicy.DEADLINE_MS
        while (!cancelled && SystemClock.elapsedRealtime() < deadline) {
            val state = PhoneActivationStatus.read(this)
            when (state.phase) {
                PhoneActivationStatus.Phase.READY -> return state
                PhoneActivationStatus.Phase.FAILED -> throw DesktopPreparationException(state.message)
                else -> Thread.sleep(250)
            }
        }
        checkActive()
        throw DesktopPreparationException("Launch result not confirmed yet. Open NewEra.")
    }

    /** What is left once the access is there: the same as [RESUME_COMMITTED] after a new start, and no code is wanted for it. */
    private fun prepareWithAccess() = synchronized(attemptLock) {
        checkActive()
        resumingCommitted = true
        dispatched = false
        codeGate = PhonePairingAttemptGate(checkNotNull(replyToken))
    }

    private fun sincePairing(): Long = if (pairedAt < 0) Long.MAX_VALUE else SystemClock.elapsedRealtime() - pairedAt

    private fun ensureDiscovery() {
        if (discovery != null || !discoveryAllowed()) return
        postAttempt { startDiscoveryOnMain() }
    }

    private fun discoveryAllowed(): Boolean = if (waitingCode || snapshot.phase == Phase.PAIRING)
        PhoneAdbEndpointRequest.pairingDiscoveryAllowed(this) else PhoneAdbEndpointRequest.discoveryAllowed(this)

    private fun startDiscoveryOnMain() {
        if (discovery != null || !discoveryAllowed()) return
        val generation = discoveryGeneration.get()
        discovery = DexDiscovery(this) { p, c, _ ->
            if (!destroyed && !finished && !cancelled && generation == discoveryGeneration.get()) {
                pairing = p
                connection = c ?: scannedConnection
            }
        }.also { it.start() }
    }

    /** A pairing sheet owns a one-time port; never reuse a cached port from an earlier sheet. */
    private fun refreshPairingDiscovery() {
        val generation = discoveryGeneration.incrementAndGet()
        pairing = null
        connection = null
        scannedConnection = null
        postAttempt {
            if (generation != discoveryGeneration.get()) return@postAttempt
            discovery?.close()
            discovery = null
            pairing = null
            connection = null
            startDiscoveryOnMain()
        }
    }

    private fun knownConnectEndpoints(): List<DexEndpoint> {
        val prefs = DexPrefs(this)
        return listOfNotNull(connection, PhoneAdbEndpointRequest.tlsEndpoint(), IndependentRecoveryAccess.recoveryEndpoint(this)) +
            VdmRecoveryEndpoints.candidates(DexEndpoint(prefs.host, prefs.connectPort), true, DexAccess::acceptsHost)
    }

    /** Every activation leaves NewEra the permission for Android's switch, so the next one needs no hand. */
    private fun turnOnDebugging() {
        awaitWifi()
        if (!WirelessDebugging.mayTurnOn(this) || WirelessDebugging.isOn(this) || !WirelessDebugging.onWifi(this)) return
        update("Turning on Wireless debugging…")
        if (WirelessDebugging.turnOnAndWait(this, 6_000, ::checkActive)) return
        if (!WirelessDebugging.onWifi(this)) {
            if (unattended) throw DesktopPreparationException("The phone is not connected to Wi-Fi.")
            return
        }
        // Android asks once about each Wi-Fi network. The answer turns the switch on.
        update("Android asks about this Wi-Fi network. Tick “Always allow on this network”, then tap Allow.")
        val answerBy = SystemClock.elapsedRealtime() + if (unattended) 30_000 else 60_000
        while (!WirelessDebugging.isOn(this) && SystemClock.elapsedRealtime() < answerBy) { checkActive(); Thread.sleep(250) }
        if (unattended && !WirelessDebugging.isOn(this)) throw DesktopPreparationException("Wireless debugging stayed off.")
    }

    /**
     * Android runs Wireless debugging over Wi-Fi only, and mobile data hides that there is none. So it is said at once,
     * the activation goes on by itself when Wi-Fi comes, and it does not wait for that without an end. Returns true if
     * the phone had to be waited for. No Wi-Fi is needed where debugging answers inside the phone all the same: at the port
     * that NewEra keeps until the phone restarts, or where Android left its own one open.
     */
    private fun awaitWifi(): Boolean {
        fun missing() = !WirelessDebugging.onWifi(this) && IndependentRecoveryAccess.recoveryEndpoint(this) == null &&
            PhoneAdbEndpointRequest.tlsEndpoint()?.let { AdbLoopbackPortScan.speaksAdb(it.port) } != true
        if (!missing()) return false
        // Between two networks, or just after the phone woke up, a moment is enough.
        val soon = SystemClock.elapsedRealtime() + 2_000
        while (SystemClock.elapsedRealtime() < soon) { checkActive(); if (!missing()) return false; Thread.sleep(200) }
        AppLog.i("PHONE activation waits for Wi-Fi: debugging=${WirelessDebugging.state(this)}", false)
        update("$NO_WIFI ${ActivationStepsPolicy.WHY_WIFI}\nIt then goes on by itself.")
        // What to do on Android's page about debugging has to wait, and comes again after this.
        postAttempt { notifications.cancel(CODE_ID); postedPrompt = null }
        val by = SystemClock.elapsedRealtime() + if (unattended) 60_000L else PhonePairingPromptPolicy.NO_WIFI_GIVES_UP_MS
        while (SystemClock.elapsedRealtime() < by) {
            checkActive()
            if (!missing()) { AppLog.i("PHONE activation: Wi-Fi is there", false); update("Connected to Wi-Fi. Going on…"); return true }
            Thread.sleep(250)
        }
        throw DesktopPreparationException("$NO_WIFI ${ActivationStepsPolicy.WHY_WIFI}")
    }

    /** An unavailable listener is not evidence that Android revoked the saved key. */
    private fun waitForSavedConnectionOrCode() {
        val now = SystemClock.elapsedRealtime()
        if (savedSilentSince < 0) savedSilentSince = now
        val since = savedSilentSince
        val deadline = since + if (unattended) 60_000L else PhonePairingPromptPolicy.SAVED_GIVES_UP_MS
        // Android needs a few seconds to announce the debugging port (longer right after pairing).
        // Only if it stays silent is the optional code entry shown again.
        val sincePairing = sincePairing()
        val grace = PhonePairingPromptPolicy.savedRetryGraceMs(sincePairing)
        val promptAt = since + grace
        var prompted = false
        var newCode = false
        val startAnewAt = since + maxOf(grace, PhonePairingPromptPolicy.START_ANEW_MS)
        if (SystemClock.elapsedRealtime() < promptAt)
            update(if (sincePairing < PhonePairingPromptPolicy.FRESH_PAIRING_MS) "Paired. Connecting to wireless debugging…"
                else "Connecting with the saved pairing…", Phase.CHECKING)
        refreshPairingDiscovery()
        var scans = 0
        var scanAt = now + PhonePairingPromptPolicy.scanAgainMs(scans)
        while (SystemClock.elapsedRealtime() < deadline) {
            checkActive()
            if (awaitWifi()) { savedSilentSince = -1; return }
            if (connection == null && SystemClock.elapsedRealtime() >= scanAt && PhoneAdbEndpointRequest.discoveryAllowed(this)) {
                scanLoopbackConnectPort(quiet = prompted)
                scanAt = SystemClock.elapsedRealtime() + PhonePairingPromptPolicy.scanAgainMs(++scans)
            }
            if (startedAnewAt < 0 && pairing == null && SystemClock.elapsedRealtime() >= startAnewAt && WirelessDebugging.mayTurnOn(this) &&
                WirelessDebugging.onWifi(this) && WirelessDebugging.isOn(this)) {
                update("Starting Wireless debugging anew…", Phase.CHECKING)
                WirelessDebugging.restart(this, 6_000, ::checkActive)
                startedAnewAt = SystemClock.elapsedRealtime()
                refreshPairingDiscovery()
                scans = 0
                scanAt = startedAnewAt + PhonePairingPromptPolicy.scanAgainMs(scans)
            }
            if (!newCode && SystemClock.elapsedRealtime() >= PhonePairingPromptPolicy.newCodeAt(since, grace, startedAnewAt)) {
                newCode = true
                prompted = true
                openPageForReader()
                showCode("The saved pairing gets no answer.", again = false)
            } else if (!prompted && SystemClock.elapsedRealtime() >= promptAt) {
                prompted = true
                showCode(null, savedRetryAllowed = true)
            }
            if (codeGate?.hasCode() == true) return
            ensureDiscovery()
            if (prompted) followStage()
            val environment = PhoneAdbEndpointRequest.environment(this)
            // While Android shows its window with a code, looking for the saved way would restart the search for that window.
            if (pairing != null) Unit
            else if (PhoneAdbEndpointRequest.discoveryAllowed(this)) {
                val at = SystemClock.elapsedRealtime()
                if (savedRetry.fresh(connection, environment, at) || savedRetry.fresh(PhoneAdbEndpointRequest.tlsEndpoint(), environment, at)) {
                    AppLog.i("PHONE saved pairing retry: fresh debugging endpoint or changed wireless state", false)
                    return
                }
            } else savedRetry.markTried(emptyList(), environment, SystemClock.elapsedRealtime())
            Thread.sleep(PhonePairingPromptPolicy.lookAgainMs(SystemClock.elapsedRealtime() - now))
        }
        throw DesktopPreparationException("Wireless debugging didn't appear. Turn it on and repeat activation; the saved pairing was not removed.")
    }

    /** [reminded]: the question stands there already, and only the key of the last code was tried once more. */
    private fun pairWithNotification(initialProblem: String? = null, initialCode: String? = null, reminded: Boolean = false) {
        if (unattended) {
            // The page then shows the code as the step that is left, and NewEra gets a new one when it is opened.
            DexPrefs(this).apply { hasPaired = false; newCodeNeeded = true }
            throw DesktopPreparationException("Android no longer accepts the saved pairing. A new code is needed.")
        }
        val deadline = SystemClock.elapsedRealtime() + CODE_TIMEOUT_MS
        var problem: String? = initialProblem
        var suppliedCode = initialCode
        var ask = !reminded
        if (initialProblem != null && ask) openPageForReader()
        while (true) {
            checkActive()
            if (SystemClock.elapsedRealtime() >= deadline) throw DesktopPreparationException("Code entry timed out. Repeat activation.")
            awaitWifi()
            if (suppliedCode == null) {
                showCode(problem, again = problem != null && ask)
                ask = true
                val shownAt = SystemClock.elapsedRealtime()
                while (suppliedCode == null && SystemClock.elapsedRealtime() < deadline) {
                    checkActive()
                    if (awaitWifi()) break // The words for the code are shown again.
                    ensureDiscovery()
                    followStage()
                    suppliedCode = codeGate?.takeCode()
                    // Not while Android shows its window: the search for the key would disturb the one for the window.
                    if (suppliedCode == null && pairing == null && PhonePairingPromptPolicy.tryLateKey(sincePairing(), lateKeyTries)) {
                        lateKeyTries++
                        AppLog.i("PHONE pairing: the key of the last code is tried again, try $lateKeyTries", false)
                        return
                    }
                    if (suppliedCode == null) Thread.sleep(PhonePairingPromptPolicy.lookAgainMs(SystemClock.elapsedRealtime() - shownAt))
                }
            }
            val code = suppliedCode ?: continue
            suppliedCode = null
            checkActive()
            try {
                update("Code accepted. Looking for the open Android pairing dialog…", Phase.PAIRING)
                refreshPairingDiscovery()
                val endpoint = readPort?.let { DexEndpoint(LOOPBACK, it) } ?: awaitEndpoint(20_000) { pairing }
                readPort = null
                if (endpoint == null) {
                    problem = "Android's window with the code was not found."
                    continue
                }
                PairingRequest().use { request ->
                    pairingRequest = request
                    try {
                        checkActive()
                        runBlocking { DexAccess.pair(applicationContext, endpoint.port, code, endpoint.host, request = request) }
                        checkActive()
                    } finally { pairingRequest = null }
                }
                pairedAt = SystemClock.elapsedRealtime()
                lateKeyTries = 0
                savedSilentSince = -1
                DexPrefs(this).offerGrants = true
                postAttempt { notifications.cancel(CODE_ID) }
                update("Paired. Connecting to wireless debugging…", Phase.PAIRING)
                return
            } catch (e: DexAccessException) {
                if (!PhonePairingPromptPolicy.canRetryWithCode(e.reason)) throw e
                problem = "Android did not accept the code."
                stages.windowUsed()
            } finally { codeGate?.pairingFinished() }
        }
    }

    /** The person has just tapped "Activate" and still looks at NewEra, but only Android's page can show a new code. */
    private fun openPageForReader() = postAttempt {
        if (unattended || !inFront() || !AutomaticPairing.ready(this)) return@postAttempt
        runCatching { startActivity(wirelessDebuggingIntent()) }.onFailure { AppLog.i("PHONE pairing reader: Android's page did not open", false) }
    }

    /** [quiet]: the page already says what the person can do, and a search in between must not replace it. */
    private fun scanLoopbackConnectPort(quiet: Boolean = false) {
        if (connection != null) return
        if (!quiet) update("Looking for the wireless debugging port…", Phase.CHECKING)
        AdbLoopbackPortScan.find { !cancelled && !destroyed && !finished && connection == null }?.let { found ->
            scannedConnection = found
            if (connection == null) connection = found
        }
    }

    /**
     * The debugging port, as Android announces it or as the phone finds it itself. After a restart it is always another
     * one, and phones that announce nothing would otherwise lose the whole time that is meant for the connection.
     */
    private fun delayedScanFallback(): () -> DexEndpoint? {
        val began = SystemClock.elapsedRealtime()
        var scans = 0
        return {
            if (connection == null && scans < 3 && SystemClock.elapsedRealtime() - began >= PhonePairingPromptPolicy.scanAgainMs(scans)) {
                scans++
                scanLoopbackConnectPort(quiet = true)
            }
            connection
        }
    }

    private fun awaitEndpoint(timeoutMs: Long, value: () -> DexEndpoint?): DexEndpoint? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            checkActive()
            ensureDiscovery()
            value()?.let { return it }
            if (SystemClock.elapsedRealtime() >= deadline) return null
            Thread.sleep(100)
        }
    }

    private fun checkActive() { if (cancelled || destroyed || finished || currentInstance !== this || Thread.currentThread().isInterrupted) throw InterruptedException() }
    private fun postAttempt(action: () -> Unit) {
        val attempt = replyToken
        main.post {
            if (!destroyed && !finished && !cancelled && attempt != null && replyToken == attempt) action()
        }
    }
    private fun publish(value: Phase, message: String) {
        if (snapshot.phase != value) AppLog.i("PHONE activation phase=${value.name}", false)
        status = message
        snapshot = Snapshot(value, message, replyToken, inAppOnly)
    }
    private fun update(message: String, value: Phase = Phase.CHECKING) = postAttempt {
        publish(value, message)
        notifications.notify(PROGRESS_ID, progress(message))
    }
    /** [again]: the person has just done something, so the notification comes up even with the same words. */
    private fun showCode(problem: String?, reopen: Boolean = true, optional: Boolean = false, savedRetryAllowed: Boolean = false,
        again: Boolean = problem != null) = postAttempt {
        if (unattended) return@postAttempt
        val previous = codeGate?.token()
        synchronized(attemptLock) {
            if (reopen) codeGate?.open()
            waitingCode = codeGate?.token() != null
        }
        codeWanted = !optional && !savedRetryAllowed
        if (!waitingCode) return@postAttempt
        if (previous == null) AppLog.i("PHONE pairing input available: optional=$optional", false)
        // A saved key may be rejected after startup, when the code channel was not required.
        // Keep this attempt and its reply token; only switch the visible input surface.
        val blocked = notificationBlock(this, needsCode = true) != null
        if (blocked) inAppOnly = true
        prompt = Prompt(listOfNotNull(problem, if (blocked) "The code entry notification is turned off." else null), savedRetryAllowed)
        // While saved access is still being checked, the code stays available in the app only:
        // a high-priority code notification is posted only when a code is actually needed.
        PairingCodeReader.wake()
        if (!optional) presentCode(asked = true, again = again)
    }

    /** What the notification and the page say around the present stage. [reads]: NewEra goes through Android's pages itself. */
    private data class Prompt(val notes: List<String>, val saved: Boolean, val reads: Boolean = false)

    /** Called while a code is awaited: the notification follows what the person has done in Android. */
    private fun followStage() {
        val now = SystemClock.elapsedRealtime()
        if (now < nextStageLook) return
        nextStageLook = now + STAGE_LOOK_MS
        postAttempt { presentCode(asked = false) }
    }

    /** On the main thread. [again]: even an unchanged text is posted, which also ends SystemUI's send spinner. */
    private fun presentCode(asked: Boolean, again: Boolean = false) {
        if (!waitingCode || unattended) return
        val words = prompt ?: return
        val token = codeGate?.token() ?: return
        val look = stages.look(WirelessDebugging.state(this), pairing?.port, SystemClock.elapsedRealtime())
        if (look.changed) PairingCodeReader.moved()
        // Where the reader does not get on, the person is led as usual, and the notification comes to the front for it.
        val shown = words.copy(reads = AutomaticPairing.reading(this))
        val other = postedFor != shown
        val repost = look.changed || other || again || postedPrompt != token
        if (!repost && !asked) return
        val title = PairingStageText.title(look.stage, shown.saved, shown.reads)
        val text = PairingStageText.text(look.stage, shown.saved, shown.reads)
        if (look.changed) AppLog.i("PHONE pairing stage=${look.stage.name}", false)
        publish(Phase.WAITING_CODE, (shown.notes + "$title. $text").joinToString("\n"))
        notifications.notify(PROGRESS_ID, progress(if (inAppOnly || shown.reads) status else "Waiting for the pairing code"))
        if (inAppOnly || shown.reads) {
            notifications.cancel(CODE_ID)
            postedPrompt = token
            postedFor = shown
        } else if (repost) {
            if (postedPrompt != token || postedFor?.reads == true) PairingContinuationStore.save(this, checkNotNull(replyToken), token, attemptStarted)
            notifications.notify(CODE_ID, codeNotification(title, (shown.notes + text).joinToString("\n"), look.stage.takesCode,
                alert = look.alert || other || again, windowOpen = look.stage == PairingStage.ENTER_CODE))
            postedPrompt = token
            postedFor = shown
        }
    }
    private fun acceptCode(token: String, value: String, port: Int? = null): Boolean {
        val interrupted = synchronized(attemptLock) {
            if (cancelled || finished || destroyed || dispatched || !waitingCode || codeGate?.offer(token, value) != true) return false
            waitingCode = false
            readPort = port
            PairingContinuationStore.clear(this)
            coordinator
        }
        // This request owns only verification/recovery. Never interrupt the committed bootstrap.
        AppLog.i("PHONE pairing code accepted for the current attempt", false)
        postAttempt { if (!inAppOnly && postedFor?.reads != true) notifications.notify(CODE_ID, codeNotification("Code accepted", "Pairing…", allowReply = false)) }
        closeOffMain(interrupted)
        return true
    }
    private fun progress(text: String): Notification = Notification.Builder(this, PROGRESS_CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_headswap)
        .setLargeIcon(BrandArtwork.bitmap(resources))
        .setContentTitle("NewEra activation")
        .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
        .setContentIntent(openApp(this)).setOnlyAlertOnce(true).setOngoing(true).setGroup(PROGRESS_CHANNEL)
        .setVisibility(Notification.VISIBILITY_SECRET)
        .apply { if (!dispatched) addAction(Notification.Action.Builder(null, "Cancel", serviceAction(CANCEL, 2, false)).build()) }
        .build()

    private fun codeNotification(title: String, text: String, allowReply: Boolean, alert: Boolean = false,
        windowOpen: Boolean = false): Notification {
        val promptToken = codeGate?.token()
        val settings = PendingIntent.getActivity(this, 8, wirelessDebuggingIntent(), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CODE_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_headswap)
            .setLargeIcon(BrandArtwork.bitmap(resources))
            .setContentTitle(title)
            .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            // Any other page would close Android's window, and its code with it. Below other notifications this one is folded:
            // a tap then brings it up again, with the place to type.
            .setContentIntent(if (windowOpen) serviceAction(BRING_UP, 3, false) else settings).setOngoing(true).setOnlyAlertOnce(!alert)
            // Android folds notifications of one app together, and the place to type disappears. A group of its own prevents it.
            .setGroup(CODE_CHANNEL)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .apply {
                if (allowReply && promptToken != null) {
                    val reply = RemoteInput.Builder(CODE).setLabel("6 digits, e.g. 123456")
                        .setAllowFreeFormInput(true).build()
                    addAction(Notification.Action.Builder(Icon.createWithResource(this@PhonePairingService, android.R.drawable.ic_menu_edit),
                        "Type the code", serviceAction(REPLY, 1, true, promptToken)).addRemoteInput(reply)
                        .setAllowGeneratedReplies(false).setAuthenticationRequired(true).build())
                }
            }.build()
    }
    private fun serviceAction(action: String, request: Int, mutable: Boolean, promptToken: String? = null) = PendingIntent.getService(this, request,
        Intent(this, PhonePairingService::class.java).setAction(action)
            // Extras are not part of PendingIntent identity. A new attempt must not update an old reply/cancel token.
            .setData(Uri.Builder().scheme("headswap-desk").authority("activation")
                .appendPath(checkNotNull(if (action == REPLY) promptToken else replyToken)).appendPath(action).build())
            .putExtra(TOKEN, if (action == REPLY) promptToken else replyToken),
        PendingIntent.FLAG_UPDATE_CURRENT or if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE)

    private fun finish(failure: String?) {
        if (destroyed || finished) return
        finished = true
        PairingContinuationStore.clear(this)
        active = false
        val cancelledMessage = if (cancelled) when (IndependentRecoveryAccess.snapshot(this).kind) {
            IndependentRecoveryAccess.Kind.PENDING, IndependentRecoveryAccess.Kind.RESTORE_REQUIRED ->
                "Preparation stopped. Debugging setup isn't finished; tap “Fix it” under Settings → Activation."
            IndependentRecoveryAccess.Kind.OWNED, IndependentRecoveryAccess.Kind.REUSED ->
                "Preparation stopped. Restoration without Wi-Fi is kept; you can repeat activation."
            IndependentRecoveryAccess.Kind.DISABLED -> "Preparation cancelled."
        } else null
        publish(if (cancelled) Phase.CANCELLED else if (failure != null) Phase.FAILED else Phase.READY,
            cancelledMessage ?: failure ?: "NewEra is ready to connect.")
        codeGate?.cancel()
        waitingCode = false
        notifications.cancel(CODE_ID)
        // Where NewEra may not turn the reader on again, it stays for the next try, and does nothing until then.
        if (failure == null && !cancelled || WirelessDebugging.permitted(this)) AutomaticPairing.finished(this)
        val waitsForWifi = unattended && failure != null && !cancelled && Reactivation.wifiWasMissing(this)
        if (waitsForWifi) Reactivation.waitForWifi(applicationContext)
        else if (failure != null && !cancelled && (!unattended || Reactivation.failed(applicationContext, watched = inFront())))
            notifyResult(this, if (unattended) "NewEra is not active yet. $failure Tap to finish." else failure,
                // Somebody who has just typed the code still looks at Android's page.
                alert = !unattended && !inFront())
        if (failure == null && !cancelled) {
            AutomaticPairing.byHand = false
            WirelessDebugging.stayActivated(applicationContext)
            Reactivation.succeeded(applicationContext)
            notifications.cancel(RESULT_ID) // What an earlier attempt said is no longer true.
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {
        if (currentInstance === this) currentInstance = null
        destroyed = true
        finished = true
        synchronized(attemptLock) { cancelled = true }
        active = false
        waitingCode = false
        replyToken = null
        codeGate?.cancel()
        val requests = arrayOf(coordinator, pairingRequest)
        worker?.interrupt()
        closeOffMain(*requests)
        synchronized(attemptLock) { cancellation.shutdown() }
        discovery?.close()
        discovery = null
        notifications.cancel(CODE_ID)
        awake.release()
        super.onDestroy()
    }

    companion object {
        @Volatile private var currentInstance: PhonePairingService? = null

        /** Developer options scrolled to and highlighting “Wireless debugging” where Settings supports it. */
        internal fun wirelessDebuggingIntent(): Intent =
            ActivationHelp.page(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "toggle_adb_wireless").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        internal fun wirelessDebuggingOn(context: Context): Boolean =
            runCatching { Settings.Global.getString(context.contentResolver, "adb_wifi_enabled") }.getOrNull() == "1"

        /** Same one-use reply capability as SystemUI; never persisted or logged. */
        internal fun replyAttempt(): String? = currentInstance?.let {
            if (it.waitingCode && !it.cancelled && !it.finished && !it.destroyed) it.codeGate?.token() else null
        }

        internal fun submitCode(context: Context, attempt: String, value: String, port: Int? = null): Boolean {
            val code = PairingReplyPolicy.code(value) ?: return false
            return currentInstance?.acceptCode(attempt, code, port) == true
        }

        /** What [PairingCodeReader] may do on Android's pages now: nothing at all unless an activation waits there. */
        internal fun readerNeed(): PairingPage.Need = currentInstance?.let {
            when {
                !it.waitingCode || it.unattended || it.cancelled || it.finished || it.destroyed || it.dispatched -> PairingPage.Need.NOTHING
                it.codeWanted -> PairingPage.Need.CODE
                else -> PairingPage.Need.DEBUGGING
            }
        } ?: PairingPage.Need.NOTHING

        internal fun cancel(context: Context, attempt: String): Boolean =
            currentInstance?.cancelAttempt(attempt) == true

        /** From the moment Android enables the access, an activation can only be waited for. */
        internal val cancellable: Boolean get() = currentInstance?.let {
            it.replyToken != null && !it.cancelled && !it.dispatched && !it.finished && !it.destroyed } == true

        private const val START = "com.headswap.desk.activation.START"
        private const val REPLY = "com.headswap.desk.activation.REPLY"
        private const val BRING_UP = "com.headswap.desk.activation.BRING_UP"
        private const val CANCEL = "com.headswap.desk.activation.CANCEL"
        private const val FORCE_PAIR = "force_pair"
        private const val IN_APP_ONLY = "in_app_only"
        private const val RESUME_COMMITTED = "resume_committed"
        private const val UNATTENDED = "unattended"
        private const val TOKEN = "attempt"
        private const val CODE = "headswap_desk_pairing_code"
        private const val LOOPBACK = "127.0.0.1"
        private const val PROGRESS_CHANNEL = "headswap_desk_activation"
        private const val CODE_CHANNEL = "headswap_desk_pairing"
        private const val PROGRESS_ID = 71
        private const val CODE_ID = 72
        private const val RESULT_ID = 73
        private const val STAGE_LOOK_MS = 300L
        /** Longer than an activation that nobody watches ever takes. Somebody who reads a code has the screen on. */
        private const val AWAKE_MS = 5 * 60_000L
        private const val NO_WIFI = "The phone is not connected to Wi-Fi."
        private const val CODE_TIMEOUT_MS = 30 * 60_000L // the code prompt stays until the user enters it
        @Volatile var active = false
            private set
        @Volatile var status = ""
            private set
        @Volatile var snapshot = Snapshot(Phase.IDLE, "", null)
            private set
        @Volatile private var resumedReceiptStarted = Long.MIN_VALUE
        private var deferredBackgroundReceiptStarted = Long.MIN_VALUE
        @Volatile private var completedReceiptStarted = Long.MIN_VALUE
        val phase: Phase get() = snapshot.phase

        internal fun blocksNewProjection(context: Context): Boolean =
            DexPrefs(context).useDelegated && (active || blocksProjectionForCommittedActivation(context))

        /** A matching phone bootstrap is one transaction: grants do not yet imply projection readiness. */
        fun blocksProjectionForCommittedActivation(context: Context): Boolean {
            if (!DexPrefs(context).useDelegated) return false
            val receipt = PhoneActivationStatus.read(context)
            return PhoneCommittedActivationPolicy.blocks(true,
                receipt.phase == PhoneActivationStatus.Phase.PENDING,
                receipt.phase == PhoneActivationStatus.Phase.READY,
                receipt.activationBinding, receipt.startedElapsedMs, completedReceiptStarted)
        }

        /** Called only by this attempt's worker after a current, live coordinator READY check. */
        private fun completeCommittedActivation(context: Context, expectedStarted: Long) {
            val receipt = PhoneActivationStatus.read(context)
            if (PhoneCommittedActivationPolicy.canComplete(
                    receipt.phase == PhoneActivationStatus.Phase.READY, receipt.activationBinding,
                    receipt.startedElapsedMs, expectedStarted, DesktopActivationCoordinator.isReady(context))) {
                completedReceiptStarted = receipt.startedElapsedMs
                Reactivation.succeeded(context.applicationContext)
            }
        }

        /** Continue a committed activation, or defer it to the open app if Android denies a background start. */
        @Synchronized internal fun resumeCommittedActivation(context: Context, foreground: Boolean = false): Boolean {
            if (!DexPrefs(context).useDelegated || !DelegatedDesktopAccess.isReady(context)) return false
            val receipt = PhoneActivationStatus.read(context)
            if (receipt.phase != PhoneActivationStatus.Phase.READY ||
                receipt.activationBinding != PhoneCommittedActivationPolicy.Binding.CURRENT ||
                completedReceiptStarted == receipt.startedElapsedMs) return false
            if (active) return true
            if (resumedReceiptStarted == receipt.startedElapsedMs) return false
            if (!foreground && deferredBackgroundReceiptStarted == receipt.startedElapsedMs) return true
            val accepted = runCatching {
                context.startForegroundService(Intent(context, PhonePairingService::class.java).setAction(START)
                    .putExtra(IN_APP_ONLY, true).putExtra(RESUME_COMMITTED, true))
            }.getOrNull() != null
            if (accepted || foreground) {
                resumedReceiptStarted = receipt.startedElapsedMs
            } else {
                deferredBackgroundReceiptStarted = receipt.startedElapsedMs
                notifyResult(context, "Open NewEra to finish checking the car screen.")
            }
            if (!accepted) {
                status = if (foreground) "Couldn't continue the desktop check. Tap “Activate”."
                    else "Open NewEra to finish checking the car screen."
                snapshot = Snapshot(Phase.FAILED, status, null, true)
            }
            return accepted || !foreground
        }
        fun start(context: Context, forcePair: Boolean = false, allowWithoutNotification: Boolean = false): android.content.ComponentName? {
            if (!allowWithoutNotification && !DesktopActivationCoordinator.isReady(context) && notificationBlock(context, forcePair || !DexPrefs(context).hasPaired) != null) {
                status = "Activation notifications are off. Open NewEra and choose manual entry or notification settings."
                return null
            }
            return context.startForegroundService(
                Intent(context, PhonePairingService::class.java).setAction(START).putExtra(FORCE_PAIR, forcePair)
                    .putExtra(IN_APP_ONLY, allowWithoutNotification))
        }
        /** After a restart or an update of NewEra. Throws where Android does not allow a start from the background. */
        internal fun startUnattended(context: Context): android.content.ComponentName? =
            context.startForegroundService(Intent(context, PhonePairingService::class.java).setAction(START).putExtra(UNATTENDED, true))
        internal fun askToOpen(context: Context) = notifyResult(context, "NewEra can activate itself again. Tap to open it.")

        internal fun notificationBlock(context: Context, needsCode: Boolean): PairingNotificationBlock? {
            val manager = context.getSystemService(NotificationManager::class.java)
            return PairingNotificationPolicy.block(manager.areNotificationsEnabled(),
                manager.getNotificationChannel(PROGRESS_CHANNEL)?.importance,
                manager.getNotificationChannel(CODE_CHANNEL)?.importance, needsCode)
        }
        internal fun notificationSettings(context: Context, block: PairingNotificationBlock): Intent =
            if (block == PairingNotificationBlock.APP)
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            else Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, if (block == PairingNotificationBlock.CODE_CHANNEL) CODE_CHANNEL else PROGRESS_CHANNEL)
        private fun createChannels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(PROGRESS_CHANNEL, "NewEra activation", NotificationManager.IMPORTANCE_LOW))
            manager.createNotificationChannel(NotificationChannel(CODE_CHANNEL, "Pairing code entry", NotificationManager.IMPORTANCE_HIGH))
        }
        private fun openApp(context: Context) = PendingIntent.getActivity(context, 7,
            Intent(context, DexSetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        private fun inFront(): Boolean = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance <=
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        private fun notifyResult(context: Context, text: String, alert: Boolean = false) {
            createChannels(context)
            context.getSystemService(NotificationManager::class.java).notify(RESULT_ID, Notification.Builder(context, if (alert) CODE_CHANNEL else PROGRESS_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_headswap)
                .setLargeIcon(BrandArtwork.bitmap(context.resources)).setContentTitle("NewEra")
                .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(openApp(context)).setAutoCancel(true).build())
        }
    }
}
