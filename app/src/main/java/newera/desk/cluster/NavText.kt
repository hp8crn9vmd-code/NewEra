package newera.desk.cluster

import carlife.phone.protocol.TurnCode

/** The next maneuver as a navigation app's notification describes it. */
data class NavHint(val distanceMeters: Int, val road: String, val turn: Int)

/**
 * Reads a navigation notification (Google Maps, Yandex Navigator and Maps): one line holds the distance to the next
 * maneuver ("300 m", "1.2 km", "0,5 км", "500 ft", "2 mi"), the other the road or instruction. The turn comes from
 * words in the text, in English, Russian and Arabic; anything else is reported as straight ahead.
 */
object NavText {
    private val distance = Regex("""(\d+(?:[.,]\d+)?)\s*(km|км|كم|m|м|م|mi|ft)(?![\p{L}\d])""", RegexOption.IGNORE_CASE)

    fun parse(title: String?, text: String?): NavHint? {
        val lines = listOfNotNull(title, text).map { it.trim() }.filter { it.isNotEmpty() }
        val withDistance = lines.firstOrNull { distance.containsMatchIn(it) } ?: return null
        val match = distance.find(withDistance)!!
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val meters = when (match.groupValues[2].lowercase()) {
            "km", "км", "كم" -> value * 1000
            "mi" -> value * 1609.344
            "ft" -> value * 0.3048
            else -> value
        }.toInt()
        val rest = withDistance.removeRange(match.range).trim(' ', '·', '-', '–', ',')
        val road = (lines.filter { it != withDistance } + rest).firstOrNull { it.isNotBlank() }.orEmpty()
        return NavHint(meters, road, turn(lines.joinToString(" ")))
    }

    fun turn(text: String): Int {
        val t = text.lowercase()
        return when {
            listOf("arrive", "destination", "прибыт", "финиш", "الوجهة", "الوصول").any { it in t } -> TurnCode.DESTINATION
            listOf("u-turn", "make a u", "развор", "استدر للخلف", "دوران للخلف").any { it in t } -> TurnCode.BACK
            listOf("roundabout", "кольц", "الدوار", "دوار").any { it in t } -> TurnCode.RING
            listOf("slight left", "keep left", "левее", "держитесь левее", "انعطف قليلاً لليسار", "ابق على اليسار").any { it in t } -> TurnCode.LEFT_FRONT
            listOf("slight right", "keep right", "правее", "держитесь правее", "انعطف قليلاً لليمين", "ابق على اليمين").any { it in t } -> TurnCode.RIGHT_FRONT
            listOf("left", "налево", "влево", "يسار", "اليسار").any { it in t } -> TurnCode.LEFT
            listOf("right", "направо", "вправо", "يمين", "اليمين").any { it in t } -> TurnCode.RIGHT
            else -> TurnCode.FRONT
        }
    }
}
