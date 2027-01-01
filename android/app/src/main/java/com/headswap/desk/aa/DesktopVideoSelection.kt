package com.headswap.desk.aa

import kotlin.math.roundToInt

/** Limits apply only to a parent desktop; child map buffers have their own larger budget. */
object DesktopGeometryPolicy {
    const val MIN_WIDTH = 640
    const val MAX_WIDTH = 1920
    const val MIN_HEIGHT = 480
    const val MAX_HEIGHT = 1080
    const val MIN_DENSITY = 96
    const val MAX_DENSITY = 640
    fun accepts(width: Int, height: Int): Boolean =
        width in MIN_WIDTH..MAX_WIDTH && height in MIN_HEIGHT..MAX_HEIGHT &&
            width >= height && width % 2 == 0 && height % 2 == 0
    /**
     * The shape of the car's screen within the limits: a larger screen (VW CNS3: 2240×976) gets a smaller picture, a small
     * one (800×400) a larger one, and a very wide one (2560×600) the widest there is. The head unit scales it to its screen,
     * so only the shape decides whether circles stay round. null for an upright or an unreadable screen.
     */
    fun fit(width: Int, height: Int): CarPicture? {
        if (width < SMALLEST || height < SMALLEST || width < height) return null
        val down = minOf(1.0, MAX_WIDTH.toDouble() / width, MAX_HEIGHT.toDouble() / height)
        val up = maxOf(1.0, MIN_WIDTH / (width * down), MIN_HEIGHT / (height * down))
        val scale = down * minOf(up, MAX_WIDTH / (width * down))
        fun even(value: Int) = (value * scale + 1e-6).toInt() / 2 * 2
        return CarPicture(even(width).coerceIn(MIN_WIDTH, MAX_WIDTH), even(height).coerceIn(MIN_HEIGHT, MAX_HEIGHT))
            .takeIf { accepts(it.width, it.height) }
    }
    /** The same shape in sizes that nearly every phone encodes: both sides in whole blocks of 16. */
    fun easier(picture: CarPicture): List<CarPicture> = listOf(1600, 1280, 960).filter { it < picture.width }.mapNotNull { width ->
        val height = (picture.height.toDouble() * width / picture.width / 16).roundToInt() * 16
        CarPicture(width, height).takeIf { accepts(width, height) }
    }
    /** A smaller number is no screen of a car. */
    private const val SMALLEST = 240
    fun requireDimensions(width: Int, height: Int) {
        require(accepts(width, height)) {
            "Landscape size ${MIN_WIDTH}–${MAX_WIDTH} × ${MIN_HEIGHT}–${MAX_HEIGHT} with even sides required"
        }
    }
    fun requireDensity(density: Int) {
        require(density in MIN_DENSITY..MAX_DENSITY) { "Desktop density must be between $MIN_DENSITY and $MAX_DENSITY DPI" }
    }
    // Retain the previous automatic scale for existing 480p/720p/900p profiles.
    fun density(height: Int): Int = (160.0 * height / 900).roundToInt().coerceIn(120, MAX_DENSITY)
}

enum class DesktopResolution(val title: String, val width: Int, val height: Int, val detail: String = "") {
    AUTO("Automatic", 1280, 720, "The size that suits your car. Recommended"),
    R800_480("800 × 480", 800, 480, "Small and older screens"),
    R1024_768("1024 × 768", 1024, 768, "Nearly square screens"),
    R1280_720("1280 × 720", 1280, 720, "HD"),
    R1600_900("1600 × 900", 1600, 900, "Sharper than HD"),
    R1920_720("1920 × 720", 1920, 720, "Extra wide screens"),
    R1920_1080("1920 × 1080", 1920, 1080, "Full HD, for a good connection"),
    CUSTOM("Other size…", 1280, 720);
    companion object {
        /** Fallback size when the head unit reports none, and for custom-size defaults. */
        val DEFAULT = R1280_720
        /** Unless the user picked a size, use exactly what the head unit asks for in VIDEO_ENCODER_INIT. */
        val INITIAL = AUTO
        fun restore(value: String?): DesktopResolution = entries.firstOrNull { it.name == value } ?: INITIAL

        /** What the phone can encode, the choice in use included. If the phone tells nothing, everything is offered. */
        fun offered(chosen: DesktopResolution, encodes: (Int, Int) -> Boolean): List<DesktopResolution> {
            val possible = entries.filter { it == AUTO || it == CUSTOM || encodes(it.width, it.height) }
            return if (possible.size <= 2) entries.toList() else entries.filter { it in possible || it == chosen }
        }
    }
}

