package com.headswap.desk.cluster

import com.headswap.desk.aa.AaMeta
import kotlin.math.roundToInt

/** road is the next manoeuvre's street from a known navigation field, or empty; never an instruction fallback. */
internal data class ClusterNavigationHint(val nextTurn: Int, val road: String, val distanceMeters: Int?, val timeSeconds: Int? = null)

/**
 * CarLife accepts a manoeuvre enum, not free text. Unknown directions stay unknown. The Russian and Arabic words are the
 * phrases navigation apps put in their notifications on phones in these languages: they are matched, never shown.
 */
internal object NavigationHintParser {
    private val distance = Regex("""(?<![\p{L}\d.,])(\d+(?:[.,]\d+)?)\s*(километр(?:а|ов)?|метр(?:а|ов)?|км|м|kilomet(?:er|re)s?|met(?:er|re)s?|km|m|mi|miles?|ft|feet|yd|yards?|كيلومتر(?:ات)?|كم|[أا]?متار|متر|م|[أا]ميال|ميل|[أا]قدام|قدم|ياردات|ياردة)(?![\p{L}/])""", RegexOption.IGNORE_CASE)
    private val durationOrTotal = Regex("""(?:осталось|до (?:конца|финиша|прибытия|места назначения)|remaining|to destination|متبق)""", RegexOption.IGNORE_CASE)
    /** A line with a clock or a duration tells about the whole route: "12 min · 8.4 km · 10:42". */
    private val route = Regex("""(?<!\d)\d{1,2}:\d{2}(?!\d)|(?<![\p{L}\d])\d+\s*(?:min|mins|minutes?|h|hrs?|hours?|мин|ч|час|دقائق|دقيقه|د|ساعات|ساعه|س)(?!\p{L})""", RegexOption.IGNORE_CASE)
    // Not \b: since JDK 19 it only treats ASCII letters as word characters, so a pattern ending in a Russian word and
    // \b never matched.
    private val nextInstruction = Regex("""(?:,?\s*затем(?!\p{L})|,?\s*(?:and\s+)?then(?!\p{L})|[،,]?\s*ثم(?!\p{L}))""", RegexOption.IGNORE_CASE)
    /** "انعطف يسارًا", "اتجه قليلاً نحو اليمين": a verb and close behind it a side. */
    private fun arabic(verb: String, side: String, how: String? = null): String {
        val to = if (side == "left") "(?:(?:ال|لل)يسار|يسارا?)" else "(?:(?:ال|لل)يمين|يمينا?)"
        val gap = "[^،,.]{0,24}?"
        return if (how == null) "$verb$gap(?<!\\p{L})$to" else "$verb$gap(?:$how$gap(?<!\\p{L})$to|(?<!\\p{L})$to $how)"
    }
    private const val ARABIC_TURN = "(?:انعطف|انعطاف|اتجه|لف|خذ|در)"
    private const val ARABIC_KEEP = "(?:الزم|التزم|ابق|حافظ)"
    private val commands = listOf(
        """(?:развернитесь|разворот|(?:make a |take a )?u[- ]turn|استدر للخلف|لف للخلف|(?:قم ب)?(?:ال)?(?:دوران|استداره)[^،,.]{0,12}?(?:للخلف|الي الخلف|كامل|عكسي))""" to AaMeta.T_BACK,
        """(?:въезжайте на (?:круг|кольцо)|(?:enter |at )?(?:the )?(?:roundabout|traffic circle|rotary)|(?:ادخل|عند|في|الي) (?:ال)?دوار)""" to AaMeta.T_RING,
        """(?:съезжайте с (?:круга|кольца)|(?:exit|leave) (?:the )?roundabout|اخرج من (?:ال)?دوار)""" to AaMeta.T_RING_OUT,
        """(?:резко налево|(?:turn |take a )?sharp(?:ly)? left|${arabic(ARABIC_TURN, "left", "(?:حادا?|بحده)")})""" to AaMeta.T_LEFT_BACK,
        """(?:резко направо|(?:turn |take a )?sharp(?:ly)? right|${arabic(ARABIC_TURN, "right", "(?:حادا?|بحده)")})""" to AaMeta.T_RIGHT_BACK,
        """(?:плавно налево|(?:turn |take a )?slight(?:ly)? left|bear left|${arabic(ARABIC_TURN, "left", "(?:قليلا|طفيفا?|بسيطا?)")})""" to AaMeta.T_LEFT_FRONT,
        """(?:плавно направо|(?:turn |take a )?slight(?:ly)? right|bear right|${arabic(ARABIC_TURN, "right", "(?:قليلا|طفيفا?|بسيطا?)")})""" to AaMeta.T_RIGHT_FRONT,
        """(?:поверните (?:налево|влево)|поворот налево|turn left|${arabic(ARABIC_TURN, "left")})""" to AaMeta.T_LEFT,
        """(?:поверните (?:направо|вправо)|поворот направо|turn right|${arabic(ARABIC_TURN, "right")})""" to AaMeta.T_RIGHT,
        """(?:(?:keep|stay|fork|merge) left|${arabic(ARABIC_KEEP, "left")})""" to AaMeta.T_BRANCH_LEFT,
        """(?:(?:keep|stay|fork|merge) right|${arabic(ARABIC_KEEP, "right")})""" to AaMeta.T_BRANCH_RIGHT,
        """(?:exit left|(?:take the )?exit on the left)""" to AaMeta.T_LEFT_SIDE,
        """(?:exit right|(?:take the )?exit on the right)""" to AaMeta.T_RIGHT_SIDE,
        """(?:двигайтесь прямо|продолжайте прямо|go straight|(?:continue|head|drive) (?:straight|on|onto|along|for|toward|towards|(?:north|south)(?:east|west)?|east|west)|تابع|واصل|استمر)""" to AaMeta.T_FRONT,
        """(?:you have arrived|arrive at|your destination|destination (?:is )?on the (?:left|right)|وصلت|وجهتك)""" to AaMeta.T_DEST,
    ).map { (pattern, turn) -> Regex("""(?<!\p{L})(?:$pattern)(?!\p{L})""", RegexOption.IGNORE_CASE) to turn }

