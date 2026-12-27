package com.headswap.desk.dex

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.headswap.desk.AppLog
import com.headswap.desk.aa.AaBridgeCore
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.atomic.AtomicBoolean

object DesktopAudioAccess {
    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(DesktopAudioPolicy.PERMISSION) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(DesktopAudioPolicy.ROUTING_PERMISSION) == PackageManager.PERMISSION_GRANTED
}

object DesktopAudioState {
    @Volatile var status = "Audio on phone"
    @Volatile var running = false
    @Volatile var error: String? = null
    @Volatile var pcmBytes = 0L
    @Volatile var nonSilentBuffers = 0L
}

/** Main-process owner. PCM exists only in memory; the existing CarLife queue enforces backpressure. */
class DesktopAudioCapture(context: Context) {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var core: AaBridgeCore? = null
    private var usb = false
    private var canCaptureOutput: (() -> Boolean)? = null
    private var closed = false
    private val retry = DesktopAudioRetry()
    private val prefs = DexPrefs(this.context)
    private val audioManager = this.context.getSystemService(AudioManager::class.java)
    private var modeListener: AudioManager.OnModeChangedListener? = null
    private var interruption: DesktopAudioInterruption? = null
    val mediaInterrupted: Boolean get() = interruption?.state?.blocked == true
    private var worker: Capture? = null
    private val sessions = DesktopAudioSessionGate()
    private var generation = 0L
    private class Capture(val core: AaBridgeCore, val generation: Long, val interruption: DesktopAudioInterruption) {
        val cancelled = AtomicBoolean()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (closed) return
            reconcile()
            main.postDelayed(this, if (usb && prefs.usbPlaybackAudio) 250 else 1_000)
        }
    }

    /** Called only for a live transport, never for the desktop's disconnected grace period. */
    fun attach(value: AaBridgeCore, isUsb: Boolean, canCapture: () -> Boolean) {
        check(Looper.myLooper() == Looper.getMainLooper())
        detach()
        generation = sessions.next()
        DesktopAudioState.error = null
        core = value
        usb = isUsb
        canCaptureOutput = canCapture
        if (isUsb && audioManager != null) {
            val state = DesktopAudioInterruption()
            interruption = state
            val listener = AudioManager.OnModeChangedListener(state::updateMode)
            runCatching { audioManager.addOnModeChangedListener(context.mainExecutor, listener) }
                .onSuccess { modeListener = listener }
                .onFailure { AppLog.i("DESKTOP AUDIO: using audio mode polling", false) }
            runCatching { audioManager.mode }.onSuccess(state::updateMode)
        }
        retry.reset()
        main.removeCallbacks(tick)
        tick.run()
    }

    fun detach() {
        check(Looper.myLooper() == Looper.getMainLooper())
        main.removeCallbacks(tick)
        worker?.cancelled?.set(true)
        modeListener?.let { listener -> runCatching { audioManager?.removeOnModeChangedListener(listener) } }
        modeListener = null
        interruption = null
        sessions.next() // old callbacks must not PAUSE/STOP a newly attached CarLife link
        core?.usbAudioEnabled = false
        core = null
        canCaptureOutput = null
        usb = false
        DesktopAudioState.running = false
        DesktopAudioState.status = if (prefs.usbPlaybackAudio) "Audio: waiting for the head unit" else "Audio on phone"
    }

    fun close() { detach(); closed = true }

    private fun reconcile() {
        val current = core ?: return
        if (modeListener == null && interruption != null) {
            val state = interruption
            runCatching { audioManager?.mode }.getOrNull()?.let { state?.updateMode(it) }
        }
        val enabled = prefs.usbPlaybackAudio
        val delegated = prefs.useDelegated
        val ready = enabled && delegated && usb && DelegatedDesktopAccess.isReady(context)
        val permission = ready && DesktopAudioAccess.hasPermission(context)
        // Enable the CarLife sink only after an explicit setting + scoped activation.
        current.usbAudioEnabled = enabled && delegated && ready && permission && usb
        val outputFresh = runCatching { canCaptureOutput?.invoke() == true }.getOrDefault(false)
        val permitted = outputFresh && DesktopAudioPolicy.mayCapture(enabled, delegated, ready, permission,
            usb, current.isCarlifeStarted && current.hasCarlifeLink, current.audioViaUsb)
        if (!permitted) {
            if (!outputFresh && worker?.cancelled?.compareAndSet(false, true) == true)
                AppLog.i("DESKTOP AUDIO: USB write lease expired; releasing playback capture", false)
            worker?.cancelled?.set(true)
            retry.reset() // a user setting/access/session transition allows a fresh attempt
            DesktopAudioState.running = false
            DesktopAudioState.status = when {
                !enabled -> "Audio on phone"
                !delegated -> "Audio on phone"
                !usb -> "Audio: waiting for the head unit"
                !ready -> "Audio needs activation"
                !permission -> "Audio needs reactivation"
                !current.isCarlifeStarted -> "Audio: waiting for the head unit"
                !current.audioViaUsb -> "The head unit requested audio over Bluetooth"
                !outputFresh -> "Audio paused: the head unit isn't accepting the stream"
                else -> "Audio: connection closed"
            }
        } else if (worker == null && retry.due(SystemClock.elapsedRealtime())) {
            val capture = Capture(current, generation, interruption ?: DesktopAudioInterruption())
            worker = capture
            DesktopAudioState.pcmBytes = 0
            DesktopAudioState.nonSilentBuffers = 0
            DesktopAudioState.status = "Audio: connecting…"
            Thread({ runCapture(capture) }, "headswap-playback-audio").start()
        }
    }

    private fun updateSignalStatus(capture: Capture, hasSignal: Boolean) {
        main.post {
            if (worker === capture && !capture.cancelled.get()) {
                DesktopAudioState.status = if (hasSignal) "Audio in the car"
                    else "Audio in the car · idle"
            }
        }
    }

    private fun stopOnSilence(capture: Capture) {
        AppLog.i("DESKTOP AUDIO: silence, the music channel of the head unit closes", false)
        sessions.runIfCurrent(capture.generation) {
            if (!capture.cancelled.get()) capture.core.onAudioStop(DesktopAudioPolicy.MEDIA_CHANNEL)
        }
    }

    private fun runCapture(capture: Capture) {
        var mix: RegisteredPlaybackMix? = null
        var started = false
        var streamStarted = false
        var startedAt = 0L
        var failure: Throwable? = null
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            // AudioService propagates new delegated grants to its native permission cache asynchronously.
            for (attempt in 0..2) {
                if (capture.cancelled.get()) return
                // The last attempt asks only for what every phone has given so far.
                try { mix = RegisteredPlaybackMix.open(context,
                    if (attempt == 2) RegisteredPlaybackMix.MUSIC_AND_PROMPTS else RegisteredPlaybackMix.ALL_APPS); break }
                catch (error: Exception) { if (attempt == 2) throw error; Thread.sleep(150) }
            }
            val audio = checkNotNull(mix).record
            if (capture.cancelled.get()) return
            audio.startRecording()
            check(audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Android didn't start audio streaming" }
            started = true
            startedAt = SystemClock.elapsedRealtime()
            main.post { if (worker === capture && !capture.cancelled.get()) {
                DesktopAudioState.running = true
                DesktopAudioState.error = null
                DesktopAudioState.status = "Audio in the car · idle"
            } }
            AppLog.i("DESKTOP AUDIO: registered AudioMix LOOP_BACK; PCM 48000 Hz stereo16 started")
            var nextReport = SystemClock.elapsedRealtime() + 10_000L
            var intervalPeak = 0
            var reportedSignal = false
            var intervalHadSignal = false
            val input = ByteArray(DesktopAudioPolicy.READ_BYTES)
            val frames = DesktopPcmFrames()
            val gate = DesktopSilenceGate()
            var clock = DesktopAudioClock(bufferCapacityFrames = audio.bufferSizeInFrames)
            var boundary = capture.interruption.state
            var recovering = boundary.blocked
            val stamp = android.media.AudioTimestamp()
            while (!capture.cancelled.get()) {
                val mode = capture.interruption.state
                if (mode.generation != boundary.generation) {
                    if (streamStarted) sessions.runIfCurrent(capture.generation) {
                        if (!capture.cancelled.get()) capture.core.onCapturedAudioPause()
                    }
                    streamStarted = false
                    recovering = true
                    if (!mode.blocked) clock = DesktopAudioClock(bufferCapacityFrames = audio.bufferSizeInFrames)
                    frames.discard()
                    gate.reset()
                    boundary = mode
                }
                val count = audio.read(input, 0, input.size, AudioRecord.READ_NON_BLOCKING)
                check(count >= 0) { "Android audio read error: $count" }
                val now = SystemClock.elapsedRealtime()
                if (now >= nextReport) {
                    AppLog.i("DESKTOP AUDIO: PCM bytes=${DesktopAudioState.pcmBytes} " +
                        "non-silent buffers=${DesktopAudioState.nonSilentBuffers} peak10s=$intervalPeak", false)
                    if (intervalPeak == 0 && intervalHadSignal) updateSignalStatus(capture, hasSignal = false)
                    intervalHadSignal = intervalPeak > 0
                    intervalPeak = 0
                    nextReport = now + 10_000L
                }
                if (count == 0) {
                    if (gate.step(0, now) == DesktopSilenceGate.Step.STOP) stopOnSilence(capture)
                    // Nothing goes to the car: a quarter of the wake-ups is enough, and the buffer still never fills.
                    Thread.sleep(if (mode.blocked || !gate.open) QUIET_MS else BUSY_MS)
                    continue
                }
                DesktopAudioState.pcmBytes += count
                // Drain the mix while Android owns the call route, without allocating PCM packets.
                if (mode.blocked || capture.interruption.state.generation != boundary.generation) continue
                val pcm = frames.append(input, count)
                if (pcm.isEmpty() || capture.cancelled.get()) continue
                val peak = DesktopPcmFrames.peak(pcm)
                if (peak > 0) DesktopAudioState.nonSilentBuffers++
                if (peak > 0 && !reportedSignal) {
                    reportedSignal = true
                    AppLog.i("DESKTOP AUDIO: first non-silent PCM peak=$peak", false)
                }
                if (peak > 0 && !intervalHadSignal) {
                    intervalHadSignal = true
                    updateSignalStatus(capture, hasSignal = true)
                }
                intervalPeak = maxOf(intervalPeak, peak)
                val samples = pcm.size / DesktopAudioPolicy.BYTES_PER_FRAME
                if (!streamStarted && !recovering) {
                    // Once per capture: it takes back a pause of the receiver, which sound after a silence must not do.
                    sessions.runIfCurrent(capture.generation) {
                        if (!capture.cancelled.get()) capture.core.onAudioStart(DesktopAudioPolicy.MEDIA_CHANNEL)
                    }
                    streamStarted = true
                }
                val step = gate.step(peak, now)
                if (step != DesktopSilenceGate.Step.SEND) {
                    if (step == DesktopSilenceGate.Step.STOP) stopOnSilence(capture)
                    clock.skip(samples)
                    continue
                }
                val hasTimestamp = runCatching {
                    audio.getTimestamp(stamp, android.media.AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS
                }.getOrDefault(false)
                val capturedAtUs = clock.read(samples, System.nanoTime() / 1000,
                    stamp.framePosition.takeIf { hasTimestamp }, (stamp.nanoTime / 1000).takeIf { hasTimestamp })
                sessions.runIfCurrent(capture.generation) {
                    if (!capture.cancelled.get() && capture.interruption.state.generation == boundary.generation) {
                        streamStarted = true // after an interruption without a START: the receiver may have paused by itself
                        recovering = false
                        capture.core.onAudioData(DesktopAudioPolicy.MEDIA_CHANNEL, pcm, capturedAtUs)
                    }
                }
            }
        } catch (error: Exception) {
            if (!capture.cancelled.get()) {
                failure = (error as? InvocationTargetException)?.targetException ?: error
                AppLog.e("DESKTOP AUDIO: playback unavailable; desktop remains active", failure)
            }
        } finally {
            // Stop rerouting output before notifying CarLife; never retain capture during USB grace.
            if (started) runCatching { mix?.record?.stop() }
            runCatching { mix?.close() }.onFailure { AppLog.e("DESKTOP AUDIO: unable to release playback route", it) }
            if (streamStarted) runCatching { sessions.runIfCurrent(capture.generation) {
                capture.core.onAudioStop(DesktopAudioPolicy.MEDIA_CHANNEL)
            } }
            val error = failure
            val ranMs = if (started) SystemClock.elapsedRealtime() - startedAt else 0
            main.post {
                if (worker === capture) {
                    worker = null
                    DesktopAudioState.running = false
                    if (error != null && core === capture.core && !capture.cancelled.get()) {
                        retry.failed(SystemClock.elapsedRealtime(), ranMs)
                        DesktopAudioState.error = if (retry.stubborn) "Android doesn't give the sound to the car. Activate NewEra again"
                            else "The sound stopped. NewEra is starting it again"
                        DesktopAudioState.status = "Audio: starting again…"
                    }
                }
            }
            AppLog.i("DESKTOP AUDIO: stopped; PCM bytes=${DesktopAudioState.pcmBytes}, non-silent buffers=${DesktopAudioState.nonSilentBuffers}", false)
        }
    }

    private companion object {
        const val BUSY_MS = 5L
        const val QUIET_MS = 20L
    }
}
