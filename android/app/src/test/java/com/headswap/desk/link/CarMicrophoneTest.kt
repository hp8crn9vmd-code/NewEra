package com.headswap.desk.link

import org.junit.Assert.*
import org.junit.Test

class CarMicrophoneTest {
    private class Car(private val answers: Boolean = true) : CarMicrophone.Line {
        val asked = mutableListOf<String>()
        override fun open(): Boolean { asked += "open"; return answers }
        override fun close() { asked += "close" }
    }

    @Test fun itIsOpenForOneQuestionOnly() {
        val car = Car()
        val sound = mutableListOf<Int>()
        val hear: (ByteArray) -> Unit = { sound += it.size }
        CarMicrophone.offer(car)
        try {
            assertFalse("Nobody has asked yet", CarMicrophone.heard(car, ByteArray(2)))
            assertTrue(CarMicrophone.open(hear))
            assertFalse("One question at a time", CarMicrophone.open { })
            assertTrue(CarMicrophone.heard(car, ByteArray(640)))
            CarMicrophone.close(hear)
            CarMicrophone.close(hear)
            assertFalse(CarMicrophone.heard(car, ByteArray(640)))
            assertEquals(listOf(640), sound)
            assertEquals(listOf("open", "close"), car.asked)
        } finally { CarMicrophone.withdraw(car) }
    }

    @Test fun anEndedConnectionTakesItsMicrophoneAlong() {
        val old = Car(); val next = Car()
        CarMicrophone.offer(old)
        CarMicrophone.offer(next)
        CarMicrophone.withdraw(old)
        assertTrue("The new car stays", CarMicrophone.offered)
        CarMicrophone.withdraw(next)
        assertFalse(CarMicrophone.offered)
        assertFalse(CarMicrophone.open { })
    }

    @Test fun aCarThatRefusesCanBeAskedAgain() {
        val car = Car(answers = false)
        CarMicrophone.offer(car)
        try {
            assertFalse(CarMicrophone.open { })
            assertFalse(CarMicrophone.open { })
            assertEquals(listOf("open", "open"), car.asked)
        } finally { CarMicrophone.withdraw(car) }
    }
}
