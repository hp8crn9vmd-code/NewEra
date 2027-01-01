package com.headswap.desk.aa

import kotlin.math.roundToInt

/**
 * Limits apply only to a parent desktop; child map buffers have their own larger budget. They belong to the two sides and
 * not to width and height, so an upright screen is as good as a wide one.
 */
object DesktopGeometryPolicy {
    const val MIN_LONG = 640
    const val MAX_LONG = 1920
    const val MIN_SHORT = 400
    const val MAX_SHORT = 1080
    /** Smaller screens get a larger picture, so that text has enough pixels. Only a very wide one stays below. */
    private const val READABLE_SHORT = 480
    const val MIN_DENSITY = 96
    const val MAX_DENSITY = 640
    fun accepts(width: Int, height: Int): Boolean =
        maxOf(width, height) in MIN_LONG..MAX_LONG && minOf(width, height) in MIN_SHORT..MAX_SHORT && width % 2 == 0 && height % 2 == 0
    /**
     * The shape of the car's screen within the limits: a larger screen (VW CNS3: 2240×976) gets a smaller picture, a small
     * one (800×400) a larger one, and a very wide one (2560×600) the widest there is. The head unit scales it to its screen,
     * so only the shape decides whether circles stay round and whether the screen is filled. null for an unreadable screen.
     */
    fun fit(width: Int, height: Int): CarPicture? {
        if (width < SMALLEST || height < SMALLEST) return null
        val long = maxOf(width, height)
        val short = minOf(width, height)
        val down = minOf(1.0, MAX_LONG.toDouble() / long, MAX_SHORT.toDouble() / short)
        val up = maxOf(1.0, MIN_LONG / (long * down), READABLE_SHORT / (short * down))
        val scale = down * minOf(up, MAX_LONG / (long * down))
        fun even(value: Int, limits: IntRange) = ((value * scale + 1e-6).toInt() / 2 * 2).coerceIn(limits)
        val a = even(long, MIN_LONG..MAX_LONG)
        val b = even(short, MIN_SHORT..MAX_SHORT)
        return (if (width >= height) CarPicture(a, b) else CarPicture(b, a)).takeIf { accepts(it.width, it.height) }
    }
    /** The same shape in sizes that nearly every phone encodes: both sides in whole blocks of 16. */
    fun easier(picture: CarPicture): List<CarPicture> {
        val wide = picture.width >= picture.height
        val long = maxOf(picture.width, picture.height)
        val short = minOf(picture.width, picture.height)
        return listOf(1600, 1280, 960).filter { it < long }.map { side ->
            val other = (short.toDouble() * side / long / 16).roundToInt() * 16
            if (wide) CarPicture(side, other) else CarPicture(other, side)
        }.filter { accepts(it.width, it.height) }
    }
    /** The two differ so much that a picture of one leaves bars, or is visibly stretched, on the other. */
    fun anotherShape(width: Int, height: Int, than: VideoGeometry): Boolean =
        kotlin.math.abs(kotlin.math.ln(width.toDouble() / height * than.outH / than.outW)) > .04
    /** A smaller number is no screen of a car. */
    private const val SMALLEST = 240
    fun requireDimensions(width: Int, height: Int) {
        require(accepts(width, height)) {
            "The longer side has to be $MIN_LONG–$MAX_LONG and the shorter one $MIN_SHORT–$MAX_SHORT, both even"
        }
    }
    fun requireDensity(density: Int) {
        require(density in MIN_DENSITY..MAX_DENSITY) { "Desktop density must be between $MIN_DENSITY and $MAX_DENSITY DPI" }
    }
    // Retain the previous automatic scale for existing 480p/720p/900p profiles.
    /** By the shorter side, so that an upright screen has text and buttons as large as a wide one. */
    fun density(width: Int, height: Int): Int = (160.0 * minOf(width, height) / 900).roundToInt().coerceIn(120, MAX_DENSITY)
}

enum class DesktopResolution(val title: String, val width: Int, val height: Int, val detail: String = "") {
    AUTO("Automatic", 1280, 720, "Fills your car's screen, wide or upright. Recommended"),
    R800_480("800 × 480", 800, 480, "Small and older screens"),
    R1024_600("1024 × 600", 1024, 600, "Small wide screens"),
    R1024_768("1024 × 768", 1024, 768, "Nearly square screens"),
    R1280_480("1280 × 480", 1280, 480, "Low and wide screens"),
    R1280_720("1280 × 720", 1280, 720, "HD"),
    R1600_900("1600 × 900", 1600, 900, "Sharper than HD"),
    R1920_720("1920 × 720", 1920, 720, "Extra wide screens"),
    R1920_1080("1920 × 1080", 1920, 1080, "Full HD, for a good connection"),
    R720_1280("720 × 1280", 720, 1280, "Upright screens"),
    R960_1280("960 × 1280", 960, 1280, "Wide upright screens"),
    R1080_1920("1080 × 1920", 1080, 1920, "Upright Full HD, for a good connection"),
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
    override val density = DesktopGeometryPolicy.density(outW, outH)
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
    /** The size comes from the head unit: not from the person and not from the car. */
    private var asked = false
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
        val result = encoded(fitting, encodes) ?: initialGeometry()
        asked = resolution == DesktopResolution.AUTO && car == null
        selected = result
        result
    }
    private fun encoded(fitting: List<CarPicture>, encodes: (Int, Int) -> Boolean) = (fitting + fitting.flatMap(DesktopGeometryPolicy::easier))
        .firstOrNull { DesktopGeometryPolicy.accepts(it.width, it.height) && encodes(it.width, it.height) }
        ?.let { NativeDesktopGeometry(it.width, it.height) }
    /**
     * The head unit asks again during a connection, for another shape: it shows CarLife in a window now and on its whole
     * screen later, or the other way round. Returns the new size, or null when the picture stays: for the same shape, and
     * for a size that the person chose or that is known for the car.
     */
    @Synchronized fun follow(width: Int, height: Int, encodes: (Int, Int) -> Boolean = { _, _ -> true }): NativeDesktopGeometry? {
        val now = selected ?: return null
        if (!asked || !DesktopGeometryPolicy.anotherShape(width.coerceAtLeast(1), height.coerceAtLeast(1), now)) return null
        val next = encoded(listOfNotNull(DesktopGeometryPolicy.fit(width, height)), encodes)?.takeIf { it != now } ?: return null
        selected = next
        return next
    }
    /** Only text and buttons get another size: the picture stays where the [last] choice has led it. false: another picture. */
    @Synchronized fun continues(last: DesktopVideoSelection): Boolean {
        if (resolution != last.resolution || resolution == DesktopResolution.CUSTOM && (customWidth != last.customWidth || customHeight != last.customHeight)) return false
        selected = last.selected
        asked = last.asked
        return true
    }
    // The legacy ADB path uses the AA R720 geometry, whose AA preset density is not our desktop AUTO scale.
    fun densityFor(mode: VideoGeometry): Int = if (densityOverride != 0) densityOverride
        else (DesktopGeometryPolicy.density(mode.outW, mode.outH) * size.percent / 100.0).roundToInt()
            .coerceIn(DesktopGeometryPolicy.MIN_DENSITY, DesktopGeometryPolicy.MAX_DENSITY)
}
