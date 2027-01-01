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
 * happens here. Only devices that are paired with the phone are called. Main thread, except for the calls to Android.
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
    private val tick = Runnable { look(call = true) }

    fun start() {
        if (receiver != null || !ready(context)) return
        run++
        round = 0; wasThere = false; backAt = null; backs = 0; calling = false; switchedOn = false
        val added = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED) switched(intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1))
                else look(call = false)
            }
        }
        receiver = added
        context.registerReceiver(added, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply {
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        }, Context.RECEIVER_EXPORTED)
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
        main.removeCallbacks(tick)
        runCatching { context.unregisterReceiver(old) }
        CarReachState.tell(CarReachState.Now.IDLE)
    }

    private fun switched(state: Int) {
        when (state) {
            BluetoothAdapter.STATE_ON -> { memory(context).edit().remove(LEAVE_OFF).apply(); round = 0; later(CarReachPolicy.pauseMs(0)) }
            BluetoothAdapter.STATE_OFF -> {
                main.removeCallbacks(tick)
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
        if (receiver == null || calling) return
        connected(context) { devices ->
            if (mine != run || calling) return@connected
            val cars = known(context)
            when (CarReachPolicy.next(devices, cars)) {
                CarReachPolicy.Next.DONE -> {
                    main.removeCallbacks(tick)
                    wasThere = true
                    round = 0
                    val car = devices.firstOrNull { one -> cars.any { CarMac.same(it.address, one.address) } } ?: devices.first { BtKind.isCar(it.deviceClass) }
                    memory(context).edit().putString(LAST, car.address).apply()
                    CarReachState.tell(CarReachState.Now.CONNECTED)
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

    private fun lost() {
        wasThere = false
        val since = backAt?.let { SystemClock.elapsedRealtime() - it }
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
            CarReachState.tell(if (CarReachPolicy.noAnswer(number)) CarReachState.Now.NO_ANSWER else CarReachState.Now.IDLE)
            later(CarReachPolicy.pauseMs(number))
        }
    }

    companion object {
        private const val LAST = "last"
        private const val LEAVE_OFF = "leave_off"
        private const val BACK_MS = 8_000L
        /** How long a device may take until it is there. It is called for about five seconds, and then both agree. */
        private const val ANSWER_MS = 12_000L
        private const val PRIVILEGED = "android.permission.BLUETOOTH_PRIVILEGED"
        private val RIGHTS = listOf(PRIVILEGED, "android.permission.MODIFY_PHONE_STATE", Manifest.permission.BLUETOOTH_CONNECT)
        private val PROFILES = intArrayOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)

        fun ready(context: Context) = BluetoothSwitch.adapter(context) != null && BluetoothSwitch.mayAsk(context) && DelegatedDesktopInstrumentation.lends

        private fun memory(context: Context) = context.applicationContext.getSharedPreferences("car_reach", Context.MODE_PRIVATE)

        /** The paired devices that can be the car, see [CarReachPolicy.cars]. Empty while Bluetooth is off. */
        fun known(context: Context): List<BtDevice> = CarReachPolicy.cars(paired(context), CarReachState.told, CarProfile(context).btMac, memory(context).getString(LAST, null))

        private fun paired(context: Context): List<BtDevice> = runCatching {
            BluetoothSwitch.adapter(context)?.bondedDevices.orEmpty()
                .filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
                .map { BtDevice(it.address, it.alias ?: it.name.orEmpty(), it.bluetoothClass?.deviceClass ?: 0) }
        }.getOrDefault(emptyList())

        private fun connected(context: Context, done: (List<BtDevice>) -> Unit) = BtDevices.connected(context, PROFILES, done)

        /** Calls one after the other until one is there. [done] comes on the main thread. */
        fun call(context: Context, cars: List<BtDevice>, wanted: () -> Boolean = { true }, done: (Boolean) -> Unit) {
            val main = Handler(Looper.getMainLooper())
            val one = cars.firstOrNull() ?: return done(false)
            fun wait(end: Long) {
                if (!wanted()) return
                connected(context) { devices ->
                    when {
                        !wanted() -> Unit
                        devices.any { CarMac.same(it.address, one.address) } -> done(true)
                        SystemClock.elapsedRealtime() >= end -> call(context, cars.drop(1), wanted, done)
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
            val car = paired(context).firstOrNull { CarMac.same(it.address, mac) } ?: return false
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
    enum class Now { IDLE, CONNECTING, CONNECTED, NO_ANSWER }

    @Volatile var now = Now.IDLE
        private set
    /** The Bluetooth address of this head unit in its own words, over the cable. Only in memory, and for this trip. */
    @Volatile var told: String? = null
        private set
    private val watchers = CopyOnWriteArraySet<() -> Unit>()

    fun told(address: String?) { CarReachPolicy.address(address)?.let { told = it } }
    fun forget() { told = null }
    fun tell(next: Now) {
        if (now == next) return
        now = next
        watchers.forEach { it() }
    }
    /** Main thread. */
    fun watch(changed: () -> Unit): () -> Unit { watchers += changed; return { watchers -= changed } }
}
