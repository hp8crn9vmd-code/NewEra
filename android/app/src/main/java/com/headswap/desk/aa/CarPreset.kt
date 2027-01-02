package com.headswap.desk.aa

/** A size of the picture that drivers of this car use. */
data class CarPicture(val width: Int, val height: Int)

/** What NewEra does differently in a certain car. Without a value the general rule applies. */
data class CarSettings(
    /** null: the size the head unit asks for. */
    val picture: CarPicture? = null,
    val maxFps: Int? = null,
    val musicRate: MusicRate = MusicRate.DEFAULT,
    /** The final H.264 in the limited colour range: with the full one the picture of the CR-V 2026 pulses. */
    val limitedRange: Boolean = false,
    /** CR-V 2026: frames on an even grid, and at most 6 Mbit/s over Wi-Fi without trying for more. */
    val steadyPace: Boolean = false,
)

private val SMALL_WIDE = CarPicture(1280, 480)
private val TWO_TO_ONE = CarPicture(1280, 640)
private val WIDE_HD = CarPicture(1920, 720)
private val FULL_HD = CarPicture(1920, 1080)

/** Korean head units are weak: with music at 48 kHz they drop USB (h139, h218, h260). */
private val KOREAN = CarSettings(musicRate = MusicRate.HZ32)

/** SEMIDRIVE X9: stripes and flicker with other values (h72, logs of 5-10 November 2026). */
private val CRV_2026 = CarSettings(WIDE_HD, maxFps = 30, limitedRange = true, steadyPace = true)

/**
 * The cars and their settings from HeadSwap (`CarPreset`, GPL-3.0), where drivers tried them; hNNN is the report there. The
 * two of BYD have sources of their own.
 * Only what concerns a desktop is here: NewEra always encodes once and picks the density itself. A size that HeadSwap
 * merely has by default is left out, then the head unit decides. What the bridge finds out by itself (`hu…` in
 * [AaBridgeCore], [HeadUnitVideoLimits]) is not repeated. The names are stored in the settings: do not rename them.
 */
