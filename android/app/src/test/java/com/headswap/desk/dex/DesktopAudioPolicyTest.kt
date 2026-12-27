package com.headswap.desk.dex

import org.junit.Assert.*
import org.junit.Test

class DesktopAudioPolicyTest {
    @Test fun captureRequiresEveryIndependentOptInAndLiveRoute() {
        assertTrue(DesktopAudioPolicy.mayCapture(true, true, true, true, true, true, true))
        for (missing in 0..6) {
            val flags = BooleanArray(7) { it != missing }
            assertFalse("missing gate $missing", DesktopAudioPolicy.mayCapture(
                flags[0], flags[1], flags[2], flags[3], flags[4], flags[5], flags[6]))
        }
    }

    @Test fun soundComesBackSoonAtFirstAndThenNeverGivesUp() {
        val retry = DesktopAudioRetry()
        assertTrue(retry.due(0))
        var now = 5_000L
        val pauses = (1..7).map {
            retry.failed(now, ranMs = 0)
            var pause = 0L
            while (!retry.due(now + pause)) pause += 500
            now += pause
            pause
        }
        assertEquals(listOf(1_000L, 3_000L, 10_000L, 30_000L, 60_000L, 60_000L, 60_000L), pauses)
        assertTrue(retry.stubborn)
        retry.failed(now, ranMs = 600_000) // It had worked for minutes: a new fault, not the old one.
        assertFalse(retry.stubborn)
        assertTrue(retry.due(now + 1_000))
        retry.failed(now, ranMs = 0)
        retry.reset()
        assertTrue(retry.due(now))
    }

