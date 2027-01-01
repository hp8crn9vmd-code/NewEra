package com.headswap.desk.dex

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

class PhonePairingPromptPolicyTest {
    @Test fun codeEntryIsAvailableBeforeAnyPortDiscoveryOrWithAStaleSavedKey() {
        // Neither a discovered endpoint nor hasPaired is a prerequisite for showing this input.
        assertTrue(PhonePairingPromptPolicy.offer(ready = false, forcePair = false, reconfigurationRequired = false))
        assertTrue(PhonePairingPromptPolicy.canRetryWithCode(DexAccessReason.REFUSED))
        assertTrue(PhonePairingPromptPolicy.canRetryWithCode(DexAccessReason.TIMEOUT))
        val gate = PhonePairingAttemptGate("fixture")
        val prompt = checkNotNull(gate.open())
        assertTrue(gate.offer(prompt, "123456"))
        assertTrue(gate.hasCode())
        assertEquals("123456", gate.takeCode())
        assertNull(gate.takeCode())
    }

    @Test fun aLongWaitForTheCodeLooksLessOften() {
        assertEquals(100L, PhonePairingPromptPolicy.lookAgainMs(0))
        assertEquals(100L, PhonePairingPromptPolicy.lookAgainMs(59_999))
        assertEquals(500L, PhonePairingPromptPolicy.lookAgainMs(60_000))
        assertEquals(500L, PhonePairingPromptPolicy.lookAgainMs(30 * 60_000L))
    }

    @Test fun debuggingThatWasStartedAnewMayAnswerBeforeACodeIsAskedFor() {
        assertEquals(1_000 + 25_000L, PhonePairingPromptPolicy.newCodeAt(1_000, 8_000, -1))
        assertEquals(1_000 + 45_000L, PhonePairingPromptPolicy.newCodeAt(1_000, 45_000, -1))
        assertEquals(20_000 + 12_000L, PhonePairingPromptPolicy.newCodeAt(1_000, 8_000, 20_000))
        assertTrue("started anew first, a code last", PhonePairingPromptPolicy.START_ANEW_MS < PhonePairingPromptPolicy.SAVED_SILENT_MS)
    }

    @Test fun readyFastPathAndPermissionReconfigurationDoNotShowAnUnnecessaryCodeForm() {
        assertFalse(PhonePairingPromptPolicy.offer(true, false, false))
        assertFalse(PhonePairingPromptPolicy.offer(false, false, true))
        assertTrue(PhonePairingPromptPolicy.offer(true, true, false))
    }

    @Test fun transportFailureCanKeepInputButIdentityAndOwnershipFailuresStayTerminal() {
        for (reason in listOf(DexAccessReason.AUTHORIZATION_REJECTED, DexAccessReason.CONNECTION_CLOSED,
            DexAccessReason.NETWORK_UNREACHABLE, DexAccessReason.TLS_HANDSHAKE)) {
            assertTrue(PhonePairingPromptPolicy.canRetryWithCode(reason))
        }
        for (reason in listOf(DexAccessReason.IDENTITY_FAILURE, DexAccessReason.SHELL_REJECTED,
            DexAccessReason.PERMISSION_DENIED, DexAccessReason.LOCAL_ADB_CONFIGURATION,
            DexAccessReason.LOCAL_ADB_RESTORE_REQUIRED)) {
            assertFalse(PhonePairingPromptPolicy.canRetryWithCode(reason))
        }
    }

    @Test fun changingProgressDoesNotReplaceTheVisibleReplyToken() {
        val gate = PhonePairingAttemptGate("fixture")
        val prompt = gate.open()
        repeat(10) { assertEquals(prompt, gate.open()) }
        assertFalse(gate.offer(checkNotNull(prompt), "invalid"))
        assertFalse(gate.offer("stale-round", "123456"))
        assertEquals(prompt, gate.token())
    }

    @Test fun acceptedCodePreventsOldProbeReadyOrDispatchUntilPairingFinishes() {
        val gate = PhonePairingAttemptGate("fixture")
        val prompt = checkNotNull(gate.open())
        assertTrue(gate.offer(prompt, "123456"))
        assertFalse(gate.complete())
        assertFalse(gate.offer(prompt, "123456"))
        assertNull(gate.open())
        assertEquals("123456", gate.takeCode())
        assertFalse(gate.complete())
        assertNull(gate.open()) // A queued old progress callback cannot open a second prompt during pairing.
        gate.pairingFinished()
        val next = checkNotNull(gate.open())
        assertNotEquals(prompt, next)
        assertFalse(gate.offer(prompt, "123456"))
        assertTrue(gate.complete())
        assertFalse(gate.offer(next, "123456"))
    }

    @Test fun readyOrDispatchedBoundaryRejectsLateReplies() {
        val gate = PhonePairingAttemptGate("fixture")
        val prompt = checkNotNull(gate.open())
        assertTrue(gate.complete())
        assertFalse(gate.offer(prompt, "123456"))
        assertNull(gate.token())
        assertNull(gate.open())
        assertNull(gate.takeCode())
    }

