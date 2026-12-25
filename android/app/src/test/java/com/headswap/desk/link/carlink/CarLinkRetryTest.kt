package com.headswap.desk.link.carlink

import carlinkpro.sdk.Reason
import com.headswap.desk.link.carlink.CarLinkRetry.Next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarLinkRetryTest {
    private val retry = CarLinkRetry()
    private fun end(reason: Reason, steady: Boolean = false) = CarLinkEnd(reason, CarLinkText.end(reason), steady)

    @Test fun aPairingThatDoesNotFitAsksForThePin() {
        for (reason in listOf(Reason.DENIED, Reason.REJECTED, Reason.PAIR_AGAIN)) assertEquals(Next.PIN, retry.next(end(reason)))
    }

    @Test fun aLossIsRepeatedAFewTimesOnly() {
        repeat(CarLinkRetry.MAX_LOSSES) { assertEquals(Next.AGAIN, retry.next(end(if (it % 2 == 0) Reason.LOST else Reason.TIMEOUT))) }
        assertEquals(Next.HOLD, retry.next(end(Reason.LOST)))
        assertEquals(Next.HOLD, retry.next(end(Reason.LOST)))
        retry.reset() // Connect or a new cable
        assertEquals(Next.AGAIN, retry.next(end(Reason.LOST)))
    }

    @Test fun aConnectionThatWorkedStartsANewCount() {
        repeat(20) { assertEquals(Next.AGAIN, retry.next(end(Reason.LOST, steady = true))) }
    }

    /** Leaving CarLink on the car screen must not bring the phone back at once. */
    @Test fun everyOtherAnswerWaitsForTheUser() {
        for (reason in Reason.entries - setOf(Reason.DENIED, Reason.REJECTED, Reason.PAIR_AGAIN, Reason.LOST, Reason.TIMEOUT))
            assertEquals(reason.name, Next.HOLD, retry.next(end(reason, steady = true)))
    }

    @Test fun thePinQuestionSaysWhyItIsAskedAgain() {
        assertEquals(CarLinkRetry.FIRST_PIN, CarLinkRetry.pinText(Reason.DENIED))
        for (reason in listOf(Reason.REJECTED, Reason.PAIR_AGAIN)) {
            assertNotEquals(CarLinkRetry.FIRST_PIN, CarLinkRetry.pinText(reason))
            assertTrue(CarLinkRetry.pinText(reason).contains("PIN"))
        }
    }
}
