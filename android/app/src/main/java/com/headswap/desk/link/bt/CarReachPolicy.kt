package com.headswap.desk.link.bt

import com.headswap.desk.link.car.CarMac

/** Which paired device is the car, when it is connected and when it is left alone. Without android.*: checked by JVM tests. */
object CarReachPolicy {
    enum class Next {
        /** The car is there, for music and for calls. */
        DONE,
        /** The car plays the music of the phone, and nobody takes its calls. Some cars forget the second half. */
        CALLS_MISSING,
        /** Somebody listens with headphones. They are not taken away. */
        LEAVE,
        /** The head unit has said who it is and waits for the phone to pair with it. */
        PAIR,
        /** Nothing that could be the car is paired with this phone. */
        NOT_PAIRED,
        CONNECT,
    }

    /**
     * The paired devices that can be this car, the likeliest first: what the head unit has said about itself over the cable,
     * then the one that the person called their car, then the head unit chosen for a connection without a cable, then the one
     * that was there the last time, then what calls itself a car. The others are never touched.
     */
    fun cars(paired: List<BtDevice>, told: String?, mine: String?, chosen: String?, last: String?): List<BtDevice> =
        (listOf(told, mine, chosen, last).mapNotNull { known -> paired.firstOrNull { CarMac.same(it.address, known) } } +
            paired.filter { BtKind.isCar(it.deviceClass) })
            .distinctBy { it.address.uppercase() }.take(MOST)

    /** A watch takes calls beside the car and is no reason to leave the car without them. Headphones are. */
    private fun speaks(one: BtDevice) = one.calls && (BtKind.isWorn(one.deviceClass) || !BtKind.isPersonal(one.deviceClass))

    /** The car among the devices that are [connected]. */
    fun there(connected: List<BtDevice>, cars: List<BtDevice>): BtDevice? =
        connected.firstOrNull { one -> cars.any { CarMac.same(it.address, one.address) } } ?: connected.firstOrNull { BtKind.isCar(it.deviceClass) }

    /**
     * [connected] are the devices that take music or calls now. [toPair]: the head unit has told its address, is not paired,
     * and nobody has been asked about it yet. Cars that are paired come first: the Bluetooth of the car and the head unit with
     * CarLife can be two devices.
     */
    fun next(connected: List<BtDevice>, cars: List<BtDevice>, toPair: Boolean = false, round: Int = 0): Next = when {
        there(connected, cars) != null -> if (connected.any(::speaks)) Next.DONE else Next.CALLS_MISSING
        connected.any { BtKind.isWorn(it.deviceClass) } -> Next.LEAVE
        toPair && (cars.isEmpty() || round >= PAIRED_FIRST) -> Next.PAIR
        cars.isEmpty() -> Next.NOT_PAIRED
        else -> Next.CONNECT
    }

    /**
     * The pause before a car that plays only the music is asked to take the calls too, null if it has been asked often
     * enough. The first is long: many cars connect one half some seconds after the other. Who has switched “Phone calls” off
     * for it in Android wants it like that.
     */
    fun callsPauseMs(asked: Int): Long? = CALLS_MS.getOrNull(asked)

    /**
     * Whether a question about pairing counts as answered. A head unit that is out of reach or not ready has not been seen by
     * anybody, so it is tried again. After a real answer, also a “no”, only the person can begin anew.
     */
    fun answered(reason: Int) = reason != REMOTE_DOWN && reason != DISCOVERING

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

    /** How many returns still count. After a link that has held for a good while it begins anew, so a long trip has no last one. */
    fun backs(sinceBroughtBackMs: Long?, already: Int): Int = if (sinceBroughtBackMs != null && sinceBroughtBackMs >= STEADY_MS) 0 else already

    /**
     * What a CarLife head unit says about its own Bluetooth (HU_BT_PAIR_INFO). It is on and [ASKS] whether the phone is ready.
     * Only after the answer does it let a phone pair, and says that it is [READY]. Then it is connected, [DONE].
     */
    object Talk {
        const val ASKS = 0
        const val READY = 1
        const val DONE = 2
        /** Two ends that answer each other for ever help nobody. */
        private const val ANSWERS_MOST = 6

        fun answers(status: Int?, already: Int): Boolean = (status == ASKS || status == READY) && already < ANSWERS_MOST

        /** The pause before the car is called or paired. One that still waits for the answer is not ready yet. */
        fun pauseMs(status: Int?): Long = when (status) { ASKS -> 8_000L; READY -> 1_000L; else -> 3_000L }
    }

    /**
     * Whether the head unit is asked to begin with the pairing itself. It has said that it can ([able]), and nobody has come so
     * far: nothing is paired, or what is paired does not answer. Once for a trip.
     */
    fun askHeadUnit(able: Boolean, asked: Boolean, cars: List<BtDevice>, round: Int): Boolean =
        able && !asked && (cars.isEmpty() || round >= PAIRED_FIRST)

    /** Why there are no calls in a car that is called in vain. */
    enum class Why {
        /** “Phone calls” is switched off for this car in Android, by the person or by a phone that asked at the pairing. */
        CALLS_OFF,
        /** It plays the music and has not taken the calls: that is decided in the car. */
        MUSIC_ONLY,
        /** Off, out of reach, busy with another phone, or it has forgotten this one. */
        SILENT,
    }

    /** [allowed]: what Android says about the calls of this car, null if it says nothing. */
    fun why(music: Boolean, allowed: Boolean?): Why = if (allowed == false) Why.CALLS_OFF else if (music) Why.MUSIC_ONLY else Why.SILENT

    /** An address that a head unit can be reached under. Android and some head units give out placeholders instead. */
    fun address(text: String?): String? {
        val clean = text?.trim()?.replace('-', ':')?.uppercase() ?: return null
        if (!Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}").matches(clean)) return null
        return clean.takeUnless { it == "02:00:00:00:00:00" || it.toSet() == setOf('0', ':') || it.toSet() == setOf('F', ':') }
    }

    private const val MOST = 3
    private const val PAIRED_FIRST = 2
    private const val STEADY_MS = 600_000L
    /** BluetoothDevice.UNBOND_REASON_REMOTE_DEVICE_DOWN and …_DISCOVERY_IN_PROGRESS. Android tells them, and hides their names. */
    private const val REMOTE_DOWN = 4
    private const val DISCOVERING = 5
    private val CALLS_MS = longArrayOf(20_000, 60_000).toList()
    private const val BACK_MOST = 3
    private const val BY_HAND_MS = 60_000L
    private val PAUSES_MS = longArrayOf(6_000, 15_000, 30_000, 60_000, 120_000, 300_000, 300_000, 300_000).toList()
}
