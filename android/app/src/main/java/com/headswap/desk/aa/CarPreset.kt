package com.headswap.desk.aa

import com.headswap.desk.R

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
enum class CarPreset(val titleRes: Int, val settings: CarSettings = CarSettings()) {
    /** HU 1920×640 (h269). */
    CITROEN_C5_X(R.string.car_citroen_c5_x, CarSettings(videoMode = VideoMode.WIDE_640)),
    /** Screen 1024×600, weak HU USB (h277): the bridge itself forces transcoding and an 800 kbit/s cap. */
    DONGFENG_DF6_2023(R.string.car_dongfeng_df6_2023, CarSettings(videoMode = VideoMode.R1024)),
    PEUGEOT_5008_2024(R.string.car_peugeot_5008_2024),
    HONDA_BREEZE_2(R.string.car_honda_breeze_2),
    /** h243: 1920×1080, "works decently". */
    HONDA_CRV_6(R.string.car_honda_crv_6, CarSettings(videoMode = VideoMode.R1080)),
    /** SEMIDRIVE X9, 1920×720 screen; with "Auto" frames there are stripes and flicker (h72). */
    HONDA_CRV_2026(R.string.car_honda_crv_2026, CarSettings(videoMode = VideoMode.WIDE_HD)),
    HONDA_CRV_2026_HYBRID(R.string.car_honda_crv_2026_hybrid, CarSettings(videoMode = VideoMode.WIDE_HD)),
    /** 1920×1080, 30 frames. */
    HONDA_VEZEL_2022(R.string.car_honda_vezel_2022, CarSettings(videoMode = VideoMode.R1080)),
    HYUNDAI_ELANTRA_7(R.string.car_hyundai_elantra_7, KOREAN),
    /** HSAE, portrait screen: 1280×480 runs fast (h86). */
    HYUNDAI_IX35_2021(R.string.car_hyundai_ix35_2021, KOREAN.copy(videoMode = VideoMode.WIDE)),
    JETTA_VS(R.string.car_jetta_vs),
    KIA_K3_2023(R.string.car_kia_k3_2023, KOREAN),
    KIA_SPORTAGE_ACE(R.string.car_kia_sportage_ace, KOREAN),

    /** Mazda Connect 2 from China (channel 20622111, h238/h359): the HU asks for 1280×480. */
    MAZDA_3_CN_2025(R.string.car_mazda_3_cn_2025, CarSettings(videoMode = VideoMode.WIDE)),
    /** Desay SV G6S: native screen 1728×648. */
    MAZDA_CX5_2025(R.string.car_mazda_cx5_2025, CarSettings(videoMode = VideoMode.WIDE_MID)),
    /** alps, CarLife 4.1: 1920×720 (h166). */
    MAZDA_CX50(R.string.car_mazda_cx50, CarSettings(videoMode = VideoMode.WIDE_HD)),
    /** yftech: worked at 15 frames (h10, h41). */
    MITSUBISHI_OUTLANDER_4(R.string.car_mitsubishi_outlander_4, CarSettings()),
    SKODA_KAMIQ_GT_2021(R.string.car_skoda_kamiq_gt_2021),
    /** CNS3 asks for 2:1, 1280×640 (h292); hangs at 1080p (h305). */
    SKODA_OCTAVIA_PRO(R.string.car_skoda_octavia_pro, CarSettings(videoMode = VideoMode.WIDE_2_1)),
    /**
     * HSAE 21070007, 1920×720 (h420): the Xiaomi encoder fails at 1920×720, the HU ignores the SPS crop and takes the
     * top 720 lines - direct passthrough with margins at the bottom.
     */
    TOYOTA_COROLLA_CROSS_2024(R.string.car_toyota_corolla_cross_2024, CarSettings(transcode = false, videoMode = VideoMode.WIDE_HD)),
    TOYOTA_LEVIN(R.string.car_toyota_levin),
    /** China: 1920×1080, 30 frames (the owner, 18.10). */
    VW_BORA_2021(R.string.car_vw_bora_2021, CarSettings(videoMode = VideoMode.R1080)),
    /** 1920×1080, the rest "Auto". */
    VW_GOLF_8_PRO(R.string.car_vw_golf_8_pro, CarSettings(videoMode = VideoMode.R1080)),
    VW_ID_UNYX(R.string.car_vw_id_unyx),
    VW_LAMANDO_L(R.string.car_vw_lamando_l),
    VW_SAGITAR_2021(R.string.car_vw_sagitar_2021),
    VW_TROC_2026(R.string.car_vw_troc_2026),
    VW_THARU_XR(R.string.car_vw_tharu_xr),

    /** VW CNS3: CarLife window 2240×976 on a 2240×1260 screen. */
    VW_TIGUAN_L_PRO(R.string.car_vw_tiguan_l_pro, CarSettings(videoMode = VideoMode.WIDE_976));

    companion object {
        /** By name from prefs; unknown/empty = no car chosen. */
        fun parse(key: String?): CarPreset? = values().firstOrNull { it.name == key }
    }
}