    @Test fun replyRacingReadyOrDispatchHasExactlyOneWinner() {
        repeat(50) {
            val gate = PhonePairingAttemptGate("fixture")
            val prompt = checkNotNull(gate.open())
            val ready = CountDownLatch(2)
            val start = CountDownLatch(1)
            val accepted = AtomicBoolean()
            val completed = AtomicBoolean()
            val reply = Thread { ready.countDown(); start.await(); accepted.set(gate.offer(prompt, "123456")) }
            val finish = Thread { ready.countDown(); start.await(); completed.set(gate.complete()) }
            reply.start(); finish.start(); ready.await(); start.countDown()
            reply.join(1_000); finish.join(1_000)
            assertFalse(reply.isAlive || finish.isAlive)
            assertTrue(accepted.get() xor completed.get())
            assertEquals(accepted.get(), gate.hasCode())
        }
    }

    @Test fun cancellationClearsTransientCodeAndCannotAffectAnotherAttempt() {
        val first = PhonePairingAttemptGate("first")
        val old = checkNotNull(first.open())
        assertTrue(first.offer(old, "123456"))
        first.cancel()
        assertNull(first.takeCode())
        assertFalse(first.complete())
        val second = PhonePairingAttemptGate("second")
        val current = second.open()
        assertFalse(second.offer(old, "123456"))
        assertEquals(current, second.token())
    }

    @Test fun aSilentPortIsLeftAloneForAWhileAndANewOneIsTriedAtOnce() {
        val gate = SavedAdbRetryGate()
        val closed = DexEndpoint("127.0.0.1", 30101)
        val enabled = true to 1
        gate.markTried(listOf(closed), enabled, 1_000)
        repeat(20) { assertFalse(gate.fresh(closed, enabled, 1_000L + it)) }
        assertTrue(gate.fresh(DexEndpoint("127.0.0.1", 30102), enabled, 1_100))
        assertFalse(gate.fresh(DexEndpoint("127.0.0.1", 30102), enabled, 1_200))
        gate.markTried(emptyList(), true to 0, 1_300)
        assertTrue(gate.fresh(closed, enabled, 1_400)) // A newly enabled listener may reuse the same port.
        assertFalse(gate.fresh(closed, enabled, 1_500))
    }

    /** Android's daemon restarts on the port it had: one silence must not end every later try. */
    @Test fun aSilentPortIsTriedAgainAfterAGrowingPause() {
        val gate = SavedAdbRetryGate()
        val port = DexEndpoint("127.0.0.1", 30101)
        var now = 0L
        val pauses = List(7) {
            gate.markTried(listOf(port), true to 1, now)
            val from = now
            while (!gate.fresh(port, true to 1, now)) now += 500
            now - from
        }
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 40_000L, 60_000L, 60_000L, 60_000L), pauses)
    }

    @Test fun phonesThatAnnounceNothingAreSearchedAgain() {
        assertEquals(listOf(1_500L, 5_000L, 10_000L, 30_000L, 30_000L), (0..4).map(PhonePairingPromptPolicy::scanAgainMs))
        assertTrue("a fresh pairing is not called silent before its own time", PhonePairingPromptPolicy.SAVED_SILENT_MS < PhonePairingPromptPolicy.savedRetryGraceMs(0))
        assertTrue(PhonePairingPromptPolicy.SAVED_SILENT_MS > PhonePairingPromptPolicy.savedRetryGraceMs(Long.MAX_VALUE))
    }

    @Test fun MissingDiscoveryNeverCreatesAnEndpointOrConsumesTheOptionalCode() {
        val retry = SavedAdbRetryGate()
        val gate = PhonePairingAttemptGate("fixture")
        val prompt = gate.open()
        repeat(10) { assertFalse(retry.fresh(null, true to 1, 0)) }
        assertEquals(prompt, gate.token())
        assertFalse(retry.fresh(DexEndpoint("127.0.0.1", 0), true to 1, 0))
    }

    @Test fun freshPairingWaitsLongerBeforeAskingForAnotherCode() {
        org.junit.Assert.assertEquals(45_000L, PhonePairingPromptPolicy.savedRetryGraceMs(5_000L))
        org.junit.Assert.assertEquals(8_000L, PhonePairingPromptPolicy.savedRetryGraceMs(Long.MAX_VALUE))
    }

    @org.junit.Test fun aKeyRefusedRightAfterItsCodeNeedsNoSecondCode() {
        org.junit.Assert.assertTrue(PhonePairingPromptPolicy.keyStillBeingStored(0L))
        org.junit.Assert.assertTrue(PhonePairingPromptPolicy.keyStillBeingStored(14_999L))
        org.junit.Assert.assertFalse("the key was removed in Android", PhonePairingPromptPolicy.keyStillBeingStored(15_000L))
        org.junit.Assert.assertFalse("a pairing of an earlier day", PhonePairingPromptPolicy.keyStillBeingStored(Long.MAX_VALUE))
    }

    /** Seen once on Android 15: fifteen seconds of refusals after an accepted code, and nothing tried that key again. */
    @Test fun aKeyThatIsStoredLateIsFoundBesideTheQuestionForANewCode() {
        assertFalse("the silent tries come first", PhonePairingPromptPolicy.tryLateKey(15_000L, 0))
        assertTrue(PhonePairingPromptPolicy.tryLateKey(20_000L, 0))
        assertFalse(PhonePairingPromptPolicy.tryLateKey(20_000L, 1))
        assertEquals("not without an end", 6, generateSequence(0) { it + 1 }.takeWhile { PhonePairingPromptPolicy.tryLateKey(600_000L, it) }.count())
        assertFalse("there was no pairing in this activation", PhonePairingPromptPolicy.tryLateKey(Long.MAX_VALUE, 0))
    }
}