    private val thousands = Regex("""\d{1,3}[.,]\d{3}""")
    private val MILES = setOf("ميل", "أميال", "اميال")
    private val FEET = setOf("قدم", "أقدام", "اقدام")

    /** Digits of every script as 0-9, without the invisible marks that order Arabic text. */
    private fun plain(value: String): String = buildString {
        for (c in value) when {
            c == '\u066B' -> append('.')
            c == '\u066C' -> append(',')
            c == '\u00A0' || c == '\u202F' || c == '\u2009' -> append(' ')
            Character.getType(c) == Character.FORMAT.toInt() -> Unit
            c.isDigit() -> append(Character.getNumericValue(c))
            else -> append(c)
        }
    }

    /** Arabic is written with and without its vowel signs and with several forms of the same letter. */
    private fun folded(value: String): String = buildString {
        for (c in value) when (c) {
            in '\u064B'..'\u0652', '\u0640' -> Unit
            'أ', 'إ', 'آ' -> append('ا')
            'ى' -> append('ي')
            'ة' -> append('ه')
            else -> append(c)
        }
    }

    fun metres(value: String): Int? {
        if (durationOrTotal.containsMatchIn(value)) return null
        val m = distance.find(value) ?: return null
        val unit = m.groupValues[2].lowercase()
        val long = unit == "km" || unit.startsWith("к") || unit.startsWith("kilo") || unit.startsWith("ك") || unit.startsWith("mi") || unit in MILES
        // "1,200 ft": nobody writes feet or metres with three decimals.
        val number = m.groupValues[1].let { if (!long && thousands.matches(it)) it.filter(Char::isDigit) else it.replace(',', '.') }
            .toDoubleOrNull() ?: return null
        val factor = when {
            unit.startsWith("mi") || unit in MILES -> 1609.344
            long -> 1000.0
            unit == "ft" || unit == "feet" || unit in FEET -> 0.3048
            unit == "yd" || unit.startsWith("yard") || unit.startsWith("يارد") -> 0.9144
            else -> 1.0
        }
        val meters = number * factor
        return if (meters in 0.0..1_000_000.0) meters.roundToInt() else null
    }

    private fun turn(text: String): Int? =
        folded(text).let { line -> commands.mapNotNull { (pattern, action) -> pattern.find(line)?.let { it.range.first to action } } }
            .minByOrNull { it.first }?.second

    internal fun roadLabel(value: String): String = value.trim().takeIf {
        it.length <= YandexNextRoad.MAX_CHARS && it.none(Char::isISOControl) && turn(it) == null &&
            distance.find(it) == null && !durationOrTotal.containsMatchIn(it)
    }.orEmpty()

    fun parse(title: String, detail: String, iconTurn: Int?, guidanceLayout: Boolean): ClusterNavigationHint? {
        val lines = listOf(title, detail).map { nextInstruction.split(it.take(260), limit = 2).first().trim() }
        val action = iconTurn ?: lines.firstNotNullOfOrNull(::turn) ?: return null
        val meters = lines.filter { turn(it) != null }.firstNotNullOfOrNull(::metres)
            ?: lines.firstNotNullOfOrNull(::metres) ?: return null
        // The known Yandex manoeuvre card puts its street below the primary title.
        // Do not send a whole notification, an ETA, or the distance left on the route as a street.
        val road = if (guidanceLayout) roadLabel(lines[1]) else ""
        return ClusterNavigationHint(action, road, meters)
    }

    private val onto = Regex("""(?<!\p{L})(?:onto|on to|on|toward|towards|to)\s+(?!the (?:left|right))(.+)$""", RegexOption.IGNORE_CASE)

    /**
     * A notification of any navigation app: [fields] from its title down, [iconTurn] from the shape of its arrow. The words
     * say exactly what to do and win; the arrow helps in all other languages. Without a direction or a distance to it there
     * is no hint: neither is ever guessed.
     */
    fun notification(fields: List<String>, iconTurn: Int?, includeRoad: Boolean): ClusterNavigationHint? {
        val lines = fields.flatMap { plain(it.take(260)).split('\n') }.map { nextInstruction.split(it, limit = 2).first().trim() }
            .filter { it.isNotEmpty() && !route.containsMatchIn(folded(it)) }.distinct()
        val action = lines.firstNotNullOfOrNull(::turn) ?: iconTurn ?: return null
        val meters = lines.filter { turn(it) != null }.firstNotNullOfOrNull(::metres) ?: lines.firstNotNullOfOrNull(::metres) ?: return null
        return ClusterNavigationHint(action, if (includeRoad) road(lines) else "", meters)
    }

    private fun road(lines: List<String>): String {
        lines.firstOrNull { turn(it) != null }?.let { line -> return onto.find(line)?.let { roadLabel(it.groupValues[1]) }.orEmpty() }
        // Without words for the turn the street stands alone, right below the distance.
        val at = lines.indexOfFirst { distance.matches(it) }
        return if (at < 0) "" else lines.getOrNull(at + 1)?.let(::roadLabel).orEmpty()
    }
}
