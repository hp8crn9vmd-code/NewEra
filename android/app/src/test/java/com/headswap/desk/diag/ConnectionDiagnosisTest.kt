package com.headswap.desk.diag

import android.app.ApplicationExitInfo
import com.headswap.desk.diag.ConnectionDiagnosis.Cause
import com.headswap.desk.diag.ConnectionRecord.Death
import org.junit.Assert.*
import org.junit.Test

class ConnectionDiagnosisTest {
    private val start = 1_700_000_000_000L

    /** Connections one after another, [gapS] seconds apart. */
    private fun drive(vararg records: ConnectionRecord, gapS: Int = 5): List<ConnectionRecord> {
        var at = start
        return records.map { at += (gapS + it.seconds) * 1000L; it.copy(endedAt = at) }
    }
    private fun connection(seconds: Int, heard: Boolean = true, picture: Boolean = true, lost: Boolean = true, paused: Boolean = false,
                           refused: Boolean = false, air: Boolean = false, died: Death = Death.NO) =
        ConnectionRecord(0, seconds, heard, picture, lost, paused, refused, air, died)
    private fun check(records: List<ConnectionRecord>, afterMs: Long = 60_000) =
        ConnectionDiagnosis.check(records, (records.lastOrNull()?.endedAt ?: start) + afterMs)
    private fun cause(vararg records: ConnectionRecord, gapS: Int = 5) = check(drive(*records, gapS = gapS))?.cause

    @Test fun anOrdinaryDriveIsNoFault() {
        assertNull(check(emptyList()))
        assertNull("every drive ends with a cable that is pulled", cause(connection(1_800)))
        assertNull("the engine starts and the head unit with it", cause(connection(20), connection(1_800)))
        assertNull("the driver plugs in again after a stop", cause(connection(300), connection(300), connection(300), connection(300), gapS = 120))
        assertNull("the person disconnected", cause(connection(60, lost = false), connection(60, lost = false), connection(60, lost = false), connection(60, lost = false)))
    }

    @Test fun everyCauseNeedsItsOwnEvidence() {
        assertEquals(Cause.SILENT, cause(connection(12, heard = false, picture = false), connection(12, heard = false, picture = false)))
        assertEquals(Cause.NO_PICTURE, cause(connection(15, picture = false), connection(15, picture = false)))
        assertEquals(Cause.REFUSED, cause(connection(6, picture = false, refused = true), connection(6, picture = false, refused = true)))
        assertNull("a head unit that refuses and shows the picture all the same", cause(connection(60, refused = true), connection(60, refused = true)))
        assertEquals(Cause.SHORT, cause(connection(9), connection(11), connection(8), connection(10), connection(9)))
        assertEquals(Cause.UNSTABLE, cause(connection(100), connection(200), connection(90), connection(300)))
        assertEquals(Cause.AFTER_OWN_MENU, cause(connection(100, paused = true), connection(200, paused = true), connection(90)))
        assertNull("once is no pattern", cause(connection(12, heard = false, picture = false)))
    }

    @Test fun adviceFitsTheWayOfConnecting() {
        val cable = check(drive(connection(100), connection(200), connection(90), connection(300)))!!
        val air = check(drive(connection(100, air = true), connection(200, air = true), connection(90, air = true), connection(300, air = true)))!!
        assertTrue(cable.steps.first().contains("cable"))
        assertTrue(air.title.contains("Wi-Fi"))
        assertEquals("It broke 3 times on the last drive.", cable.evidence)
    }

    @Test fun whatWorksAgainIsNotReported() {
        assertNull("it settled", cause(connection(9), connection(9), connection(9), connection(9), connection(1_200)))
        assertNull("the last connection answers", cause(connection(9, heard = false, picture = false), connection(9, heard = false, picture = false), connection(120)))
        val bad = drive(connection(100), connection(200), connection(90), connection(300))
        assertNull("too long ago", check(bad, 4 * 24 * 3_600_000L))
        assertNull("the clock of the phone went back", check(bad, -1_000))
        val later = connection(900).copy(endedAt = bad.last().endedAt + 7_200_000)
        assertNull("the next drive was fine", check(bad + later))
    }

    @Test fun theEndOfTheAppCountsMoreThanTheConnection() {
        assertEquals(Cause.ENDED_BY_ANDROID, cause(connection(1_000, died = Death.ANDROID), connection(1_200)))
        assertEquals(Cause.FAULT, cause(connection(1_000, died = Death.FAULT)))
        assertEquals(Death.ANDROID, ConnectionLog.death(ApplicationExitInfo.REASON_LOW_MEMORY))
        assertEquals(Death.FAULT, ConnectionLog.death(ApplicationExitInfo.REASON_ANR))
        for (reason in listOf(ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_EXIT_SELF, ApplicationExitInfo.REASON_UNKNOWN))
            assertEquals(Death.NO, ConnectionLog.death(reason))
    }

    @Test fun aRecordSurvivesTheStorage() {
        for (record in listOf(connection(9, heard = false, picture = false), connection(70, paused = true, refused = true, air = true),
            connection(5, lost = false, died = Death.FAULT))) assertEquals(record, ConnectionRecord.read(record.write()))
        assertEquals(ConnectionRecord(42, 12, heard = false, picture = false, air = true),
            ConnectionRecord.read("42,12,0,0,1,0,0,1,NO"))
        val carLink = connection(15, picture = false, air = true).copy(protocol = ConnectionRecord.Protocol.CARLINK,
            stage = ConnectionRecord.Stage.WAITING_FOR_DESKTOP, endReason = "TIMEOUT")
        assertEquals(carLink, ConnectionRecord.read(carLink.write()))
        for (broken in listOf("", "1,2,3", "x,1,1,1,1,1,1,1,NO", "1,1,1,1,1,1,1,1,WHAT")) assertNull(ConnectionRecord.read(broken))
    }

    @Test fun carLinkPairingAndTransportFailuresHaveDifferentAdvice() {
        val waiting = connection(8, picture = false).copy(protocol = ConnectionRecord.Protocol.CARLINK,
            stage = ConnectionRecord.Stage.WAITING_FOR_DESKTOP, endReason = "TIMEOUT")
        val pin = waiting.copy(endReason = "REJECTED", lost = false)
        assertEquals(Cause.PAIRING, cause(pin, pin))
        assertNull(cause(pin, waiting))
        assertEquals(Cause.NO_PICTURE, cause(waiting, waiting))
        assertNull(cause(waiting, waiting.copy(endReason = null, lost = false)))
        val silent = waiting.copy(heard = false, stage = ConnectionRecord.Stage.CONNECTING)
        val result = check(drive(silent, silent))!!
        assertEquals(Cause.SILENT, result.cause)
        assertTrue(result.steps.first().contains("CarLink"))
        assertTrue(result.steps.none { it.contains("CarLife") })
    }

    @Test fun attemptsAcrossProtocolsAndTransportsDoNotCombine() {
        val carLife = connection(12, heard = false, picture = false)
        val carLink = carLife.copy(protocol = ConnectionRecord.Protocol.CARLINK, endReason = "TIMEOUT")
        assertNull(cause(carLife, carLink))
        assertNull(cause(carLink, carLife))
        assertNull(cause(carLink, carLink.copy(air = true)))
    }
}