    @Test fun theCarPlaysAppsButNeverCallsOrAlarms() {
        val phoneOnly = listOf(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION, android.media.AudioAttributes.USAGE_ALARM,
            android.media.AudioAttributes.USAGE_NOTIFICATION, android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
            android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        for (usage in phoneOnly) assertFalse(usage in RegisteredPlaybackMix.ALL_APPS)
        assertTrue(android.media.AudioAttributes.USAGE_GAME in RegisteredPlaybackMix.ALL_APPS)
        for (usage in RegisteredPlaybackMix.MUSIC_AND_PROMPTS) assertTrue(usage in RegisteredPlaybackMix.ALL_APPS)
    }

    @Test fun permissionExpansionRequiresExactExplicitArgument() {
        assertTrue(DesktopAudioPolicy.requestFromArgument("true"))
        for (value in listOf(null, "", "false", "1", "TRUE", " true"))
            assertFalse(DesktopAudioPolicy.requestFromArgument(value))
        assertEquals("android.permission.CAPTURE_AUDIO_OUTPUT", DesktopAudioPolicy.PERMISSION)
    }

    @Test fun signalReportDistinguishesSilenceFromSigned16BitSamplesInEitherChannel() {
        assertEquals(0, DesktopPcmFrames.peak(ByteArray(16)))
        assertEquals(1, DesktopPcmFrames.peak(byteArrayOf(0, 0, -1, -1)))
        assertEquals(32768, DesktopPcmFrames.peak(byteArrayOf(0, -128, 0, 0)))
        assertEquals(32767, DesktopPcmFrames.peak(byteArrayOf(0, 0, -1, 127)))
    }

    @Test fun shortReadPartitionsPreserveStereoFramesAndSampleOrder() {
        val original = ByteArray(128) { it.toByte() }
        for (chunkSize in 1..31) {
            val frames = DesktopPcmFrames()
            val actual = ArrayList<Byte>()
            var offset = 0
            while (offset < original.size) {
                val count = minOf(chunkSize, original.size - offset)
                val emitted = frames.append(original.copyOfRange(offset, offset + count), count)
                assertEquals(0, emitted.size % 4)
                actual.addAll(emitted.toList())
                offset += count
            }
            assertArrayEquals("chunk=$chunkSize", original, actual.toByteArray())
        }
    }

    @Test fun incompleteFrameWaitsForNextReadAndUnusedBufferBytesAreExcluded() {
        val frames = DesktopPcmFrames()
        assertArrayEquals(byteArrayOf(), frames.append(byteArrayOf(1, 2, 3, 99), 3))
        assertArrayEquals(byteArrayOf(), frames.append(byteArrayOf(88), 0))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), frames.append(byteArrayOf(4, 99, 99), 1))
    }

    @Test fun callBoundaryClearsPartialStereoFrames() {
        val frames = DesktopPcmFrames()
        frames.append(byteArrayOf(1, 2, 3), 3)
        frames.discard()
        assertArrayEquals(byteArrayOf(4, 5, 6, 7), frames.append(byteArrayOf(4, 5, 6, 7), 4))
    }

    @Test fun aCallBetweenTwoReadsStillInvalidatesQueuedMedia() {
        val interruption = DesktopAudioInterruption()
        val before = interruption.state
        interruption.updateMode(android.media.AudioManager.MODE_RINGTONE)
        val ringing = interruption.state
        assertTrue(ringing.blocked)
        interruption.updateMode(android.media.AudioManager.MODE_IN_CALL)
        assertEquals(ringing, interruption.state)
        interruption.updateMode(android.media.AudioManager.MODE_NORMAL)
        assertFalse(interruption.state.blocked)
        assertEquals(before.generation + 2, interruption.state.generation)
    }

    @Test(expected = IllegalArgumentException::class)
    fun impossibleReadLengthRejected() { DesktopPcmFrames().append(ByteArray(3), 4) }

    @Test fun oldCaptureCannotSendDataOrStopOnReconnectedTransport() {
        val gate = DesktopAudioSessionGate()
        val old = gate.next()
        val received = ArrayList<String>()
        assertTrue(gate.runIfCurrent(old) { received.add("old-data") })
        gate.next() // USB detached
        assertFalse(gate.runIfCurrent(old) { received.add("late-data") })
        val current = gate.next() // same bridge, new USB session
        assertFalse(gate.runIfCurrent(old) { received.add("old-stop-on-new-link") })
        assertTrue(gate.runIfCurrent(current) { received.add("new-data") })
        assertTrue(gate.runIfCurrent(current) { received.add("new-stop") })
        assertEquals(listOf("old-data", "new-data", "new-stop"), received)
    }

    @Test fun silenceNeverOpensTheMusicChannel() {
        val gate = DesktopSilenceGate()
        for (t in 0L..60_000L step 20) assertEquals(DesktopSilenceGate.Step.DROP, gate.step(if (t % 40 == 0L) 16 else 0, t))
        assertFalse(gate.open)
    }

    @Test fun theChannelStaysOpenBetweenTracksAndClosesOnceAfterwards() {
        val gate = DesktopSilenceGate()
        assertEquals(DesktopSilenceGate.Step.SEND, gate.step(4_000, 0))
        for (t in 20L..4_980L step 20) assertEquals(DesktopSilenceGate.Step.SEND, gate.step(0, t))
        assertEquals(DesktopSilenceGate.Step.SEND, gate.step(17, 5_000))
        assertEquals(DesktopSilenceGate.Step.SEND, gate.step(0, 9_999))
        assertEquals(DesktopSilenceGate.Step.STOP, gate.step(0, 10_000))
        assertEquals(DesktopSilenceGate.Step.DROP, gate.step(0, 10_020))
        assertEquals(DesktopSilenceGate.Step.SEND, gate.step(4_000, 12_000))
        gate.reset()
        assertEquals("after a call the channel is closed already", DesktopSilenceGate.Step.DROP, gate.step(0, 30_000))
    }

    @Test fun soundAfterASilenceHasItsOwnTime() {
        val clock = DesktopAudioClock()
        fun at(block: Int) = 1_000_000L + (block + 1) * 20_000L
        repeat(10) { assertEquals(1_000_000L + it * 20_000L, clock.read(960, at(it))) }
        repeat(500) { clock.skip(960) }
        assertEquals(1_000_000L + 510 * 20_000L, clock.read(960, at(510)))
    }
}
