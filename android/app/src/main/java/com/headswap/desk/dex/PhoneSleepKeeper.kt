package com.headswap.desk.dex

import android.app.Activity
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import com.headswap.desk.AppLog

/** What the power button means while the car shows NewEra on a phone that puts both screens to sleep together. */
internal class PhoneSleepPolicy {
    enum class Action { NONE, COVER, SHOW_PHONE, GIVE_UP }
    private val sleeps = ArrayDeque<Long>()
    private var quietUntil = Long.MIN_VALUE

    /** The phone went to sleep. [covered]: it was black already, so the button asks for the phone and not for the dark. */
    fun slept(now: Long, covered: Boolean): Action {
        if (now < quietUntil) return Action.NONE
        while (sleeps.isNotEmpty() && now - sleeps.first() > WINDOW_MS) sleeps.removeFirst()
        sleeps.addLast(now)
        if (sleeps.size > LIMIT) {
            // Something else, such as a closed cover, sends the phone to sleep again and again. It wins.
            sleeps.clear()
            quietUntil = now + QUIET_MS
            return Action.GIVE_UP
        }
        return if (covered) Action.SHOW_PHONE else Action.COVER
    }

    companion object {
        private const val LIMIT = 6
        private const val WINDOW_MS = 12_000L
        private const val QUIET_MS = 60_000L
        /** How long after the phone the car display may still be on its way to sleep. */
        const val SETTLE_MS = 600L

        /**
         * [confirmed]: what the flags and the group of the car display say. What it does counts more: a firmware can
         * promise a display of its own and put it to sleep all the same.
         */
        fun shared(confirmed: Boolean?, seenAsleep: Boolean): Boolean = seenAsleep || confirmed == false

        fun asleep(phoneAsleepForMs: Long, carDisplayStates: Collection<Int>): Boolean =
            phoneAsleepForMs >= SETTLE_MS && carDisplayStates.any { it != Display.STATE_ON && it != Display.STATE_UNKNOWN && it != Display.STATE_VR }
    }
}

/** What becomes of the car screen when the phone is locked. */
internal enum class CarLock {
    /** The car has a display of its own and goes on. */
    APART,
    /** It goes dark with the phone, but nothing covers it when the phone is awake. */
    TOGETHER,
    /** As TOGETHER, and the lock screen covers the apps on it as well. */
    LOCKS,
}

/** What the page about the phone screen says of the car screen. [lock]: what the last connection showed, null before the first. */
internal object PhoneSleepText {
    data class View(val title: String, val detail: String)

    /** Android lays a clock over every screen that it locks. Up to this version it has a ground of its own, and no page is seen behind it. */
    private const val LAST_BEHIND_CLOCK = Build.VERSION_CODES.VANILLA_ICE_CREAM

    fun of(lock: CarLock?, sdk: Int = Build.VERSION.SDK_INT): View = View("The car screen stays on", when (lock) {
        null -> "Lock the phone or let its screen time out: the car goes on. The next connection shows how this phone does it."
        CarLock.APART -> "Lock the phone or let its screen time out: the car goes on. This phone keeps the two screens apart."
        CarLock.TOGETHER -> "This phone darkens both screens together, so NewEra keeps it awake behind a black page. The phone is locked, the car goes on, " +
            "and a double tap shows the phone again."
        CarLock.LOCKS -> "This phone darkens both screens together, so NewEra keeps it awake in the car. If you lock it with a PIN yourself, the car shows " +
            (if (sdk <= LAST_BEHIND_CLOCK) "only the clock of Android's lock" else "the page of NewEra with the clock of Android's lock") + " until you unlock it."
    })

    /** Only where Android's lock covers the car as well, and only where it asks for something. */
    fun appsWait(lock: CarLock?, secure: Boolean): Boolean = secure && (lock == CarLock.LOCKS || lock == CarLock.TOGETHER)

    const val LATER = "With a PIN, Android covers the apps on the car screen as soon as you press the power button. One switch changes that:\n\n" +
        "1. Open the security settings.\n2. Tap the gear beside “Screen lock”. On Samsung: Lock screen → Secure lock settings.\n" +
        "3. Turn off “Power button instantly locks”. On Samsung: “Lock instantly with Side key”.\n\n" +
        "While the car is connected the phone is then black, but not locked: a double tap opens it without the PIN. After the drive it locks itself again."
}