enum class CarPreset(val title: String, val settings: CarSettings = CarSettings()) {
    /**
     * The car that DiLink-Auto was tested in: the entry-level DiLink 4.0 with 1280×800, H.264 up to 1080 lines and Wi-Fi at
     * 2.4 GHz (github.com/andersonlucasg3/dilink-auto-android, "Tested hardware"). Not yet tried with NewEra. Over CarLink the
     * car names its size itself; this is for CarLife on it, with NewEra Emulator.
     */
    BYD_QIN_PLUS_2023("BYD Qin PLUS DM-i 2023 (DiLink 4.0)", CarSettings(CarPicture(1280, 800), maxFps = 30)),
    /** The BYD with Baidu CarLife from the factory, named in Baidu's own code for head units. Not yet tried with NewEra. */
    BYD_SONG_2015("BYD Song, from November 2015"),
    /** The head unit is 1920×640 (h269). */
    CITROEN_C5_X("Citroen C5 X", CarSettings(CarPicture(1920, 640))),
    /** 1024×600 and a weak USB (h277); the bridge limits the bitrate by itself. */
    DONGFENG_DF6_2023("Dongfeng DF6 2023", CarSettings(CarPicture(1024, 600))),
    PEUGEOT_5008_2024("Peugeot 5008 2024 (Dongfeng)"),
    HONDA_BREEZE_2("Honda Breeze, 2nd generation"),
    /** h243. */
    HONDA_CRV_6("Honda CR-V, 6th generation before 2026", CarSettings(FULL_HD)),
    HONDA_CRV_2026("Honda CR-V 2026 1.5T", CRV_2026),
    HONDA_CRV_2026_HYBRID("Honda CR-V 2026 Hybrid", CRV_2026),
    /** The car of HeadSwap's author. */
    HONDA_VEZEL_2022("Honda Vezel 2022–2024 (GAC)", CarSettings(CarPicture(1280, 720))),
    /** CN7 with a weak link (h638). */
    HYUNDAI_ELANTRA_7("Hyundai Elantra, 7th generation before the facelift", KOREAN.copy(picture = SMALL_WIDE)),
    /** HSAE, upright screen: 1280×480 runs fast (h86). */
    HYUNDAI_IX35_2021("Hyundai ix35 2021", KOREAN.copy(picture = SMALL_WIDE)),
    /** Upright, 960×1280 with the climate controls over the last 130 lines: 960×1152 is not stretched (h670). */
    HYUNDAI_TUCSON_NX4C("Hyundai Tucson NX4c", KOREAN.copy(picture = CarPicture(960, 1152))),
    JETTA_VS("Jetta VS5 / VS7 (Baidu CarLife)"),
    KIA_K3_2023("Kia K3 2023", KOREAN),
    KIA_SPORTAGE_ACE("Kia Sportage Ace", KOREAN),
    /** Mazda Connect 2 from China asks for 1280×480 (h238, h359). */
    MAZDA_3_CN_2025("Mazda 3 2025 (China)", CarSettings(SMALL_WIDE)),
    /** Desay SV G6S asks for 1280×480; with its native 1728×648 the video stopped for some drivers. */
    MAZDA_CX5_2025("Mazda CX-5 2025–2026", CarSettings(SMALL_WIDE)),
    /** h166. */
    MAZDA_CX50("Mazda CX-50", CarSettings(WIDE_HD)),
    MITSUBISHI_OUTLANDER_4("Mitsubishi Outlander 4 2022"),
    SKODA_KAMIQ_GT_2021("Skoda Kamiq GT 2021"),
    /** CNS3 asks for 2:1 (h292) and hangs with 1080 lines (h305). */
    SKODA_OCTAVIA_PRO("Skoda Octavia Pro", CarSettings(TWO_TO_ONE)),
    TOYOTA_BZ4X("Toyota bZ4X"),
    /** h420. */
    TOYOTA_COROLLA_CROSS_2024("Toyota Corolla Cross 2024–2025", CarSettings(WIDE_HD)),
    TOYOTA_LEVIN("Toyota Levin"),
    /** Desay G6SA: with 1280×480 everything is large (h1066). */
    TOYOTA_RAV4_2025("Toyota RAV4 2025", CarSettings(WIDE_HD)),
    VW_BORA_2021("Volkswagen Bora 2021", CarSettings(FULL_HD)),
    VW_DISCOVER_PRO_9_2("Volkswagen with Discover Pro 9.2", CarSettings(TWO_TO_ONE)),
    VW_GOLF_8_PRO("Volkswagen Golf 8 Pro 2021", CarSettings(FULL_HD)),
    VW_GOLF_8_R_LINE("Volkswagen Golf 8 R-Line", CarSettings(TWO_TO_ONE)),
    /** The bridge limits the bitrate by the size of key frames. */
    VW_ID_UNYX("Volkswagen ID. Unyx"),
    VW_LAMANDO_L("Volkswagen Lamando L"),
    VW_SAGITAR_2021("Volkswagen Sagitar 2021–2022, before the facelift"),
    VW_TAYRON_GTE_2020("Volkswagen Tayron GTE 2020 (MIB 2.5)"),
    VW_TROC_2026("Volkswagen T-Roc 2026"),
    VW_THARU_XR("Volkswagen Tharu XR 2025–2026"),
    /** The window is 2240×976, wider than one desktop. The head unit stretches the same shape to it (h529). */
    VW_TIGUAN_L_PRO("Volkswagen Tiguan L Pro / Teramont Pro", CarSettings(CarPicture(1920, 836)));

    companion object {
        /** By name from prefs; unknown/empty = no car chosen. */
        fun parse(key: String?): CarPreset? = entries.firstOrNull { it.name == key }

        /**
         * The firmware channel of the head unit, only where all logs with it come from one model. Enough for the settings,
         * which belong to the head unit. Not enough to say which car it is: others may have the same head unit.
         */
        private val CHANNELS = mapOf(
            "20832125" to HONDA_VEZEL_2022,
            "20582118" to CITROEN_C5_X,
            "20022179" to HYUNDAI_ELANTRA_7,
            // The upright Tucson. 20022188 (Mobis CCNC) is another head unit with 1920×720.
            "20022161" to HYUNDAI_TUCSON_NX4C,
            "20022162" to HYUNDAI_TUCSON_NX4C,
            "21050015" to TOYOTA_RAV4_2025,
            "21050016" to TOYOTA_BZ4X,
            "21070007" to TOYOTA_COROLLA_CROSS_2024,
        )

        /** Head units that several models share: a hint for the person, never a decision. */
        private val SHARED_CHANNELS = mapOf(
            "20211100" to listOf(BYD_SONG_2015),
            "20622116" to listOf(MAZDA_CX5_2025),
            "20622111" to listOf(MAZDA_3_CN_2025),
            "21520001" to listOf(MAZDA_CX50),
            "20022155" to listOf(HYUNDAI_IX35_2021),
            "20832121" to listOf(HONDA_BREEZE_2),
            "21580005" to listOf(HONDA_CRV_6, HONDA_CRV_2026, HONDA_CRV_2026_HYBRID),
            "20082124" to listOf(JETTA_VS),
            "20082123" to listOf(VW_BORA_2021),
            "20082130" to listOf(VW_LAMANDO_L),
            "20082122" to listOf(VW_THARU_XR),
            "20082141" to listOf(VW_TIGUAN_L_PRO),
        )

        fun byChannel(channel: String?): CarPreset? = CHANNELS[channel]

        /** Cars seen with this head unit: a hint for the person, never a statement. */
        fun seenWith(channel: String?): List<CarPreset> = CHANNELS[channel]?.let(::listOf) ?: SHARED_CHANNELS[channel].orEmpty()
    }
}

