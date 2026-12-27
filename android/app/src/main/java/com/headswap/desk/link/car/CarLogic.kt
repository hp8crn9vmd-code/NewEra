package com.headswap.desk.link.car

/** Pure logic for auto-start by the car's Bluetooth, without android.*: checked by JVM tests. */
object CarMac {
    /**
     * The same address? Case does not matter (CDM gives the MAC in lower case, BluetoothDevice in upper case); null
     * never equals.
     */
    fun same(a: String?, b: String?): Boolean = a != null && b != null && a.equals(b, ignoreCase = true)
}

/**
 * Debounce of the car disconnect: on reconnect the head unit gives bursts of ACL_DISCONNECTED/ACL_CONNECTED (5 cycles
 * in 7 s in the Vezel log), so the wait must not be stopped at once. [arm] starts the countdown (again - shifts it),
 * [cancel] clears it (ACL_CONNECTED came), [fire] on the timer answers whether it is time to stop: the period is over
 * and there was no cancel; fires once. One thread (main).
 */
class AutoOffDebounce(private val delayMs: Long, private val clock: () -> Long) {
    private var dueAt = -1L

    val pending: Boolean get() = dueAt >= 0

    fun arm() {
        dueAt = clock() + delayMs
    }

    fun cancel() {
        dueAt = -1L
    }

    fun fire(): Boolean {
        if (dueAt < 0 || clock() < dueAt) return false
        dueAt = -1L
        return true
    }
}

/** At most once per [intervalMs]: other devices send ACL all the time; do not litter the log. */
class MinInterval(private val intervalMs: Long, private val clock: () -> Long) {
    private var last = -1L

    fun tryAcquire(): Boolean {
        val now = clock()
        if (last >= 0 && now - last < intervalMs) return false
        last = now
        return true
    }
}

/**
 * Which security to join the car network with. The working one is remembered ([CarWifi.sec]), no more trying after
 * that: one network, one MAC.
 */
object CarSecPolicy {
    fun first(remembered: String?, hasPass: Boolean): String = when {
        !hasPass -> "open"
        remembered == "wpa3" -> "wpa3"
        else -> "wpa2"
    }

    /**
     * Retry WPA3 after a WPA2 failure only while the working security is unknown (otherwise the car is just not on
     * air).
     */
    fun retryWpa3(remembered: String?, tried: String, hasPass: Boolean): Boolean =
        hasPass && tried == "wpa2" && remembered == null
}

/**
 * After how long a Wi-Fi wait without 6/6 we ask to join the car network (before that the head unit may come to the
 * phone network by itself).
 */
const val CAR_NET_DELAY_MS = 15_000L

/**
 * The car was connected (a USB/air session, the car network) no longer than this ago: ask for the car network at once,
 * without [CAR_NET_DELAY_MS]. The cable was pulled, Wi-Fi dropped: the car is near, no point waiting for it in the
 * phone network (a tester's log 2026-10-17: 15 s of silence on every cable -> air switch).
 */
const val CAR_RECENT_MS = 60_000L

/** How long the system looks for the car network and waits for approval; not found - a hint to join Wi-Fi manually. */
const val CAR_NET_TIMEOUT_MS = 90_000L

/**
 * After how long a wait without accept on the `carlife` RFCOMM we suggest reconnecting Bluetooth (the head unit opens
 * it only on a BT connect).
 */
const val BT_HINT_MS = 15_000L

/** How the chosen car connects over the air; tied to its Bluetooth address (see CarProfile). */
enum class CarConnMode {
    UNKNOWN,
    /** The head unit sent TARGET_INFO over Bluetooth: Wi-Fi Direct, the phone joins its group. */
    BT_CARLIFE,
    /** 6/6 came up from a peer in the beacon subnet, without Wi-Fi Direct. */
    HOTSPOT,
}

/** Events that decide the fate of the car network request. */
enum class CarNetEvent { AUTO_OFF, STOP, USB_WINS, DESTROY, SESSION_START, SESSION_END }

/** Pure logic for the car network request, without android.*: checked by JVM tests. */
object CarNetPolicy {
    /**
     * Whether to send the request: the car network is set, a Wi-Fi wait is running (auto or manual), no session
     * (neither USB nor air) and no 6/6 yet, no request pending or granted, at least [delayMs] since the wait started. A
     * Wi-Fi Direct car ([wifiDirectCar]) gets no network request: the phone joins the head-unit group, and a request
     * only gets in the way.
     */
    fun shouldRequest(
        carWifiSet: Boolean,
        autoOrManualWaiting: Boolean,
        sessionActive: Boolean,
        usbActive: Boolean,
        alreadyRequesting: Boolean,
        waitedMs: Long,
        sixOfSixReady: Boolean,
        wifiDirectCar: Boolean,
        delayMs: Long = CAR_NET_DELAY_MS,
    ): Boolean = carWifiSet && autoOrManualWaiting && !sessionActive && !usbActive && !alreadyRequesting &&
        !sixOfSixReady && !wifiDirectCar && waitedMs >= delayMs

