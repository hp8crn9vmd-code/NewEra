package com.headswap.desk.link.bt

import com.headswap.desk.link.bt.CarReachPolicy.Next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarReachPolicyTest {
    private val car = BtDevice("AA:00:00:00:00:01", "My car", 0x0408)
    private val other = BtDevice("AA:00:00:00:00:02", "Second car", 0x0420)
    private val buds = BtDevice("AA:00:00:00:00:03", "Buds", 0x0404)
    private val watch = BtDevice("AA:00:00:00:00:04", "Watch", 0x0704)
    private val speaker = BtDevice("AA:00:00:00:00:05", "Speaker", 0x0414)
    private val silent = BtDevice("AA:00:00:00:00:06", "Head unit", 0x0000)
    private val paired = listOf(buds, watch, car, other, speaker, silent)

    @Test fun `only what can be the car is called`() {
        assertEquals(listOf(car, other), CarReachPolicy.cars(paired, null, null, null))
        assertEquals("nothing says that it is a car", emptyList<BtDevice>(), CarReachPolicy.cars(listOf(buds, watch, speaker, silent), null, null, null))
    }

    @Test fun `what the head unit says about itself comes first, then the choice, then the last time`() {
        assertEquals(listOf(silent, car, other), CarReachPolicy.cars(paired, silent.address.lowercase(), null, null))
        assertEquals(listOf(silent, other, car), CarReachPolicy.cars(paired, silent.address, other.address, car.address))
        assertEquals(listOf(other, car), CarReachPolicy.cars(paired, null, null, other.address))
        assertEquals("an address that is not paired calls nobody", listOf(car, other), CarReachPolicy.cars(paired, "BB:00:00:00:00:01", null, null))
    }

    @Test fun `a car that is there is not called, and headphones are left alone`() {
        val cars = listOf(car, other)
        assertEquals(Next.DONE, CarReachPolicy.next(listOf(watch, car), cars))
        assertEquals("a head unit that says nothing about itself", Next.DONE, CarReachPolicy.next(listOf(silent), listOf(silent)))
        assertEquals("another car than the expected one", Next.DONE, CarReachPolicy.next(listOf(other), listOf(car)))
        assertEquals(Next.LEAVE, CarReachPolicy.next(listOf(buds), cars))
        assertEquals("a watch hears nothing", Next.CONNECT, CarReachPolicy.next(listOf(watch), cars))
        assertEquals(Next.CONNECT, CarReachPolicy.next(emptyList(), cars))
        assertEquals(Next.NOT_PAIRED, CarReachPolicy.next(emptyList(), emptyList()))
    }

    @Test fun `it gives the car time, then asks less and less, and ends`() {
        val pauses = generateSequence(0) { it + 1 }.map(CarReachPolicy::pauseMs).takeWhile { it != null }.map { it!! }.toList()
        assertEquals(pauses.sorted(), pauses)
        assertTrue("many cars connect by themselves within seconds", pauses.first() >= 5_000)
        assertTrue("it does not go on for the whole trip", pauses.sum() in 600_000L..1_800_000L)
        assertFalse(CarReachPolicy.noAnswer(1))
        assertTrue(CarReachPolicy.noAnswer(3))
    }

    @Test fun `a link that is ended by hand stays ended`() {
        assertTrue(CarReachPolicy.bringBack(null, 0))
        assertTrue("lost again on a long way", CarReachPolicy.bringBack(20 * 60_000L, 1))
        assertFalse("ended right after it came back", CarReachPolicy.bringBack(20_000, 1))
        assertFalse(CarReachPolicy.bringBack(20 * 60_000L, 3))
    }

    @Test fun `a placeholder is no address`() {
        assertEquals("AA:BB:CC:00:11:22", CarReachPolicy.address(" aa-bb-cc-00-11-22 "))
        for (no in listOf(null, "", "02:00:00:00:00:00", "00:00:00:00:00:00", "ff:ff:ff:ff:ff:ff", "AA:BB:CC:00:11", "my car")) assertNull(CarReachPolicy.address(no))
    }
}