/**
 * Some phones, above all older ones and many of Samsung, put the car display into the power group of the phone: when the
 * phone is locked or its screen times out, the car goes dark as well. On those phones NewEra keeps the phone awake behind
 * a black page of its own. The phone is locked like always, and the power button or a double tap brings its screen back.
 * An app that is not made for it does not go on over a lock with a PIN; that is for the person to decide ([PhoneSleepText.LATER]).
 * SystemUI then lays a window with a clock over every public display that it may lock. Up to Android 15 the page of NewEra
 * is not seen behind it. It spares private displays, but there no keyboard can open.
 * On all others this only watches: the state of the car display, and the picture that the car gets ([PictureTrial]). Up
 * to Android 15 a virtual display says that it is on while it sleeps, and some firmware promises more than it keeps.
 *
 * The picture also shows whether switching off the panel of the phone takes it away from the car, as one phone by HONOR
 * does ([PhonePanelPolicy]). One car session owns this. Main thread only.
 */
internal class PhoneSleepKeeper(
    context: Context,
    private val sessionReady: () -> Boolean,
    private val carDisplays: () -> Set<Int> = { (DelegatedInputGateway.ownedDisplayIds() + DexState.displayId).filter { it > 0 }.toSet() },
    private val confirmed: () -> Boolean? = { DexState.independentPhoneLock },
    private val picture: (answer: (CarPicture) -> Unit) -> Unit = {},
    private val panelOff: () -> Boolean = { DexState.phoneScreenOff },
    private val panelOn: () -> Unit = {},
    private val memory: Memory = PrefsMemory(DexPrefs(context)),
) {
    /** What was learned about this phone, for its settings page and for the next connection. */
    interface Memory {
        val sleepsTogether: Boolean
        fun lock(state: CarLock)
        fun sleepTookThePicture()
        fun panelTookThePicture()
    }

    private class PrefsMemory(private val prefs: DexPrefs) : Memory {
        override val sleepsTogether get() = prefs.carSleepProofs >= SURE
        override fun lock(state: CarLock) { prefs.carLock = state }
        override fun sleepTookThePicture() { prefs.carSleepProofs++ }
        override fun panelTookThePicture() { prefs.panelDarkensCar = true; prefs.phoneScreenMode = PhoneIdleMode.CURTAIN }
        /** Once could still be a coincidence. */
        private companion object { const val SURE = 2 }
    }

    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val power = context.getSystemService(PowerManager::class.java)
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val policy = PhoneSleepPolicy()
    /** Without it the phone's own timeout would darken the car. Dim, so that a phone nobody looks at saves its battery. */
    @Suppress("DEPRECATION")
    private val hold = power.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "NewEra:CarScreen").apply { setReferenceCounted(false) }
    @Suppress("DEPRECATION")
    private val waker = power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "NewEra:WakePhone")
        .apply { setReferenceCounted(false) }
    private var active = false
    private var registered = false
    private var seenAsleep = memory.sleepsTogether
    private var asleepSince: Long? = null
    private var answered = false
    private var reported: CarLock? = null
    private val sleepTrial = PictureTrial()
    private val panelTrial = PictureTrial()
    private var panelSince: Long? = null
    private var nextPicture = 0L
    private var renewAt = 0L
    private val tick = Runnable { look() }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!active) return
            if (intent?.action == Intent.ACTION_USER_PRESENT) PhoneSleepCover.unlocked()
            look()
        }
    }
    private val changes = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) { if (active) look() }
    }

    fun start() {
        if (active) return
        active = true
        registered = runCatching {
            context.registerReceiver(receiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
            }, Context.RECEIVER_NOT_EXPORTED)
        }.isSuccess
        displays.registerDisplayListener(changes, main)
        look()
    }

    fun stop() {
        if (!active) return
        active = false
        main.removeCallbacks(tick)
        displays.unregisterDisplayListener(changes)
        if (registered) runCatching { context.unregisterReceiver(receiver) }
        registered = false
        if (hold.isHeld) hold.release()
        if (waker.isHeld) waker.release()
        PhoneSleepCover.close()
    }

    private fun look() {
        main.removeCallbacks(tick)
        if (!active) return
        val now = SystemClock.uptimeMillis()
        val awake = power.isInteractive
        if (awake) { asleepSince = null; answered = false } else if (asleepSince == null) asleepSince = now
        val ready = sessionReady()
        val ids = carDisplays()
        if (ready && !seenAsleep && asleepSince != null &&
            PhoneSleepPolicy.asleep(now - checkNotNull(asleepSince), ids.mapNotNull { displays.getDisplay(it)?.state })) {
            seenAsleep = true
            AppLog.i("PHONE SLEEP: the car display sleeps with the phone; ${phoneDisplayStatus(context)}", false)
        }
        val apart = confirmed()
        val known = PhoneSleepPolicy.shared(apart, seenAsleep)
        val shared = ready && ids.isNotEmpty() && (known || sleepTrial.trying)
        val lock = if (apart == false) CarLock.LOCKS else if (seenAsleep) CarLock.TOGETHER else if (apart == true) CarLock.APART else null
        if (ready && ids.isNotEmpty() && lock != null && lock != reported) {
            reported = lock
            runCatching { memory.lock(lock) }
        }
        val pictures = if (ready && ids.isNotEmpty()) watchPicture(now, awake, known) else false
        if (!shared) { if (hold.isHeld) hold.release(); renewAt = 0L }
        else if (now >= renewAt) { hold.acquire(HOLD_MS); renewAt = now + HOLD_MS / 3 }
        if (!ready) PhoneSleepCover.close()
        else if (shared && !awake && !answered) {
            answered = true
            answer(policy.slept(now, PhoneSleepCover.shown))
        }
        main.postDelayed(tick, if (shared) SHARED_TICK_MS else if (pictures || !awake && !seenAsleep) PhoneSleepPolicy.SETTLE_MS / 2 else IDLE_TICK_MS)
    }

    /** true while a look at the picture is due soon. */
    private fun watchPicture(now: Long, awake: Boolean, known: Boolean): Boolean {
        val slept = asleepSince
        // The next look may still be seconds away, set while all was well.
        if (slept == null) sleepTrial.ends() else if (sleepTrial.begins(slept)) nextPicture = 0L
        if (slept != null && displays.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON) sleepTrial.onItsWay(now)
        if (awake && panelOff()) { if (panelSince == null) panelSince = now } else panelSince = null
        val dark = panelSince
        if (dark == null) panelTrial.ends() else if (panelTrial.begins(dark)) nextPicture = 0L
        val trial = when {
            sleepTrial.trying -> sleepTrial
            panelTrial.trying -> panelTrial
            !sleepTrial.over && !known && slept != null && now - slept >= PhoneSleepPolicy.SETTLE_MS -> sleepTrial
            !panelTrial.over && dark != null && now - dark >= PhoneSleepPolicy.SETTLE_MS -> panelTrial
            else -> return false
        }
        if (now < nextPicture) return nextPicture - now < PictureTrial.CALM_MS / 2
        val pause = trial.pause(now)
        nextPicture = now + pause
        picture { seen -> if (active) {
            val at = SystemClock.uptimeMillis()
            val step = trial.seen(at, seen)
            val sooner = trial.next(at, nextPicture)
            if (sooner < nextPicture) {
                nextPicture = sooner
                main.removeCallbacks(tick)
                main.postDelayed(tick, sooner - at)
            }
            judge(trial, step, seen)
        } }
        return pause < PictureTrial.CALM_MS
    }

    private fun judge(trial: PictureTrial, step: PictureTrial.Step, seen: CarPicture) {
        if (step == PictureTrial.Step.WATCH) return
        AppLog.i("PHONE SLEEP: the picture of the car is $seen, ${if (trial === panelTrial) "panel" else "sleep"} $step; ${phoneDisplayStatus(context)}", false)
        when (step) {
            PictureTrial.Step.UNDO -> if (trial === panelTrial) runCatching { panelOn() }
            PictureTrial.Step.PROVEN -> runCatching { if (trial === panelTrial) memory.panelTookThePicture() else { seenAsleep = true; memory.sleepTookThePicture() } }
            PictureTrial.Step.MISTAKEN -> if (trial === sleepTrial) PhoneSleepCover.close()
            PictureTrial.Step.WATCH -> Unit
        }
        look()
    }

    private fun answer(action: PhoneSleepPolicy.Action) {
        AppLog.i("PHONE SLEEP: $action; ${phoneDisplayStatus(context)}", false)
        when (action) {
            // Where the lock screen covers the car as well, a lock without a PIN is only in the way.
            PhoneSleepPolicy.Action.COVER -> { PhoneSleepCover.show(context, unlock = confirmed() != true); wake() }
            PhoneSleepPolicy.Action.SHOW_PHONE -> { PhoneSleepCover.close(); wake() }
            PhoneSleepPolicy.Action.GIVE_UP -> PhoneSleepCover.close()
            PhoneSleepPolicy.Action.NONE -> Unit
        }
    }

    /** With the access of the activation like the button on the phone; otherwise, or if that did nothing, with a wake lock. */
    private fun wake() {
        val pressed = runCatching {
            val input = context.getSystemService(InputManager::class.java)
            val inject = InputManager::class.java.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
            val at = SystemClock.uptimeMillis()
            listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).all { action ->
                inject.invoke(input, KeyEvent(at, at, action, KeyEvent.KEYCODE_WAKEUP, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                    KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD), 0) == true
            }
        }.getOrDefault(false)
        main.postDelayed({
            if (active && !power.isInteractive) {
                runCatching { waker.acquire(3_000) }
                AppLog.i("PHONE SLEEP: woken with a wake lock; key=$pressed", false)
            }
        }, if (pressed) 400 else 0)
    }

    private companion object {
        const val SHARED_TICK_MS = 200L
        const val IDLE_TICK_MS = 1_500L
        /** Renewed with every look. A dead process or a stuck page cannot keep the phone awake for long. */
        const val HOLD_MS = 10_000L
    }
}

