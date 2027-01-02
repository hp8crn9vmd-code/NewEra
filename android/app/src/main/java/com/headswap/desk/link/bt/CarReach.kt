package com.headswap.desk.link.bt

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.headswap.desk.dex.DelegatedDesktopInstrumentation
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.link.car.CarMac
import com.headswap.desk.link.car.CarProfile
import com.headswap.desk.link.diag.WLog
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Connects the Bluetooth of the car while its screen is used, so that calls and the microphone are there without a visit to
 * the settings. Many cars connect by themselves. Those that don't, and those that lose the link on the way, are called from
 * here. Android lets only its own settings do that, and NewEra with the rights of its activation; without them nothing
 * happens here. Only devices that are paired with the phone are called. A head unit that says over the cable who it is waits
 * for the phone to pair with it: NewEra begins that once, and Android asks the person. Main thread, except for the calls to
 * Android.
 */
@SuppressLint("MissingPermission") // Nothing starts without it, see [ready].
internal class CarReach(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var receiver: BroadcastReceiver? = null
    /** Grows with every new beginning and with the end, so an answer that comes late changes nothing. */
    private var run = 0
    private var round = 0
    private var wasThere = false
    private var backAt: Long? = null
    private var backs = 0
    private var calling = false
    private var switchedOn = false
    /** How often a car that plays only the music has been asked to take the calls too. */
    private var asked = 0
    /** The head unit that Android asks the person about now. */
    private var pairing: String? = null
    private var pairings = 0
    /** The head unit has been asked to begin with the pairing. */
    private var invited = false
    private val tick = Runnable { look(call = true) }
    private val pairingOver = Runnable { pairingEnded(null) }

    fun start() {
        if (receiver != null || !ready(context)) return
        run++
        round = 0; wasThere = false; backAt = null; backs = 0; calling = false; switchedOn = false; asked = 0; pairing = null; pairings = 0; invited = false
        val added = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothAdapter.ACTION_STATE_CHANGED -> switched(intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1))
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> bond(intent)
                    else -> look(call = false)
                }
            }
        }
        receiver = added
        context.registerReceiver(added, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply {
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }, Context.RECEIVER_EXPORTED)
        // The head unit says who it is some seconds after the picture has begun, or later.
        CarReachState.onTold = { status -> main.post { if (receiver === added && !wasThere) { round = 0; later(CarReachPolicy.Talk.pauseMs(status)) } } }
        CarReachState.onCall = { if (receiver === added) callComes() }
        if (BluetoothSwitch.isOn(context)) {
            memory(context).edit().remove(LEAVE_OFF).apply()
            later(CarReachPolicy.pauseMs(0))
        } else if (DexPrefs(context).carBluetooth && !memory(context).getBoolean(LEAVE_OFF, false)) {
            switchedOn = true
            inBackground { val asked = switchOn(context); WLog.ev(WLog.BT, "reach-on", "asked" to asked) }
        }
    }

    fun stop() {
        val old = receiver ?: return
        run++
        receiver = null
        pairing = null
        CarReachState.onTold = null
        CarReachState.onCall = null
        main.removeCallbacks(tick)
        main.removeCallbacks(pairingOver)
        runCatching { context.unregisterReceiver(old) }
        CarReachState.tell(CarReachState.Now.IDLE)
    }

    /** Nobody waits for the next round while the phone rings, and the car may have come near since the last one. */
    private fun callComes() {
        if (!wasThere) round = 0
        asked = 0
        later(0)
    }

    private fun switched(state: Int) {
        when (state) {
            BluetoothAdapter.STATE_ON -> { memory(context).edit().remove(LEAVE_OFF).apply(); round = 0; later(CarReachPolicy.pauseMs(0)) }
            BluetoothAdapter.STATE_OFF -> {
                main.removeCallbacks(tick)
                main.removeCallbacks(pairingOver)
                pairing = null
                // Who switches it off after NewEra has switched it on wants it off, next time too.
                if (switchedOn) memory(context).edit().putBoolean(LEAVE_OFF, true).apply()
                CarReachState.tell(CarReachState.Now.IDLE)
            }
        }
    }

    private fun later(pause: Long?) {
        main.removeCallbacks(tick)
        if (receiver != null && pause != null) main.postDelayed(tick, pause)
    }

    private fun look(call: Boolean) {
        val mine = run
        if (receiver == null || calling || pairing != null) return
        connected(context) { devices ->
            if (mine != run || calling || pairing != null) return@connected
            val cars = known(context)
            val stranger = unpaired(context)?.takeIf { pairings < PAIRINGS_MOST && it !in askedAbout(context) }
            if (call && CarReachPolicy.there(devices, cars) == null && DexPrefs(context).carBluetooth &&
                CarReachPolicy.askHeadUnit(CarReachState.invite != null, invited, cars, round)) {
                invited = true
                WLog.ev(WLog.BT, "pair-invite", "cars" to cars.size)
                CarReachState.invite?.invoke()
            }
            when (CarReachPolicy.next(devices, cars, stranger != null, round)) {
                CarReachPolicy.Next.DONE -> {
                    main.removeCallbacks(tick)
                    asked = 0
                    there(devices, cars)
                }
                CarReachPolicy.Next.CALLS_MISSING -> {
                    val car = there(devices, cars)
                    val pause = CarReachPolicy.callsPauseMs(asked)
                    when {
                        pause == null || !DexPrefs(context).carBluetooth -> { main.removeCallbacks(tick); why(context, car, music = true) { if (mine == run && wasThere) CarReachState.tell(it) } }
                        call -> { asked++; askForCalls(mine, car) }
                        else -> later(pause)
                    }
                }
                CarReachPolicy.Next.PAIR -> when {
                    !call -> if (wasThere) lost()
                    // Switched off in the settings, or the person is pairing it on the page of NewEra now.
                    !DexPrefs(context).carBluetooth || CarReachState.now == CarReachState.Now.PAIRING -> later(CarReachPolicy.pauseMs(1))
                    else -> pairWith(checkNotNull(stranger))
                }
                CarReachPolicy.Next.LEAVE, CarReachPolicy.Next.NOT_PAIRED -> {
                    main.removeCallbacks(tick)
                    CarReachState.tell(CarReachState.Now.IDLE)
                }
                CarReachPolicy.Next.CONNECT -> when {
                    // The switch in the settings counts at once, in both directions.
                    call && !DexPrefs(context).carBluetooth -> later(CarReachPolicy.pauseMs(1))
                    call -> round(mine, cars)
                    wasThere -> lost()
                }
            }
        }
    }

    private fun there(devices: List<BtDevice>, cars: List<BtDevice>): BtDevice {
        val car = checkNotNull(CarReachPolicy.there(devices, cars))
        wasThere = true
        round = 0
        memory(context).edit().putString(LAST, car.address).apply()
        CarReachState.tell(CarReachState.Now.CONNECTED)
        return car
    }

    /** Android connects what is missing and leaves the music as it is. */
    private fun askForCalls(mine: Int, car: BtDevice) {
        calling = true
        call(context, listOf(car), { mine == run }, forCalls = true) { there ->
            if (mine != run) return@call
            calling = false
            WLog.ev(WLog.BT, "reach-calls", "asked" to asked, "there" to there)
            look(call = false)
        }
    }

    private fun pairWith(address: String) {
        pairing = address
        pairings++
        CarReachState.tell(CarReachState.Now.PAIRING)
        main.postDelayed(pairingOver, PAIRING_MS)
        pair(context, address) { begun -> if (!begun && pairing == address) pairingEnded(null) }
    }

    private fun bond(intent: Intent) {
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        val state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
        if (state == BluetoothDevice.BOND_BONDING) return
        if (!CarMac.same(device.address, pairing)) {
            // A car that is paired by hand during the trip is connected at once. Who forgets it by hand is not asked about it.
            if (state == BluetoothDevice.BOND_BONDED) { if (!wasThere) { round = 0; later(BONDED_MS) } }
            else if (CarMac.same(device.address, CarReachState.told)) CarReachState.told?.let { askedAbout(context, it) }
            return
        }
        pairingEnded(if (state == BluetoothDevice.BOND_BONDED) PAIRED else intent.getIntExtra(EXTRA_REASON, 0))
    }

    /** [reason]: why it ended, as Android tells it, [PAIRED], or null if Android has said nothing. */
    private fun pairingEnded(reason: Int?) {
        val address = pairing ?: return
        pairing = null
        main.removeCallbacks(pairingOver)
        WLog.ev(WLog.BT, "pair-end", "dev" to WLog.maskMac(address), "reason" to reason)
        if (reason != null && CarReachPolicy.answered(reason)) askedAbout(context, address)
        CarReachState.tell(CarReachState.Now.IDLE)
        if (reason == PAIRED) { round = 0; later(BONDED_MS) } else { round++; later(CarReachPolicy.pauseMs(round)) }
    }

    private fun lost() {
        wasThere = false
        asked = 0
        val since = backAt?.let { SystemClock.elapsedRealtime() - it }
        backs = CarReachPolicy.backs(since, backs)
        val again = CarReachPolicy.bringBack(since, backs)
        WLog.ev(WLog.BT, "reach-lost", "again" to again)
        CarReachState.tell(CarReachState.Now.IDLE)
        if (!again) return
        backs++
        round = 0
        later(BACK_MS)
    }

    private fun round(mine: Int, cars: List<BtDevice>) {
        calling = true
        val number = ++round
        CarReachState.tell(CarReachState.Now.CONNECTING)
        call(context, cars, { mine == run }) { there ->
            if (mine != run) return@call
            calling = false
            WLog.ev(WLog.BT, "reach", "round" to number, "cars" to cars.size, "there" to there)
            if (there) { backAt = SystemClock.elapsedRealtime(); look(call = false); return@call }
            CarReachState.tell(CarReachState.Now.IDLE)
            if (CarReachPolicy.noAnswer(number)) why(context, cars.first()) { if (mine == run && !wasThere && !calling && pairing == null) CarReachState.tell(it) }
            later(CarReachPolicy.pauseMs(number))
        }
    }

    companion object {
        private const val LAST = "last"
        private const val LEAVE_OFF = "leave_off"
        private const val MINE = "mine"
        private const val ASKED = "asked"
        private const val BACK_MS = 8_000L
        /** A car that has just been paired connects by itself in this time. */
        private const val BONDED_MS = 4_000L
        private const val PAIRING_MS = 90_000L
        private const val PAIRINGS_MOST = 3
        private const val PAIRED = -1
        /** BluetoothDevice.EXTRA_UNBOND_REASON: sent to everybody, and its name is hidden. */
        private const val EXTRA_REASON = "android.bluetooth.device.extra.REASON"
        /** How long a device may take until it is there. It is called for about five seconds, and then both agree. */
        private const val ANSWER_MS = 12_000L
        /** How long Android may take to forget a pairing. */
        private const val FORGET_MS = 6_000L
        private const val PRIVILEGED = "android.permission.BLUETOOTH_PRIVILEGED"
        /** BluetoothProfile.CONNECTION_POLICY_FORBIDDEN and …_ALLOWED: the switches of a device in Android's settings. */
        private const val FORBIDDEN = 0
        private const val ALLOWED = 100
        private val RIGHTS = listOf(PRIVILEGED, "android.permission.MODIFY_PHONE_STATE", Manifest.permission.BLUETOOTH_CONNECT)
        private const val LOCAL_ADDRESS = "android.permission.LOCAL_MAC_ADDRESS"
        private val PROFILES = intArrayOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)

        fun ready(context: Context) = BluetoothSwitch.adapter(context) != null && BluetoothSwitch.mayAsk(context) && DelegatedDesktopInstrumentation.lends

        private fun memory(context: Context) = context.applicationContext.getSharedPreferences("car_reach", Context.MODE_PRIVATE)

        /** The paired devices that can be the car, see [CarReachPolicy.cars]. Empty while Bluetooth is off. */
        fun known(context: Context): List<BtDevice> =
            CarReachPolicy.cars(BtDevices.paired(context), CarReachState.told, mine(context), CarProfile(context).btMac, memory(context).getString(LAST, null))

        /** The device that the person called their car. Many head units do not say of themselves that they are one. */
        fun mine(context: Context): String? = memory(context).getString(MINE, null)
        /** null: NewEra finds the car by itself. */
        fun choose(context: Context, address: String?) = memory(context).edit().apply { if (address == null) remove(MINE).remove(LAST) else putString(MINE, address) }.apply()

        /** The address of the head unit, if it has told it and this phone does not know it yet. null while Bluetooth is off. */
        fun unpaired(context: Context): String? = unpaired(context, CarReachState.told)
        /** The same for the page, where the person decides: also the device that they call their car and whose pairing is gone. */
        fun toPair(context: Context): String? = unpaired(context) ?: unpaired(context, mine(context))

        private fun unpaired(context: Context, address: String?): String? {
            if (address == null || !BluetoothSwitch.mayAsk(context) || !BluetoothSwitch.isOn(context)) return null
            return address.takeIf { BtDevices.paired(context).none { one -> CarMac.same(one.address, it) } }
        }

        private fun askedAbout(context: Context): Set<String> = memory(context).getStringSet(ASKED, null).orEmpty()
        private fun askedAbout(context: Context, address: String) =
            memory(context).edit().putStringSet(ASKED, (askedAbout(context) + address).toList().takeLast(20).toSet()).apply()

        /**
         * Begins to pair with the head unit. Android shows its own question on the phone, and many cars show one too. [begun] comes
         * on the main thread.
         */
        fun pair(context: Context, address: String, begun: (Boolean) -> Unit) = inBackground {
            val answer = runCatching { checkNotNull(BluetoothSwitch.adapter(context)).getRemoteDevice(address.uppercase()).createBond() }
            WLog.ev(WLog.BT, "pair", "dev" to WLog.maskMac(address), "answer" to answer.fold({ "$it" }, { reason(it) }))
            Handler(Looper.getMainLooper()).post { begun(answer.getOrDefault(false)) }
        }

        /**
         * Forgets the pairing with this car and begins it anew: the only help when the car has forgotten the phone, as Android keeps
         * calling it with a key that nobody knows any more. [begun] comes on the main thread, false if Android did not let go of it
         * or the car is not near.
         */
        fun pairAnew(context: Context, address: String, begun: (Boolean) -> Unit) {
            choose(context, address.uppercase())
            inBackground {
                val device = runCatching { checkNotNull(BluetoothSwitch.adapter(context)).getRemoteDevice(address.uppercase()) }.getOrNull()
                val asked = runCatching { DelegatedDesktopInstrumentation.lending(RIGHTS) { BluetoothDevice::class.java.getMethod("removeBond").invoke(device) as Boolean } }
                val end = SystemClock.elapsedRealtime() + FORGET_MS
                while (asked.getOrDefault(false) && device?.bondState != BluetoothDevice.BOND_NONE && SystemClock.elapsedRealtime() < end) SystemClock.sleep(100)
                val gone = runCatching { device?.bondState == BluetoothDevice.BOND_NONE }.getOrDefault(false)
                WLog.ev(WLog.BT, "pair-anew", "dev" to WLog.maskMac(address), "answer" to asked.fold({ "$it" }, { reason(it) }), "gone" to gone)
                Handler(Looper.getMainLooper()).post { if (gone) pair(context, address, begun) else begun(false) }
            }
        }

        /** Why [car] does not take the calls. [done] comes on the main thread. */
        fun why(context: Context, car: BtDevice, music: Boolean? = null, done: (CarReachState.Now) -> Unit) {
            fun answer(plays: Boolean) = calls(context, car.address, turnOn = false) { allowed ->
                val why = CarReachPolicy.why(plays, allowed)
                WLog.ev(WLog.BT, "reach-why", "why" to why.name.lowercase())
                done(when (why) {
                    CarReachPolicy.Why.CALLS_OFF -> CarReachState.Now.CALLS_OFF
                    CarReachPolicy.Why.MUSIC_ONLY -> CarReachState.Now.MUSIC_ONLY
                    CarReachPolicy.Why.SILENT -> CarReachState.Now.NO_ANSWER
                })
            }
            if (music != null) answer(music) else connected(context) { devices -> answer(devices.any { CarMac.same(it.address, car.address) }) }
        }

        /** Whether Android lets this car take the calls, null if it does not say, and with [turnOn] the same switch as in its settings. */
        fun calls(context: Context, address: String, turnOn: Boolean, done: (Boolean?) -> Unit) {
            val main = Handler(Looper.getMainLooper())
            var open = true
            fun end(allowed: Boolean?) { if (open) { open = false; done(allowed) } }
            if (!ready(context)) return end(null)
            val adapter = BluetoothSwitch.adapter(context)
            val asked = runCatching {
                adapter!!.getProfileProxy(context.applicationContext, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) = inBackground {
                        val policy = runCatching {
                            val device = adapter.getRemoteDevice(address.uppercase()); val headset = BluetoothHeadset::class.java
                            DelegatedDesktopInstrumentation.lending(RIGHTS) {
                                if (turnOn) headset.getMethod("setConnectionPolicy", BluetoothDevice::class.java, Int::class.javaPrimitiveType).invoke(proxy, device, ALLOWED)
                                headset.getMethod("getConnectionPolicy", BluetoothDevice::class.java).invoke(proxy, device) as Int
                            }
                        }
                        WLog.ev(WLog.BT, "reach-policy", "dev" to WLog.maskMac(address), "on" to turnOn, "answer" to policy.fold({ "$it" }, { reason(it) }))
                        runCatching { adapter.closeProfileProxy(profile, proxy) }
                        main.post { end(policy.getOrNull()?.let { it != FORBIDDEN }) }
                    }
                    override fun onServiceDisconnected(profile: Int) {}
                }, BluetoothProfile.HEADSET)
            }.getOrDefault(false)
            if (!asked) end(null) else main.postDelayed({ end(null) }, 3_000) // Android may never answer.
        }

        /**
         * Who this phone is over Bluetooth, for a head unit that asks: its address, empty if Android does not say it, and its name.
         * The answer goes to the head unit over the cable and nowhere else. [done] comes on a thread of its own.
         */
        fun phone(context: Context, done: (address: String, name: String) -> Unit) = inBackground {
            val adapter = BluetoothSwitch.adapter(context)
            val address = runCatching { DelegatedDesktopInstrumentation.lending(RIGHTS + LOCAL_ADDRESS) { adapter?.address } }.getOrNull()
            val name = runCatching { adapter?.name }.getOrNull()
            done(CarReachPolicy.address(address).orEmpty(), name?.takeIf { it.isNotBlank() } ?: Build.MODEL)
        }

        private fun connected(context: Context, done: (List<BtDevice>) -> Unit) = BtDevices.connected(context, PROFILES, done)

        /** Calls one after the other until one is there, [forCalls]: until it takes the calls. [done] comes on the main thread. */
        fun call(context: Context, cars: List<BtDevice>, wanted: () -> Boolean = { true }, forCalls: Boolean = false, done: (Boolean) -> Unit) {
            val main = Handler(Looper.getMainLooper())
            val one = cars.firstOrNull() ?: return done(false)
            fun wait(end: Long) {
                if (!wanted()) return
                connected(context) { devices ->
                    when {
                        !wanted() -> Unit
                        devices.any { CarMac.same(it.address, one.address) && (it.calls || !forCalls) } -> done(true)
                        SystemClock.elapsedRealtime() >= end -> call(context, cars.drop(1), wanted, forCalls, done)
                        else -> main.postDelayed({ wait(end) }, 1_000)
                    }
                }
            }
            inBackground {
                val answer = runCatching { connect(context, one.address) }
                WLog.ev(WLog.BT, "reach-call", "dev" to WLog.maskMac(one.address), "answer" to answer.fold({ "$it" }, { reason(it) }))
                main.post { if (answer.isSuccess) wait(SystemClock.elapsedRealtime() + ANSWER_MS) else if (wanted()) done(false) }
            }
        }

        /**
         * Ends the link to the car and begins it anew. Some head units open their wireless connection only at the moment when
         * Bluetooth connects. Never during a call. false if that is not possible.
         */
        fun renew(context: Context, mac: String, done: (Boolean) -> Unit): Boolean {
            val talking = context.getSystemService(AudioManager::class.java)?.mode?.let { it != AudioManager.MODE_NORMAL } == true
            if (talking || !ready(context) || !DexPrefs(context).carBluetooth) return false
            val car = BtDevices.paired(context).firstOrNull { CarMac.same(it.address, mac) } ?: return false
            inBackground {
                val ended = runCatching { hidden(context, car.address, "disconnect") }
                WLog.ev(WLog.BT, "reach-renew", "dev" to WLog.maskMac(car.address), "answer" to ended.fold({ "$it" }, { reason(it) }))
                Handler(Looper.getMainLooper()).postDelayed({ if (ended.isSuccess) call(context, listOf(car), done = done) else done(false) }, 3_000)
            }
            return true
        }

        internal fun connect(context: Context, address: String): Int = hidden(context, address, "connect")

        /** What the page "Bluetooth" of Android does for a tap on a device: all that it can do, music and calls alike. */
        private fun hidden(context: Context, address: String, name: String): Int {
            val device = checkNotNull(BluetoothSwitch.adapter(context)).getRemoteDevice(address.uppercase())
            return DelegatedDesktopInstrumentation.lending(RIGHTS) { BluetoothDevice::class.java.getMethod(name).invoke(device) as Int }
        }

        @Suppress("DEPRECATION") // Android still does it for those who hold its right.
        internal fun switchOn(context: Context): Boolean = runCatching {
            DelegatedDesktopInstrumentation.lending(RIGHTS) { BluetoothSwitch.adapter(context)?.enable() == true }
        }.getOrDefault(false)

        private fun reason(error: Throwable) = (error.cause ?: error).javaClass.simpleName
        private fun inBackground(work: () -> Unit) { Thread(work, "car-reach").apply { isDaemon = true }.start() }
    }
}

