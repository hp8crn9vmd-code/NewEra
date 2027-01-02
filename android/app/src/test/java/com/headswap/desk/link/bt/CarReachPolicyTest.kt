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
        assertEquals(listOf(car, other), CarReachPolicy.cars(paired, null, null, null, null))
        assertEquals("nothing says that it is a car", emptyList<BtDevice>(), CarReachPolicy.cars(listOf(buds, watch, speaker, silent), null, null, null, null))
    }

    @Test fun `what the head unit says about itself comes first, then the choice, then the last time`() {
        assertEquals(listOf(silent, car, other), CarReachPolicy.cars(paired, silent.address.lowercase(), null, null, null))
        assertEquals(listOf(silent, other, car), CarReachPolicy.cars(paired, silent.address, null, other.address, car.address))
        assertEquals(listOf(other, car), CarReachPolicy.cars(paired, null, null, null, other.address))
        assertEquals("an address that is not paired calls nobody", listOf(car, other), CarReachPolicy.cars(paired, "BB:00:00:00:00:01", null, null, null))
        assertEquals("a speaker that the person calls their car", listOf(speaker, other, car), CarReachPolicy.cars(paired, null, speaker.address, other.address, null))
    }

    @Test fun `a car that is there is not called, and headphones are left alone`() {
        val cars = listOf(car, other)
        assertEquals(Next.DONE, CarReachPolicy.next(listOf(watch, car.copy(calls = true)), cars))
        assertEquals("a head unit that says nothing about itself", Next.DONE, CarReachPolicy.next(listOf(silent.copy(calls = true)), listOf(silent)))
        assertEquals("another car than the expected one", Next.DONE, CarReachPolicy.next(listOf(other.copy(calls = true)), listOf(car)))
        assertEquals(Next.LEAVE, CarReachPolicy.next(listOf(buds), cars))
        assertEquals("a watch hears nothing", Next.CONNECT, CarReachPolicy.next(listOf(watch), cars))
        assertEquals(Next.CONNECT, CarReachPolicy.next(emptyList(), cars))
        assertEquals(Next.NOT_PAIRED, CarReachPolicy.next(emptyList(), emptyList()))
    }

    @Test fun `a car that plays only the music is asked to take the calls`() {
        val cars = listOf(car)
        assertEquals(Next.CALLS_MISSING, CarReachPolicy.next(listOf(car), cars))
        assertEquals("a watch does not replace it", Next.CALLS_MISSING, CarReachPolicy.next(listOf(car, watch.copy(calls = true)), cars))
        assertEquals("who wears headphones talks through them", Next.DONE, CarReachPolicy.next(listOf(car, buds.copy(calls = true)), cars))
        assertEquals("the calls go to another device of the car", Next.DONE, CarReachPolicy.next(listOf(car, silent.copy(calls = true)), cars))
        val pauses = generateSequence(0) { it + 1 }.map(CarReachPolicy::callsPauseMs).takeWhile { it != null }.map { it!! }.toList()
        assertTrue("the car connects the second half by itself first", pauses.first() >= 15_000)
        assertTrue("whoever has switched calls off for it is not bothered for the whole trip", pauses.size <= 3)
    }

    @Test fun `a head unit that waits for the phone is paired, after the cars that are known`() {
        assertEquals(Next.PAIR, CarReachPolicy.next(emptyList(), emptyList(), toPair = true))
        assertEquals(Next.PAIR, CarReachPolicy.next(listOf(watch), emptyList(), toPair = true))
        assertEquals("the Bluetooth of the car can be another device", Next.CONNECT, CarReachPolicy.next(emptyList(), listOf(car), toPair = true))
        assertEquals("and it does not answer", Next.PAIR, CarReachPolicy.next(emptyList(), listOf(car), toPair = true, round = 2))
        assertEquals("nobody is asked while the car is there", Next.DONE, CarReachPolicy.next(listOf(car.copy(calls = true)), listOf(car), toPair = true, round = 9))
        assertEquals(Next.LEAVE, CarReachPolicy.next(listOf(buds), emptyList(), toPair = true))
    }

    @Test fun `only an answer ends the question about pairing`() {
        assertFalse("out of reach", CarReachPolicy.answered(4))
        assertFalse("the phone was searching", CarReachPolicy.answered(5))
        for (reason in listOf(1, 2, 3, 6, 7, 8, 9)) assertTrue("$reason", CarReachPolicy.answered(reason))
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
        assertEquals("a link that held begins anew", 0, CarReachPolicy.backs(20 * 60_000L, 3))
        assertEquals("one that is lost every minute does not", 3, CarReachPolicy.backs(60_000, 3))
        assertEquals(1, CarReachPolicy.backs(null, 1))
    }

    @Test fun `a placeholder is no address`() {
        assertEquals("AA:BB:CC:00:11:22", CarReachPolicy.address(" aa-bb-cc-00-11-22 "))
        for (no in listOf(null, "", "02:00:00:00:00:00", "00:00:00:00:00:00", "ff:ff:ff:ff:ff:ff", "AA:BB:CC:00:11", "my car")) assertNull(CarReachPolicy.address(no))
    }

    @Test fun `a head unit that waits for the phone is answered, and two ends do not answer each other for ever`() {
        val talk = CarReachPolicy.Talk
        assertTrue(talk.answers(talk.ASKS, 0))
        assertTrue(talk.answers(talk.READY, 1))
        assertFalse("it is connected", talk.answers(talk.DONE, 0))
        assertFalse("it says nothing about it", talk.answers(null, 0))
        assertEquals(6, generateSequence(0) { it + 1 }.takeWhile { talk.answers(talk.READY, it) }.count())
        assertTrue("first it gets ready, then it is called", talk.pauseMs(talk.ASKS) > talk.pauseMs(null))
        assertTrue("now it is ready", talk.pauseMs(talk.READY) < talk.pauseMs(null))
    }

    @Test fun `the head unit is asked to begin only if it can and nobody has come`() {
        assertTrue(CarReachPolicy.askHeadUnit(able = true, asked = false, cars = emptyList(), round = 0))
        assertTrue("the paired one does not answer", CarReachPolicy.askHeadUnit(true, false, listOf(car), 2))
        assertFalse("the paired one comes first", CarReachPolicy.askHeadUnit(true, false, listOf(car), 1))
        assertFalse("once for a trip", CarReachPolicy.askHeadUnit(true, true, emptyList(), 5))
        assertFalse("it has not said that it can", CarReachPolicy.askHeadUnit(false, false, emptyList(), 5))
    }

    @Test fun `a car without calls gets the reason that helps`() {
        assertEquals("the switch in Android comes first", CarReachPolicy.Why.CALLS_OFF, CarReachPolicy.why(music = true, allowed = false))
        assertEquals(CarReachPolicy.Why.CALLS_OFF, CarReachPolicy.why(music = false, allowed = false))
        assertEquals(CarReachPolicy.Why.MUSIC_ONLY, CarReachPolicy.why(music = true, allowed = true))
        assertEquals("Android says nothing", CarReachPolicy.Why.SILENT, CarReachPolicy.why(music = false, allowed = null))
    }
}