/** The black page that lies over the lock screen, or over any app, while the car needs the phone to be awake. */
internal object PhoneSleepCover {
    private var page: PhoneSleepCoverActivity? = null
    private var wanted = false
    private var since = 0L
    private var unlocking = false
    /** A finger that still rests on a power button with a fingerprint reader unlocks the phone at once. */
    private const val SETTLE_MS = 2_500L

    val shown: Boolean get() = wanted

    /** [unlock]: takes away a lock that asks for nothing: only a swipe, or a phone that Android trusts at the moment. */
    fun show(context: Context, unlock: Boolean = false) {
        wanted = true
        unlocking = unlock
        since = SystemClock.uptimeMillis()
        if (page != null) return
        runCatching {
            context.startActivity(Intent(context, PhoneSleepCoverActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_ANIMATION or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION),
                ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle())
        }.onFailure { AppLog.e("PHONE SLEEP: black page", it) }
    }

    fun close() {
        wanted = false
        page?.let { page = null; if (!it.isFinishing) it.finishAndRemoveTask() }
    }

    fun unlocked() {
        // Android did not open the black page: whoever unlocks the phone wants to see it.
        if (page == null) close()
        else if (unlocking) unlocking = false
        else if (wanted && SystemClock.uptimeMillis() - since > SETTLE_MS) close()
    }