    /**
     * The car network request delay: 0 if the car was connected less than [CAR_RECENT_MS] ago ([sinceCarMs], null =
     * never was) or the chosen car is connected over Bluetooth now ([carBtNear]): it is near and on, no point waiting
     * for it in the phone network (a tester 2026-10-18: the first tap on the CarLife tile on the head unit failed with
     * "not found" during those 15 s). Also 0 if 6/6 has already come up in this car's network ([carNetProven]): the
     * head unit runs its own Wi-Fi and does not come to the phone network, and not everyone manages to pick the car
     * over Bluetooth (a tester 2026-10-19: CDM failed, 15 s on every start).
     */
    fun delayMs(sinceCarMs: Long?, carBtNear: Boolean = false, carNetProven: Boolean = false): Long =
        if (carBtNear || carNetProven || (sinceCarMs != null && sinceCarMs in 0 until CAR_RECENT_MS)) 0L else CAR_NET_DELAY_MS

    /**
     * Whether to release the network. Stopping the wait, the cable and the service dying - yes. The start and end of a
     * wireless session - no: the car network holds its TCP, and after the session ends the wait usually resumes on the
     * same network.
     */
    fun shouldRelease(event: CarNetEvent): Boolean = when (event) {
        CarNetEvent.AUTO_OFF, CarNetEvent.STOP, CarNetEvent.USB_WINS, CarNetEvent.DESTROY -> true
        CarNetEvent.SESSION_START, CarNetEvent.SESSION_END -> false
    }

    /**
     * The pause before asking again after "no such network": 5, 10, then 20 s; null = do not ask again. Android refuses
     * within milliseconds, without searching, while the head unit has not started its access point yet (HeadSwap ADR
     * 0079). Only for a network that has already worked ([carNetProven]): for a new one the refusal can be the user's
     * own "no" in the system dialog, and asking again would show that dialog every 20 s.
     */
    fun retryMs(reason: String, carNetProven: Boolean, fails: Int): Long? =
        if (reason != NO_NETWORK || !carNetProven) null else RETRY_MS[fails.coerceIn(0, RETRY_MS.lastIndex)]

    /** An IPv4 address `a.b.c.d` as a number; null = not an address. */
    fun ipv4(text: String?): Int? {
        val parts = text.orEmpty().split('.')
        if (parts.size != 4) return null
        var value = 0
        for (part in parts) {
            val n = part.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            value = (value shl 8) or n
        }
        return value
    }

    /**
     * Whether the address [local] is in the network where the head unit was the last time. A prefix shorter than /16 says
     * nothing: the whole of 10.0.0.0/8 would pass for the car.
     */
    fun sameCarLan(local: Int, localPrefix: Int, remembered: Int, rememberedPrefix: Int): Boolean {
        val prefix = minOf(localPrefix, rememberedPrefix)
        if (prefix !in 16..32) return false
        val shift = 32 - prefix
        return (local ushr shift) == (remembered ushr shift)
    }

    /** The reason [CarNetwork] gives when Android does not find the network. */
    const val NO_NETWORK = "no-network"
    val LAN_PREFIXES = 16..30
    private val RETRY_MS = longArrayOf(5_000L, 10_000L, 20_000L)
}

/** Pure logic of the "reconnect Bluetooth" hint: without android.*, checked by JVM tests. */
object BtReconnectHint {
    /**
     * Whether to show it: a wait without a session has run for [BT_HINT_MS], the head unit never connected to the
     * `carlife` RFCOMM, although the phone is connected to the car over Bluetooth (Mazda opens carlife only at the
     * moment BT connects), and over the hotspot this car has not connected before. One showing per wait. The head unit
     * has already sent TARGET_INFO ([targetInfoThisWait]) - it opened carlife, no need to reconnect Bluetooth.
     */
    fun shouldShow(
        waiting: Boolean,
        sessionActive: Boolean,
        waitedMs: Long,
        acceptsThisWait: Int,
        targetInfoThisWait: Boolean,
        carBtConnected: Boolean,
        mode: CarConnMode,
        alreadyShown: Boolean,
    ): Boolean = waiting && !sessionActive && waitedMs >= BT_HINT_MS && acceptsThisWait == 0 && !targetInfoThisWait &&
        carBtConnected && mode != CarConnMode.HOTSPOT && !alreadyShown
}