/** The size of everything on the car screen relative to the automatic one, so it stays right on another screen. */
enum class InterfaceSize(val title: String, val percent: Int, val detail: String = "") {
    AUTOMATIC("Automatic", 100, "Follows the car screen. Recommended"),
    SMALLER("Smaller", 85, "More fits on the screen"),
    LARGER("Larger", 120, "Easier to read and to touch"),
    LARGEST("Largest", 145);
    companion object {
        fun of(percent: Int): InterfaceSize = entries.firstOrNull { it.percent == percent } ?: AUTOMATIC
    }
}

/** Upper limits with a name. The bridge still goes lower by itself on a weak connection. */
enum class PictureQuality(val title: String, val mbps: Int, val detail: String) {
    SMOOTH("Smooth", 4, "For a weak wireless connection"),
    BALANCED("Balanced", 8, "Sharp and steady. Recommended"),
    BEST("Best", 16, "The sharpest, for a cable or fast Wi-Fi");
    companion object {
        fun of(mbps: Int): PictureQuality? = entries.firstOrNull { it.mbps == mbps }
        fun label(mbps: Int): String = of(mbps)?.title ?: "Up to $mbps Mbps"
    }
}

/** Raw Surface, encoded pixels and touch space have identical dimensions. */
data class NativeDesktopGeometry(override val outW: Int, override val outH: Int) : VideoGeometry {
    init { DesktopGeometryPolicy.requireDimensions(outW, outH) }
    override val aaW = outW
    override val aaH = outH
    override val aaResolution = "${outW}x$outH"
    override val marginW = 0
    override val marginH = 0
    override val density = DesktopGeometryPolicy.density(outH)
    override val bitrate = DesktopVideoQuality.BITRATE_CEILING_BPS
    override val label = "Desktop ${outW}x$outH"
    override fun describe(densityOverride: Int): String =
        "Desktop: Surface ${outW}x$outH -> CarLife ${outW}x$outH, dpi ${densityFor(densityOverride)}, no crop or scaling"
}

/** Immutable preference snapshot; first INIT (or START fallback) locks one transport session. */
class DesktopVideoSelection(val resolution: DesktopResolution, val densityOverride: Int,
    val customWidth: Int = DesktopResolution.DEFAULT.width, val customHeight: Int = DesktopResolution.DEFAULT.height,
    val size: InterfaceSize = InterfaceSize.AUTOMATIC) {
    init {
        if (densityOverride != 0) DesktopGeometryPolicy.requireDensity(densityOverride)
        if (resolution == DesktopResolution.CUSTOM) DesktopGeometryPolicy.requireDimensions(customWidth, customHeight)
    }
    private var selected: NativeDesktopGeometry? = null
    fun initialGeometry() = if (resolution == DesktopResolution.CUSTOM) NativeDesktopGeometry(customWidth, customHeight)
        else NativeDesktopGeometry(resolution.width, resolution.height)
    /**
     * The person's size, else the size known for the [car], else what the head unit asks for, else what it asked for last
     * time ([seen]). An automatic size that this phone does not encode ([encodes]) would be no picture at all: then the same
     * shape in an easier size takes its place.
     */
    @Synchronized fun resolve(width: Int = 0, height: Int = 0, car: CarPicture? = null, seen: HeadUnitScreen? = null,
        encodes: (Int, Int) -> Boolean = { _, _ -> true }): NativeDesktopGeometry = selected ?: run {
        val fitting = if (resolution == DesktopResolution.AUTO) listOfNotNull(car, DesktopGeometryPolicy.fit(width, height)
            ?: seen?.let { DesktopGeometryPolicy.fit(it.width, it.height) }) else emptyList()
        val result = (fitting + fitting.flatMap(DesktopGeometryPolicy::easier))
            .firstOrNull { DesktopGeometryPolicy.accepts(it.width, it.height) && encodes(it.width, it.height) }
            ?.let { NativeDesktopGeometry(it.width, it.height) } ?: initialGeometry()
        selected = result
        result
    }
    // The legacy ADB path uses the AA R720 geometry, whose AA preset density is not our desktop AUTO scale.
    fun densityFor(mode: VideoGeometry): Int = if (densityOverride != 0) densityOverride
        else (DesktopGeometryPolicy.density(mode.outH) * size.percent / 100.0).roundToInt()
            .coerceIn(DesktopGeometryPolicy.MIN_DENSITY, DesktopGeometryPolicy.MAX_DENSITY)
}