/** What the person decided about the car with one head unit. It always comes before what the head unit says. */
data class CarChoice(val automatic: Boolean, val car: CarPreset? = null) {
    /** The car whose settings count, with the channel of the head unit that is connected. */
    fun inUse(channel: String?): CarPreset? = if (automatic) CarPreset.byChannel(channel) else car

    val stored: String? get() = if (automatic) null else car?.name ?: OTHER

    companion object {
        val AUTOMATIC = CarChoice(true)
        /** A car without settings of its own, also when the head unit looks like a known one. */
        val OTHER_CAR = CarChoice(false)
        private const val OTHER = "OTHER"

        fun parse(value: String?): CarChoice = when {
            value == OTHER -> OTHER_CAR
            else -> CarPreset.parse(value)?.let { CarChoice(false, it) } ?: AUTOMATIC
        }
    }
}

/**
 * The choices of the person, each for the head unit it was made for: in a rented car the own one must neither be shown nor
 * set the picture. [next] was made before any connection and goes to the first head unit that connects without a choice.
 */
data class CarChoices(val next: CarChoice = CarChoice.AUTOMATIC, val byChannel: Map<String, CarChoice> = emptyMap()) {
    fun of(channel: String?): CarChoice = byChannel[key(channel)] ?: next

    /** The head unit is connected: from now on [next] is its choice alone. */
    fun connected(channel: String?): CarChoices =
        if (next.automatic || key(channel) in byChannel) this else CarChoices(byChannel = byChannel + (key(channel) to next))

    fun choose(last: HeadUnitId?, choice: CarChoice): CarChoices = when {
        last == null -> copy(next = choice)
        choice.automatic -> CarChoices(byChannel = byChannel - key(last.channel))
        else -> CarChoices(byChannel = byChannel + (key(last.channel) to choice))
    }

    /** For the settings; [next] is stored apart, where earlier versions kept the only choice. */
    val storedByChannel: String get() = byChannel.entries.joinToString(",") { "${it.key}:${it.value.stored}" }

    companion object {
        /** A few head units send no channel; they share the empty one. */
        internal fun key(channel: String?) = channel.orEmpty().filter { it.isLetterOrDigit() }

        fun parse(next: String?, byChannel: String?) = CarChoices(CarChoice.parse(next), byChannel.orEmpty().split(',')
            .filter { ':' in it }.associate { it.substringBefore(':') to CarChoice.parse(it.substringAfter(':')) }
            .filterValues { !it.automatic })
    }
}

/** What a head unit said about its own screen: the size and the frames that it asks for. */
data class HeadUnitScreen(val width: Int, val height: Int, val fps: Int = 0) {
    override fun toString() = "${width}x$height@$fps"

    companion object {
        /** null for a head unit that asks for nothing in particular. */
        fun of(width: Int, height: Int, fps: Int): HeadUnitScreen? =
            if (width in 1..MAX && height in 1..MAX) HeadUnitScreen(width, height, fps.coerceIn(0, 120)) else null
        internal fun parse(value: String): HeadUnitScreen? = value.split('x', '@').map { it.toIntOrNull() }
            .takeIf { it.size == 3 && null !in it }?.let { (w, h, fps) -> of(w!!, h!!, fps!!) }
        private const val MAX = 8192
    }
}

/** The screens of the head units that were connected, the last one at the end. */
data class HeadUnitScreens(private val byChannel: Map<String, HeadUnitScreen> = emptyMap()) {
    fun of(channel: String?): HeadUnitScreen? = byChannel[CarChoices.key(channel)]

    fun with(channel: String?, screen: HeadUnitScreen): HeadUnitScreens {
        val key = CarChoices.key(channel)
        return HeadUnitScreens(((byChannel - key).entries.toList().takeLast(KEPT - 1).associate { it.key to it.value }) + (key to screen))
    }

    val stored: String get() = byChannel.entries.joinToString(",") { "${it.key}:${it.value}" }

    companion object {
        private const val KEPT = 12
        fun parse(value: String?) = HeadUnitScreens(value.orEmpty().split(',').filter { ':' in it }.mapNotNull { line ->
            HeadUnitScreen.parse(line.substringAfter(':'))?.let { line.substringBefore(':') to it }
        }.toMap())
    }
}

/** The head unit of the last connection. Its own name is left out: it may be that of another car. */
data class HeadUnitId(val channel: String?, val atMs: Long)
