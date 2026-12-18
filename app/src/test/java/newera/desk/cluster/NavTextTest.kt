package newera.desk.cluster

import carlife.phone.protocol.TurnCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavTextTest {
    @Test fun metersAndRoad() {
        assertEquals(NavHint(300, "Turn left onto Main St", TurnCode.LEFT), NavText.parse("300 m", "Turn left onto Main St"))
    }

    @Test fun kilometersWithCommaInRussian() {
        val hint = NavText.parse("0,5 км", "Поверните направо на Тверскую")!!
        assertEquals(500, hint.distanceMeters)
        assertEquals(TurnCode.RIGHT, hint.turn)
    }

    @Test fun distanceAndRoadOnOneLine() {
        val hint = NavText.parse("1.2 km · Highway 40", null)!!
        assertEquals(1200, hint.distanceMeters)
        assertEquals("Highway 40", hint.road)
        assertEquals(TurnCode.FRONT, hint.turn)
    }

    @Test fun imperialUnits() {
        assertEquals(152, NavText.parse("500 ft", "Keep right")!!.distanceMeters)
        assertEquals(TurnCode.RIGHT_FRONT, NavText.parse("500 ft", "Keep right")!!.turn)
        assertEquals(3218, NavText.parse("2 mi", "Continue")!!.distanceMeters)
    }

    @Test fun arabicAndSpecialManeuvers() {
        assertEquals(TurnCode.LEFT, NavText.parse("200 م", "انعطف إلى اليسار")!!.turn)
        assertEquals(TurnCode.RING, NavText.turn("At the roundabout, take the 2nd exit"))
        assertEquals(TurnCode.BACK, NavText.turn("Make a U-turn"))
        assertEquals(TurnCode.DESTINATION, NavText.turn("You will arrive at your destination"))
    }

    @Test fun noDistanceIsNotAManeuver() {
        assertNull(NavText.parse("Navigation", "Route is ready"))
        assertNull(NavText.parse(null, null))
    }
}
