package com.headswap.desk.link.carlink

import android.view.KeyEvent
import carlinkpro.sdk.Point
import carlinkpro.sdk.Touch
import com.headswap.desk.dex.DesktopRecoveryPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarLinkInputTest {
    private val mapper = CarLinkTouchMapper()
    private fun touch(action: Int, vararg points: Pair<Int, Int>, width: Int = 1280, height: Int = 720) =
        Touch(action, width, height, points.mapIndexed { id, (x, y) -> Point(id, x, y) })

    @Test fun touchesAreScaledToTheDesktop() {
        assertEquals(CarLinkFinger(0, 320, 180), mapper.map(touch(0, 640 to 360), 640, 360))
        assertEquals(CarLinkFinger(2, 0, 0), mapper.map(touch(2, 1 to 1), 640, 360))
        assertEquals(CarLinkFinger(1, 0, 0), mapper.map(touch(1, 1 to 1), 640, 360))
    }

    @Test fun twoFingersKeepTheirPointerIndex() {
        mapper.map(touch(0, 10 to 20), 1280, 720)
        val second = 5 or (1 shl 8)
        assertEquals(CarLinkFinger(second, 10, 20, 30, 40), mapper.map(touch(second, 10 to 20, 30 to 40), 1280, 720))
    }

    @Test fun leavingThePictureCancelsOnceAndIgnoresTheRestOfTheGesture() {
        // A square panel shows a 16:9 picture between black bars.
        mapper.map(touch(0, 500 to 500, width = 1000, height = 1000), 1280, 720)
        assertEquals(CarLinkFinger(3, 0, 0), mapper.map(touch(2, 500 to 10, width = 1000, height = 1000), 1280, 720))
        assertNull(mapper.map(touch(2, 500 to 500, width = 1000, height = 1000), 1280, 720))
        assertNull(mapper.map(touch(1, 500 to 500, width = 1000, height = 1000), 1280, 720))
        assertEquals(0, mapper.map(touch(0, 500 to 500, width = 1000, height = 1000), 1280, 720)?.action)
    }

    @Test fun aGestureWithoutItsStartIsIgnored() {
        assertNull(mapper.map(touch(2, 5 to 5), 1280, 720))
        assertNull(mapper.map(touch(1, 5 to 5), 1280, 720))
        assertNull(mapper.map(touch(3, 5 to 5), 1280, 720))
    }

    @Test fun keysActOncePerPressAndOnlyCarControlsPass() {
        assertTrue(CarLinkKeys.accept(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN))
        assertTrue(CarLinkKeys.accept(KeyEvent.KEYCODE_MEDIA_NEXT, null))
        assertFalse(CarLinkKeys.accept(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP))
        assertFalse(CarLinkKeys.accept(KeyEvent.KEYCODE_POWER, KeyEvent.ACTION_DOWN))
    }

    @Test fun desktopRecoveryNeedsOnlyALiveCarLinkConnection() {
        for (kind in listOf(CarLinkKind.USB, CarLinkKind.WIFI)) {
            assertTrue(DesktopRecoveryPolicy.transportEligible(kind, true, true, false))
            assertFalse(DesktopRecoveryPolicy.transportEligible(kind, false, false, true))
        }
        assertFalse(CarLinkKind.owns("usb-aoa"))
        assertFalse(CarLinkKind.owns(null))
    }
}