/** What the pages of NewEra say about the way to the car, and what the head unit has said about itself. */
internal object CarReachState {
    enum class Now {
        IDLE, CONNECTING, CONNECTED, NO_ANSWER, PAIRING,
        /** Called in vain, and the reason is known, see [CarReachPolicy.Why]. */
        CALLS_OFF, MUSIC_ONLY,
    }

    @Volatile var now = Now.IDLE
        private set
    /** The Bluetooth address of this head unit in its own words, over the cable. Only in memory, and for this trip. */
    @Volatile var told: String? = null
        private set
    private val watchers = CopyOnWriteArraySet<() -> Unit>()
    /** Comes on the thread of the connection, with what the head unit has said about its Bluetooth, [CarReachPolicy.Talk]. */
    @Volatile var onTold: ((status: Int?) -> Unit)? = null
    /** A call rings or has begun: its voices need the car now. Main thread. */
    var onCall: (() -> Unit)? = null
    /** Asks the head unit to begin with the pairing. null if it has not said that it can do that. */
    @Volatile var invite: (() -> Unit)? = null

    fun told(address: String?, status: Int? = null) {
        val now = CarReachPolicy.address(address) ?: return
        // A word about the same Bluetooth counts again when it has become ready.
        if (now == told && status != CarReachPolicy.Talk.READY) return
        told = now
        onTold?.invoke(status)
    }
    fun forget() { told = null; invite = null }
    fun tell(next: Now) {
        if (now == next) return
        now = next
        watchers.forEach { it() }
    }
    /** Main thread. */
    fun watch(changed: () -> Unit): () -> Unit { watchers += changed; return { watchers -= changed } }
}
