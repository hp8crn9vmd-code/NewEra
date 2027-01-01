package com.headswap.desk.link.bt

import com.headswap.desk.link.car.CarMac

/** Which paired device is the car, when it is connected and when it is left alone. Without android.*: checked by JVM tests. */
object CarReachPolicy {
    enum class Next {
        /** The car is there. */
        DONE,
        /** Somebody listens with headphones. They are not taken away. */
        LEAVE,
        /** Nothing that could be the car is paired with this phone. */
        NOT_PAIRED,
        CONNECT,
    }

    /**
     * The paired devices that can be this car, the likeliest first: what the head unit has said about itself over the cable,
     * then the chosen one, then the one that was there the last time, then what calls itself a car. The others are never
     * touched.
     */
    fun cars(paired: List<BtDevice>, told: String?, chosen: String?, last: String?): List<BtDevice> =
        (listOf(told, chosen, last).mapNotNull { known -> paired.firstOrNull { CarMac.same(it.address, known) } } +
            paired.filter { BtKind.isCar(it.deviceClass) })
            .distinctBy { it.address.uppercase() }.take(MOST)

    /** [connected] are the devices that take music or calls now. */
    fun next(connected: List<BtDevice>, cars: List<BtDevice>): Next = when {
        connected.any { one -> BtKind.isCar(one.deviceClass) || cars.any { CarMac.same(it.address, one.address) } } -> Next.DONE
        connected.any { BtKind.isWorn(it.deviceClass) } -> Next.LEAVE
        cars.isEmpty() -> Next.NOT_PAIRED
        else -> Next.CONNECT
    }

    /**
     * The pause before the next round, and null after the last one. The first is the time that a car needs which connects by
     * itself; to come in between would only slow it down.
     */
    fun pauseMs(round: Int): Long? = PAUSES_MS.getOrNull(round)

    /** After this many rounds without an answer the person hears about it. */
    fun noAnswer(round: Int) = round >= 3

    /**
     * Whether a link that has ended is brought back. One that is ended again right after it came back was ended by hand, in
     * the car or on the phone, and that is respected until the next trip.
     */
    fun bringBack(sinceBroughtBackMs: Long?, already: Int): Boolean =
        already < BACK_MOST && (sinceBroughtBackMs == null || sinceBroughtBackMs >= BY_HAND_MS)

    /** An address that a head unit can be reached under. Android and some head units give out placeholders instead. */
    fun address(text: String?): String? {
        val clean = text?.trim()?.replace('-', ':')?.uppercase() ?: return null
        if (!Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}").matches(clean)) return null
        return clean.takeUnless { it == "02:00:00:00:00:00" || it.toSet() == setOf('0', ':') || it.toSet() == setOf('F', ':') }
    }

    private const val MOST = 3
    private const val BACK_MOST = 3
    private const val BY_HAND_MS = 60_000L
    private val PAUSES_MS = longArrayOf(6_000, 15_000, 30_000, 60_000, 120_000, 300_000, 300_000, 300_000).toList()
}
