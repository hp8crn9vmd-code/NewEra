package com.headswap.desk.cluster

import com.headswap.desk.aa.AaMeta
import org.junit.Assert.*
import org.junit.Test

class NavigationHintTest {
    @Test fun supportsManeuverTextAndDecimalUnits() {
        assertEquals(ClusterNavigationHint(AaMeta.T_LEFT, "", 450),
            NavigationHintParser.parse("Через 450 м поверните налево", "Тестовая улица", null, false))
        assertEquals(ClusterNavigationHint(AaMeta.T_RIGHT, "Тестовая улица", 1200),
            NavigationHintParser.parse("1,2 км", "Тестовая улица", AaMeta.T_RIGHT, true))
        assertEquals(805, NavigationHintParser.metres("0.5 miles"))
        assertEquals(90, NavigationHintParser.metres("90 метров"))
    }
    @Test fun ignoresMissingManeuverDistanceSpeedAndEta() {
        assertNull(NavigationHintParser.parse("До конца маршрута 8 км", "Поверните налево", null, false))
        assertNull(NavigationHintParser.parse("Скорость 60 км/ч", "Поворот налево", null, false))
        assertNull(NavigationHintParser.parse("Перестроение маршрута", "220 м", null, false))
        assertNull(NavigationHintParser.parse("Поверните направо", "", null, false))
    }
    @Test fun usesTheUpcomingManeuverWhenTheInstructionPreviewsASecondTurn() {
        assertEquals(ClusterNavigationHint(AaMeta.T_RIGHT, "", 120),
            NavigationHintParser.parse("Через 120 м поверните направо, затем через 400 м поверните налево", "", null, false))
        assertNull(NavigationHintParser.parse("Поверните направо, затем через 400 м поверните налево", "", null, false))
    }

    @Test fun onlyKnownGuidanceStreetFieldCanSupplyTheRoad() {
        assertEquals("улица 1905 года", NavigationHintParser.parse("120 м", "улица 1905 года", AaMeta.T_LEFT, true)?.road)
        assertEquals("", NavigationHintParser.parse("120 м", "улица 1905 года", AaMeta.T_LEFT, false)?.road)
        for (detail in listOf("Поверните налево", "Осталось 8 км", "120 м", "Street\u0000Injected"))
            assertEquals("", NavigationHintParser.parse("120 м", detail, AaMeta.T_LEFT, true)?.road)
    }

    private fun hint(vararg fields: String, icon: Int? = null, road: Boolean = false) =
        NavigationHintParser.notification(fields.toList(), icon, road)

    @Test fun readsANotificationOfAnyNavigationApp() {
        val left = ClusterNavigationHint(AaMeta.T_LEFT, "Main St", 200)
        assertEquals(left, hint("200 m", "Main St", icon = AaMeta.T_LEFT, road = true))
        assertEquals(left, hint("200 m · Turn left onto Main St", "12 min · 8.4 km · 10:42", road = true))
        assertEquals(left, hint("Turn left onto Main St", "200 m", icon = AaMeta.T_LEFT, road = true))
        assertEquals(left.copy(road = ""), hint("200 m", "Main St", icon = AaMeta.T_LEFT))
        assertEquals(ClusterNavigationHint(AaMeta.T_RIGHT, "", 483), hint("0.3 mi", "Turn right, then turn left"))
        assertEquals(ClusterNavigationHint(AaMeta.T_RING, "", 90), hint("90 m - At the roundabout, take the 2nd exit"))
        assertEquals(ClusterNavigationHint(AaMeta.T_BRANCH_RIGHT, "", 1200), hint("1.2 km", "Keep right at the fork"))
        assertEquals(ClusterNavigationHint(AaMeta.T_FRONT, "A 4", 5000), hint("5 km", "Continue on A 4", road = true))
        assertEquals(ClusterNavigationHint(AaMeta.T_DEST, "", 50), hint("50 m", "Your destination is on the right"))
    }

    @Test fun neverTakesTheRestOfTheRouteForTheTurn() {
        assertNull(hint("12 min · 8.4 km · 10:42", "Main St", icon = AaMeta.T_LEFT))
        assertNull(hint("Rerouting…", "8.4 km (12 min)", icon = AaMeta.T_LEFT))
        assertNull(hint("200 m", "Main St"))
        assertNull(hint("Turn left"))
        assertNull(hint("متبقي 8 كم", "انعطف يسارًا"))
    }

    @Test fun readsArabicDirections() {
        for ((words, turn) in listOf("انعطف يسارًا" to AaMeta.T_LEFT, "انعطف يمينًا إلى شارع الملك" to AaMeta.T_RIGHT,
            "انعطف إلى اليسار" to AaMeta.T_LEFT, "اتجه قليلاً نحو اليمين" to AaMeta.T_RIGHT_FRONT, "انعطف يسارًا بحدة" to AaMeta.T_LEFT_BACK,
            "الزم اليسار" to AaMeta.T_BRANCH_LEFT, "قم بالدوران للخلف" to AaMeta.T_BACK, "عند الدوار، اسلك المخرج الثاني" to AaMeta.T_RING,
            "تابع السير على طريق المطار" to AaMeta.T_FRONT, "وجهتك على اليمين" to AaMeta.T_DEST))
            assertEquals(words, ClusterNavigationHint(turn, "", 200), hint("٢٠٠ متر", words))
        assertEquals(1500, NavigationHintParser.notification(listOf("١٫٥ كم", "انعطف يمينًا، ثم انعطف يسارًا"), null, false)?.distanceMeters)
        assertEquals("شارع الملك", hint("\u200F200 م", "شارع الملك", icon = AaMeta.T_RIGHT, road = true)?.road)
        assertNull(hint("١٢ دقيقة · ٨ كم", "انعطف يسارًا"))
    }

    @Test fun readsUnitsAndLongNumbers() {
        assertEquals(366, NavigationHintParser.metres("1,200 ft"))
        assertEquals(1200, NavigationHintParser.metres("1.200 m"))
        assertEquals(1200, NavigationHintParser.metres("1,2 km"))
        assertEquals(1609, NavigationHintParser.metres("1 ميل"))
        assertEquals(152, NavigationHintParser.metres("500 قدم"))
    }
}
