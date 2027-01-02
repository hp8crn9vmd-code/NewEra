package com.headswap.desk.link.bt

import com.headswap.desk.link.car.CarConnMode
import com.headswap.desk.link.car.CarMac

/**
 * A Bluetooth device that is paired or connected. [deviceClass] is what it says about itself, [BtKind]. [calls]: it takes the
 * calls of the phone now, and not its music alone.
 */
data class BtDevice(val address: String, val name: String, val deviceClass: Int, val calls: Boolean = false)

/** What kind of thing a device says it is (Bluetooth SIG, "Class of Device"). Many say nothing useful, and nothing is guessed then. */
object BtKind {
    private const val MAJOR = 0x1f00
    private const val WEARABLE = 0x0700
    private const val TOY = 0x0800
    private const val HEALTH = 0x0900
    private const val PERIPHERAL = 0x0500
    private const val HANDS_FREE = 0x0408
    private const val CAR_AUDIO = 0x0420
    private val PERSONAL = setOf(0x0404, 0x0410, 0x0414, 0x0418, 0x041c, 0x0428)
    private val WORN = setOf(0x0404, 0x0418)

    fun isCar(deviceClass: Int) = deviceClass == CAR_AUDIO || deviceClass == HANDS_FREE
    /** Headphones, a speaker, a watch, a hearing aid. */
    fun isPersonal(deviceClass: Int) = deviceClass in PERSONAL || (deviceClass and MAJOR) in setOf(WEARABLE, TOY, HEALTH, PERIPHERAL)
    /** Headphones or a headset: somebody wears them and hears through them. */
    fun isWorn(deviceClass: Int) = deviceClass in WORN

    /** For a list in which somebody looks for the car: what may be one comes first. */
    val carsFirst: Comparator<BtDevice> = compareBy({ isPersonal(it.deviceClass) }, { !isCar(it.deviceClass) }, { it.name.lowercase() })
    fun title(deviceClass: Int) = if (isCar(deviceClass)) "Car or hands-free" else if (isPersonal(deviceClass)) "Headphones, speaker or watch" else ""
}

/** Pure logic of the `carlife` listeners, without android.*: checked by JVM tests. */
object BtListenPolicy {
    /** The pause before listening again when Android has ended or refused a listener although Bluetooth is on. */
    fun againMs(fails: Int): Long = AGAIN_MS[fails.coerceIn(0, AGAIN_MS.lastIndex)]

    /**
     * Whether a device that connects takes the place of the one that talks now. A head unit that lost the link connects
     * anew while the old link still looks alive, so the newer one is the right one. Only the link of the chosen car does
     * not give way to somebody else.
     */
    fun takes(arriving: String?, talking: String?, chosen: String?): Boolean =
        talking == null || !CarMac.same(talking, chosen) || CarMac.same(arriving, chosen)

    /**
     * Whether to say that Bluetooth is off. A head unit that came over its own Wi-Fi, or whose network was entered, does not
     * need it.
     */
    fun saysOff(waiting: Boolean, sessionActive: Boolean, mode: CarConnMode, ownNetwork: Boolean): Boolean =
        waiting && !sessionActive && (mode == CarConnMode.BT_CARLIFE || mode == CarConnMode.UNKNOWN && !ownNetwork)

    private val AGAIN_MS = longArrayOf(500, 1_000, 2_000, 5_000, 10_000, 30_000)
}

/** Who takes the calls of the phone, without android.*: checked by JVM tests. */
object CarCallPolicy {
    enum class State {
        /** This phone has no Bluetooth. */
        NONE,
        OFF,
        /** On, but nothing is connected that takes calls. */
        ALONE,
        /** Something takes the calls that is not known as a car, such as headphones. */
        OTHER,
        CAR,
    }

    /** [name] is the device as its owner called it. Empty if Android does not say. */
    data class Status(val state: State, val name: String = "", val address: String = "")

    /** The chosen car first, then what calls itself one. What says nothing about itself and takes calls is taken for the car. */
    fun status(connected: List<BtDevice>, vararg chosen: String?): Status {
        val car = connected.firstOrNull { one -> chosen.any { CarMac.same(one.address, it) } }
            ?: connected.firstOrNull { BtKind.isCar(it.deviceClass) }
            ?: connected.firstOrNull { !BtKind.isPersonal(it.deviceClass) }
        val shown = car ?: connected.firstOrNull() ?: return Status(State.ALONE)
        return Status(if (car != null) State.CAR else State.OTHER, shown.name.trim(), shown.address)
    }

    /** What the card of a call says when its voices are not heard in the car. Empty: a car or headphones have them. */
    fun heard(state: State, connecting: Boolean): String = when {
        state == State.CAR || state == State.OTHER -> ""
        connecting -> "Connecting the sound to your car…"
        state == State.ALONE -> "Sound on the phone. Your car is not connected"
        state == State.OFF -> "Sound on the phone. Bluetooth is off"
        else -> "Sound on the phone"
    }
}
