package com.headswap.desk.aa

/** Bridge settings set by the car choice in the "My car" section. */
data class CarSettings(
    val transcode: Boolean = true,
    val videoMode: VideoMode = VideoMode.DEFAULT,
    val aaDensity: Int = AaDensity.AUTO,
    val fps: FpsSetting = FpsSetting.DEFAULT,
    val musicRate: MusicRate = MusicRate.DEFAULT,
)

/**
 * Korean HUs are weak: at 30 frames and 48 kHz they drop USB, 15 frames and 32 kHz are recommended (h139, h218, h260).
 */
private val KOREAN = CarSettings(musicRate = MusicRate.HZ32)

/**
 * Confirmed cars (README, "Compatibility") and community-tested settings for each. Choosing a car writes [settings] to
 * AaPrefs at once, after which any setting can be changed manually. The same for all cars: transcoding and 15 frames
 * (1280×720 by default, cars with a special screen have their own resolution), music "Auto"; individual values only
 * where tested live. HU quirks the bridge detects itself (Hyundai CN7 - 32 kHz music in "Auto", VW ID - the bitrate
 * ceiling) are not duplicated here. The element name is stored in prefs: do not rename.
 */
enum class CarPreset(val settings: CarSettings = CarSettings()) {
    /** HU 1920×640 (h269). */
    CITROEN_C5_X(CarSettings(videoMode = VideoMode.WIDE_640)),
    /** Screen 1024×600, weak HU USB (h277): the bridge itself forces transcoding and an 800 kbit/s cap. */
    DONGFENG_DF6_2023(CarSettings(videoMode = VideoMode.R1024)),
    PEUGEOT_5008_2024,
    HONDA_BREEZE_2,
    /** h243: 1920×1080, "works decently". */
    HONDA_CRV_6(CarSettings(videoMode = VideoMode.R1080)),
    /** SEMIDRIVE X9, 1920×720 screen; with "Auto" frames there are stripes and flicker (h72). */
    HONDA_CRV_2026(CarSettings(videoMode = VideoMode.WIDE_HD)),
    HONDA_CRV_2026_HYBRID(CarSettings(videoMode = VideoMode.WIDE_HD)),
    /** 1920×1080, 30 frames. */
    HONDA_VEZEL_2022(CarSettings(videoMode = VideoMode.R1080)),
    HYUNDAI_ELANTRA_7(KOREAN),
    /** HSAE, portrait screen: 1280×480 runs fast (h86). */
    HYUNDAI_IX35_2021(KOREAN.copy(videoMode = VideoMode.WIDE)),
    JETTA_VS,
    KIA_K3_2023(KOREAN),
    KIA_SPORTAGE_ACE(KOREAN),

    /** Mazda Connect 2 from China (channel 20622111, h238/h359): the HU asks for 1280×480. */
    MAZDA_3_CN_2025(CarSettings(videoMode = VideoMode.WIDE)),
    /** Desay SV G6S: native screen 1728×648. */
    MAZDA_CX5_2025(CarSettings(videoMode = VideoMode.WIDE_MID)),
    /** alps, CarLife 4.1: 1920×720 (h166). */
    MAZDA_CX50(CarSettings(videoMode = VideoMode.WIDE_HD)),
    /** yftech: worked at 15 frames (h10, h41). */
    MITSUBISHI_OUTLANDER_4(CarSettings()),
    SKODA_KAMIQ_GT_2021,
    /** CNS3 asks for 2:1, 1280×640 (h292); hangs at 1080p (h305). */
    SKODA_OCTAVIA_PRO(CarSettings(videoMode = VideoMode.WIDE_2_1)),
    /**
     * HSAE 21070007, 1920×720 (h420): the Xiaomi encoder fails at 1920×720, the HU ignores the SPS crop and takes the
     * top 720 lines - direct passthrough with margins at the bottom.
     */
    TOYOTA_COROLLA_CROSS_2024(CarSettings(transcode = false, videoMode = VideoMode.WIDE_HD)),
    TOYOTA_LEVIN,
    /** China: 1920×1080, 30 frames (the owner, 18.10). */
    VW_BORA_2021(CarSettings(videoMode = VideoMode.R1080)),
    /** 1920×1080, the rest "Auto". */
    VW_GOLF_8_PRO(CarSettings(videoMode = VideoMode.R1080)),
    VW_ID_UNYX,
    VW_LAMANDO_L,
    VW_SAGITAR_2021,
    VW_TROC_2026,
    VW_THARU_XR,

    /** VW CNS3: CarLife window 2240×976 on a 2240×1260 screen. */
    VW_TIGUAN_L_PRO(CarSettings(videoMode = VideoMode.WIDE_976));

    companion object {
        /** By name from prefs; unknown/empty = no car chosen. */
        fun parse(key: String?): CarPreset? = values().firstOrNull { it.name == key }
    }
}
