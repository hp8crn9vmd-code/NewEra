package com.headswap.desk.link.bt

import com.headswap.desk.link.bt.CarCallPolicy.State
import com.headswap.desk.link.bt.CarCallPolicy.Status
import com.headswap.desk.link.car.CarConnMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BtPolicyTest {
    private val car = BtDevice("AA:00:00:00:00:01", "My car", 0x0408)
    private val buds = BtDevice("AA:00:00:00:00:02", "Buds", 0x0404)
    private val watch = BtDevice("AA:00:00:00:00:03", "Watch", 0x0704)
    private val silent = BtDevice("AA:00:00:00:00:04", "Head unit", 0x0000)

    @Test fun `headphones are not the car`() {
        assertEquals(Status(State.ALONE), CarCallPolicy.status(emptyList(), null))
        assertEquals(Status(State.OTHER, "Buds", buds.address), CarCallPolicy.status(listOf(buds), null))
        assertEquals(Status(State.OTHER, "Watch", watch.address), CarCallPolicy.status(listOf(watch, buds), car.address))
        assertEquals(Status(State.CAR, "My car", car.address), CarCallPolicy.status(listOf(watch, buds, car), null))
    }

    @Test fun `the chosen car is the car, whatever it says about itself`() {
        assertEquals(Status(State.CAR, "Buds", buds.address), CarCallPolicy.status(listOf(car, buds), buds.address.lowercase()))
        assertEquals("what the head unit says, or the person", Status(State.CAR, "Buds", buds.address), CarCallPolicy.status(listOf(watch, buds), null, buds.address, null))
        // Head units with Android often call themselves a phone or nothing at all.
        assertEquals(Status(State.CAR, "Head unit", silent.address), CarCallPolicy.status(listOf(buds, silent), null))
        assertEquals(Status(State.CAR, "Head unit", silent.address), CarCallPolicy.status(listOf(silent.copy(deviceClass = 0x020c)), null))
    }

    @Test fun `a kind is known only if it is said`() {
        for (one in listOf(0x0408, 0x0420)) { assertTrue(BtKind.isCar(one)); assertFalse(BtKind.isPersonal(one)) }
        for (one in listOf(0x0404, 0x0414, 0x0418, 0x041c, 0x0704, 0x0918)) { assertFalse(BtKind.isCar(one)); assertTrue(BtKind.isPersonal(one)) }
        for (one in listOf(0x0000, 0x0104, 0x020c, 0x1f00)) { assertFalse(BtKind.isCar(one)); assertFalse(BtKind.isPersonal(one)) }
    }

    @Test fun `a head unit that connects again does not wait for its old link`() {
        assertTrue(BtListenPolicy.takes(car.address, null, null))
        assertTrue("nothing chosen: the newest counts", BtListenPolicy.takes(silent.address, car.address, null))
        assertTrue(BtListenPolicy.takes(car.address, car.address, car.address.lowercase()))
        assertTrue("the chosen car comes after something else", BtListenPolicy.takes(car.address, silent.address, car.address))
        assertFalse("the chosen car keeps its link", BtListenPolicy.takes(silent.address, car.address, car.address))
    }

    @Test fun `it listens again soon, and then less often`() {
        val pauses = (0..9).map(BtListenPolicy::againMs)
        assertEquals(pauses.sorted(), pauses)
        assertTrue(pauses.first() <= 1_000)
        assertEquals(30_000, pauses.last())
        assertEquals(pauses.first(), BtListenPolicy.againMs(-1))
    }

    @Test fun `a car that comes over its own network does not need Bluetooth`() {
        fun says(mode: CarConnMode, network: Boolean = false, waiting: Boolean = true, session: Boolean = false) = BtListenPolicy.saysOff(waiting, session, mode, network)
        assertTrue(says(CarConnMode.UNKNOWN))
        assertTrue(says(CarConnMode.BT_CARLIFE, network = true))
        assertFalse(says(CarConnMode.HOTSPOT))
        assertFalse(says(CarConnMode.UNKNOWN, network = true))
        assertFalse(says(CarConnMode.UNKNOWN, waiting = false))
        assertFalse(says(CarConnMode.UNKNOWN, session = true))
    }

    @Test fun theCardSaysWhenTheVoicesAreNotInTheCar() {
        for (connecting in listOf(true, false)) for (there in listOf(State.CAR, State.OTHER)) assertEquals("", CarCallPolicy.heard(there, connecting))
        val said = listOf(State.ALONE, State.OFF, State.NONE).map { CarCallPolicy.heard(it, connecting = false) }
        assertEquals("each has its own reason", 3, said.toSet().size)
        assertTrue(said.all { it.startsWith("Sound on the phone") })
        assertTrue(CarCallPolicy.heard(State.ALONE, connecting = true).startsWith("Connecting"))
    }
}
