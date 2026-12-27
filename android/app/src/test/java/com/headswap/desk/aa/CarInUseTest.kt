package com.headswap.desk.aa

import org.junit.Assert.*
import org.junit.Test

/** The settings of a car on their way through the bridge. */
class CarInUseTest {
    private class Rig(choice: CarChoice = CarChoice.AUTOMATIC, desktop: Boolean = true) {
        var now = 1_000_000L
        val link = MetaLink()
        val peer = FakePeer()
        val core = AaBridgeCore({ _, _ -> }, clockMs = { now }).also {
            it.desktopInputEnabled = desktop
            it.carChoices = CarChoices(choice)
            it.attach(link)
            it.peer = peer
        }
    }

    @Test fun recognisedDuringTheHandshakeAndForgottenWithTheConnection() {
        val r = Rig()
        assertNull(r.core.car)
        r.core.onHuStatistic("21050015")
        assertEquals(CarPreset.TOYOTA_RAV4_2025, r.core.car)
        r.core.attach(MetaLink())
        assertNull("the next head unit speaks for itself", r.core.car)
    }

    @Test fun aChosenCarCountsFromTheStartAndStays() {
        val r = Rig(CarChoice(false, CarPreset.KIA_K3_2023))
        assertEquals(CarPreset.KIA_K3_2023, r.core.car)
        r.core.onHuStatistic("21050015")
        assertEquals(CarPreset.KIA_K3_2023, r.core.car)
        assertEquals(MusicRate.HZ32, r.core.musicRateProvider())
        r.core.carChoices = CarChoices(CarChoice.OTHER_CAR)
        r.core.onHuStatistic("21050015")
        assertNull(r.core.car)
        assertEquals(MusicRate.AUTO, r.core.musicRateProvider())
    }

    @Test fun theChoiceForOneHeadUnitDoesNotCountInAnotherCar() {
        val r = Rig()
        r.core.carChoices = CarChoices(byChannel = mapOf("21580005" to CarChoice(false, CarPreset.HONDA_CRV_2026)))
        r.core.onHuStatistic("21580005")
        assertEquals(CarPreset.HONDA_CRV_2026, r.core.car)
        r.core.attach(MetaLink())
        r.core.onHuStatistic("20082122")
        assertNull(r.core.car)
    }

    @Test fun oneCallForTheHandsetButtonThatTheKiaSendsTwice() {
        val r = Rig()
        r.core.onCarlifeLaunchPhone()
        assertTrue("not known for other head units", r.peer.keys.isEmpty())
        r.core.onHuStatistic("20032131")
        r.core.onCarlifeLaunchPhone()
        r.now += 200
        r.core.onCarlifeLaunchPhone()
        assertEquals(listOf(5), r.peer.keys.toList())
        r.now += 5_000
        r.core.onCarlifeLaunchPhone()
        assertEquals(listOf(5, 5), r.peer.keys.toList())
    }

    @Test fun theKiaNeedsAKeyFrameOnlyWhenItLeavesReverse() {
        val r = Rig()
        r.core.onHuGear(5)
        assertFalse("another head unit", r.core.onHuGear(3))
        r.core.onHuStatistic("20032131")
        assertFalse(r.core.onHuGear(3))
        assertFalse(r.core.onHuGear(5))
        assertFalse(r.core.onHuGear(5))
        assertTrue(r.core.onHuGear(3))
        assertFalse(r.core.onHuGear(3))
    }

    @Test fun twoFingersAtTheEdgeOfTheVezelChangeTheVolumeAndNotTheMap() {
        for ((channel, gesture) in listOf("20832125" to true, "20772121" to false)) {
            val r = Rig()
            r.core.videoMode = NativeDesktopGeometry(1280, 720)
            r.core.onHuStatistic(channel)
            r.core.usbAudioEnabled = false      // the sound goes over Bluetooth, so the phone's volume counts
            val steps = ArrayList<Int>()
            r.core.phoneVolume = { steps += it }
            r.core.onCarlifeTouch(0, 1100, 600)
            r.core.onCarlifeTouch(AapMessages.TOUCH_POINTER_DOWN or (1 shl 8), 1100, 600, 1200, 600)
            val before = r.peer.touches.size
            r.core.onCarlifeTouch(2, 1100, 480, 1200, 480)
            assertEquals(channel, if (gesture) listOf(2) else emptyList<Int>(), steps)
            assertEquals(channel, !gesture, r.peer.touches.size > before)
        }
    }
}