    /**
     * Never where a PIN is asked for: Android would show its page for it instead of the black one. The lock may come a
     * second after the button, so this is called for a while. [last]: there will be no other time. true: nothing is left to do.
     */
    fun takeLockAway(page: PhoneSleepCoverActivity, last: Boolean): Boolean {
        if (!unlocking || this.page !== page) return true
        val keyguard = page.getSystemService(KeyguardManager::class.java)
        if (keyguard.isDeviceLocked || last) { unlocking = false; return true }
        if (keyguard.isKeyguardLocked) keyguard.requestDismissKeyguard(page, null)
        return false
    }

    fun opened(activity: PhoneSleepCoverActivity): Boolean {
        if (wanted) page = activity
        return wanted
    }
    /** Something else came to the front, such as a call. */
    fun left(activity: PhoneSleepCoverActivity) { if (page === activity) close() }
}

class PhoneSleepCoverActivity : Activity() {
    @Suppress("DEPRECATION") // FLAG_FULLSCREEN: in force with the first frame, unlike the insets controller
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        if (!PhoneSleepCover.opened(this)) { finishAndRemoveTask(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.attributes = window.attributes.apply {
            screenBrightness = 0f
            buttonBrightness = 0f
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        setContentView(PhoneCurtainView(this, "The car screen is on. Double-tap to turn on the phone.", "Turn on the phone") { PhoneSleepCover.close() })
        window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
        // Android decides a moment after the button whether the phone is locked with a PIN.
        window.decorView.postDelayed(lock, if (getSystemService(KeyguardManager::class.java).isDeviceSecure) 1_200 else 200)
    }

    private var looks = 0
    private val lock = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed && !PhoneSleepCover.takeLockAway(this@PhoneSleepCoverActivity, last = ++looks >= 8)) window.decorView.postDelayed(this, 500)
        }
    }

    /**
     * The power button stops this page as well; then the next press decides. And while the phone wakes up, a slow one stops
     * the page once more and starts it again at once: only a page that stays away was left.
     */
    private val gone = Runnable { if (getSystemService(PowerManager::class.java).isInteractive) PhoneSleepCover.left(this) }

    override fun onStart() {
        super.onStart()
        window.decorView.removeCallbacks(gone)
    }

    override fun onStop() {
        if (!isChangingConfigurations) window.decorView.postDelayed(gone, 700)
        super.onStop()
    }

    /** Android may still start this page again. The next one takes its place then ([PhoneSleepCover.opened]). */
    override fun onDestroy() { if (!isChangingConfigurations) PhoneSleepCover.left(this); super.onDestroy() }
}
