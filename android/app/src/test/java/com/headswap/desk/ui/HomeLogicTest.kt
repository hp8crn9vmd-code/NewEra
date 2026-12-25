package com.headswap.desk.ui

import com.headswap.desk.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeLogicTest {
    private fun inp(
        running: Boolean = false,
        status: String = "not running",
        protocol: Boolean = false,
        serverRunning: Boolean? = null,
        ended: Boolean = false,
        graceLeft: Int = -1,
        usbAudio: Boolean = true,
        setupError: UiText? = null,
        wireless: Boolean = false,
        refusedMs: Long = 0,
        hangs: Int = 0,
        worked: Boolean = false,
        refusedFresh: Boolean = false,
        checking: Boolean = false,
    ) = Inputs(
        running, status, protocol, serverRunning, ended, graceLeft, 8, usbAudio, setupError, wireless = wireless,
        refusedForMs = refusedMs, versionHangs = hangs, serverWorked = worked, refusedFresh = refusedFresh, serverChecking = checking,
    )

    @Test
    fun checkingWhileAutoProbeRuns() {
        // the check on opening is running, no result yet: not "Check" but "Checking", without buttons
        val s = HomeLogic.compute(inp(checking = true))
        assertEquals(UiText.res(R.string.home_title_checking), s.title)
        assertEquals(StageState.ACTIVE to UiText.res(R.string.home_stage_checking), s.stages[0].second)
        assertEquals(null, s.primary)
        // the previous check result matters more: while a repeated one runs, the screen does not flicker
        assertEquals(UiText.res(R.string.home_title_ready), HomeLogic.compute(inp(checking = true, serverRunning = true)).title)
        assertEquals(Phase.OFF, HomeLogic.compute(inp(checking = true, serverRunning = false)).phase)
        // the bridge matters more than the check
        assertEquals(Phase.WAITING, HomeLogic.compute(inp(checking = true, running = true, status = "bridge: waiting for cable")).phase)
    }

    @Test
    fun errorWhenCertificateMissing() {
        val err = UiText.res(R.string.home_err_no_cert)
        val s = HomeLogic.compute(inp(setupError = err))
        assertEquals(Phase.ERROR, s.phase)
        assertEquals(err, s.sub)
        assertEquals(Phase.WAITING, HomeLogic.compute(inp(serverRunning = true)).phase)
    }

    @Test
    fun offWhenNothingStarted() {
        // the check got a refusal: definitely not running
        val s = HomeLogic.compute(inp(serverRunning = false))
        assertEquals(Phase.OFF, s.phase)
        assertEquals(PrimaryAction.START_SERVER, s.primary)
        assertEquals(StageState.TODO, s.stages[0].second.first)
        // the user turns the head unit server on: an amber tone (not warn), a call-to-action title and a block of three
        // points
        assertEquals(Tone.PRI, s.tone)
        assertEquals(UiText.res(R.string.home_title_off), s.title)
        assertEquals(UiText.res(R.string.home_sub_start_chain), s.sub)
        assertEquals(true, s.showChain)
    }

    @Test
    fun waitingWhenServerStarted() {
        val s = HomeLogic.compute(inp(serverRunning = true))
        assertEquals(Phase.WAITING, s.phase)
        assertEquals(UiText.res(R.string.home_title_ready), s.title)
        assertEquals(OutlineAction.OPEN_AA, s.outline)
    }

    @Test
    fun unknownWhenProbeGaveNoAnswer() {
        // the check gave no answer (a failure or none yet): claim neither "running" nor "not running"
        val s = HomeLogic.compute(inp(serverRunning = null))
        assertEquals(Phase.OFF, s.phase)
        assertEquals(Tone.PRI, s.tone)
        assertEquals(HeroIcon.POWER, s.icon)
        assertEquals(UiText.res(R.string.home_title_unknown), s.title)
        assertEquals(UiText.res(R.string.home_sub_unknown), s.sub)
        assertEquals(StageState.PEND to UiText.res(R.string.home_stage_unknown), s.stages[0].second)
        assertEquals(PrimaryAction.START_SERVER, s.primary)
        assertNull(s.outline)
        assertEquals(false, s.showChain)
        assertEquals(UiText.res(R.string.notif_server_unknown), s.notifText)
    }

    @Test
    fun parkedTextDependsOnServerProbe() {
        // a check after the trip confirms the server: the previous text about the background
        val up = HomeLogic.compute(inp(ended = true, serverRunning = true))
        assertEquals(Phase.PARKED, up.phase)
        assertEquals(UiText.res(R.string.home_sub_parked), up.sub)
        assertEquals(UiText.res(R.string.notif_parked), up.notifText)
        // the check gave no answer: a neutral text
        val unknown = HomeLogic.compute(inp(ended = true, serverRunning = null))
        assertEquals(Phase.PARKED, unknown.phase)
        assertEquals(UiText.res(R.string.home_sub_parked_unknown), unknown.sub)
        assertEquals(UiText.res(R.string.notif_parked_unknown), unknown.notifText)
        // the server was stopped: "Start the head unit server"
        val down = HomeLogic.compute(inp(ended = true, serverRunning = false))
        assertEquals(Phase.OFF, down.phase)
        assertEquals(UiText.res(R.string.home_title_off), down.title)
    }

    @Test
    fun shortRefusalIsConnectingWhenProbeSaysRunning() {
        val status = "bridge: waiting for head unit server in AA"
        val up = HomeLogic.compute(inp(running = true, status = status, protocol = true, serverRunning = true))
        assertEquals(Phase.WAITING, up.phase)
        assertEquals(UiText.res(R.string.home_title_connecting), up.title)
        // without a check result the previous "Start the head unit server"
        val unknown = HomeLogic.compute(inp(running = true, status = status, protocol = true, serverRunning = null))
        assertEquals(Phase.OFF, unknown.phase)
        assertEquals(UiText.res(R.string.home_title_off), unknown.title)
    }

    @Test
    fun freshRefusalOnWorkedServerIsStartServerImmediately() {
        val status = "bridge: waiting for head unit server in AA"
        // a fresh start of the bridge: the refusal is outside the window after our session closed - the server is not
        // running, there is nothing to wait for
        val fresh = HomeLogic.compute(inp(running = true, status = status, protocol = true, worked = true, refusedFresh = true, refusedMs = 500))
        assertEquals(Phase.OFF, fresh.phase)
        assertEquals(UiText.res(R.string.home_title_off), fresh.title)
        assertEquals(PrimaryAction.START_SERVER, fresh.primary)
        // right after our own session closed a refusal is normal: "Connecting"
        val afterBye = HomeLogic.compute(inp(running = true, status = status, protocol = true, worked = true, refusedFresh = false, refusedMs = 500))
        assertEquals(Phase.WAITING, afterBye.phase)
        assertEquals(UiText.res(R.string.home_title_connecting), afterBye.title)
        // the check said "refused": ask to start it, even within the window
        val stopped = HomeLogic.compute(inp(running = true, status = status, protocol = true, worked = true, serverRunning = false, refusedFresh = false, refusedMs = 500))
        assertEquals(Phase.OFF, stopped.phase)
        assertEquals(UiText.res(R.string.home_title_off), stopped.title)
        // the check said "running": the freshness of the refusal does not matter
        val running = HomeLogic.compute(inp(running = true, status = status, protocol = true, worked = true, serverRunning = true, refusedFresh = true))
        assertEquals(Phase.WAITING, running.phase)
    }

    @Test
    fun connectedFromBridgeStatus() {
        val s = HomeLogic.compute(inp(running = true, status = "bridge: AA -> CarLife (transcoding)"))
        assertEquals(Phase.CONNECTED, s.phase)
        assertNull(s.outline)
        assertEquals(UiText.raw("USB"), s.stages[4].second.second)
        assertEquals(UiText.res(R.string.notif_video_usb), s.notifText)
        val noAudio = HomeLogic.compute(inp(running = true, status = "bridge: AA -> CarLife", usbAudio = false))
        assertEquals(StageState.PEND, noAudio.stages[4].second.first)
        assertEquals(UiText.res(R.string.notif_video), noAudio.notifText)
        assertEquals(HeroIcon.CAR_USB, s.icon)
    }

    @Test
    fun connectedOverWifiShowsWifi() {
        val s = HomeLogic.compute(inp(running = true, status = "bridge: AA -> CarLife (transcoding)", wireless = true))
        assertEquals(Phase.CONNECTED, s.phase)
        assertEquals(HeroIcon.CAR_WIFI, s.icon)
        assertEquals(UiText.res(R.string.home_sub_ok_wifi), s.sub)
        assertEquals(UiText.raw("CarLife 2.0 · Wi-Fi"), s.stages[1].second.second)
        assertEquals(UiText.raw("Wi-Fi"), s.stages[4].second.second)
        assertEquals(UiText.res(R.string.notif_video_wifi), s.notifText)
        val noAudio = HomeLogic.compute(inp(running = true, status = "bridge: AA -> CarLife", usbAudio = false, wireless = true))
        assertEquals(StageState.PEND, noAudio.stages[4].second.first)
        assertEquals(UiText.res(R.string.notif_video), noAudio.notifText)
    }

    @Test
    fun reconnectingShowsCountdown() {
        val s = HomeLogic.compute(inp(running = true, status = "bridge: USB lost, AA kept alive for 8 s", graceLeft = 5))
        assertEquals(Phase.RECONNECTING, s.phase)
        assertEquals(5, s.graceLeftS)
        assertEquals(UiText.res(R.string.notif_reconnecting, 5), s.notifText)
        assertEquals(StageState.PAUSE, s.stages[4].second.first)
    }

    @Test
    fun parkedAfterSessionEnded() {
        // the bridge itself properly closed an established session: "Car disconnected", the head unit server "is
        // running" in the background, without "checking" and buttons
        val s = HomeLogic.compute(inp(ended = true, serverRunning = true))
        assertEquals(Phase.PARKED, s.phase)
        assertEquals(Tone.PRI, s.tone)
        assertEquals(HeroIcon.CAR, s.icon)
        assertEquals(UiText.res(R.string.home_title_parked), s.title)
        assertEquals(UiText.res(R.string.home_sub_parked), s.sub)
        assertNull(s.primary)
        assertNull(s.outline)
        assertEquals(false, s.logLink)
        assertEquals(StageState.DONE to UiText.res(R.string.home_stage_working), s.stages[0].second)
        assertEquals(StageState.PEND, s.stages[1].second.first)
        assertEquals(UiText.res(R.string.home_stage_hu_parked), s.stages[1].second.second)
        assertEquals(UiText.res(R.string.notif_parked), s.notifText)
        // refusals and hangs of past connections do not change PARKED: SERVER_DOWN only with a live bridge
        val stale = HomeLogic.compute(inp(ended = true, serverRunning = true, refusedMs = 60_000, hangs = 3, worked = true))
        assertEquals(Phase.PARKED, stale.phase)
    }

    @Test
    fun serverDownWhenRefusedLongerThanFifteenSeconds() {
        val status = "bridge: waiting for head unit server in AA"
        val s = HomeLogic.compute(inp(running = true, status = status, protocol = true, refusedMs = HomeLogic.REFUSED_DOWN_MS, worked = true))
        assertEquals(Phase.ERROR, s.phase)
        assertEquals(Tone.ERR, s.tone)
        assertEquals(HeroIcon.ALERT, s.icon)
        assertEquals(UiText.res(R.string.home_title_server_down), s.title)
        assertEquals(UiText.res(R.string.home_sub_server_down), s.sub)
        assertEquals(StageState.ERR to UiText.res(R.string.home_stage_no_answer), s.stages[0].second)
        assertEquals(PrimaryAction.START_SERVER, s.primary)
        assertEquals(true, s.logLink)
        assertEquals(UiText.res(R.string.home_title_server_down), s.notifTitle)
        assertEquals(UiText.res(R.string.notif_server_down), s.notifText)
        // a short refusal (~6 s after ByeBye) is normal: the usual "Connecting", no red and no "Start the head unit
        // server"
        val short = HomeLogic.compute(inp(running = true, status = status, protocol = true, refusedMs = HomeLogic.REFUSED_DOWN_MS - 1, worked = true))
        assertEquals(Phase.WAITING, short.phase)
        assertEquals(false, short.showChain)
    }

    @Test
    fun serverDownWhenTwoAttemptsInARowHangWithoutVersionResponse() {
        val status = "bridge: AA disconnected"
        val s = HomeLogic.compute(inp(running = true, status = status, protocol = true, hangs = HomeLogic.HANGS_DOWN, worked = true))
        assertEquals(Phase.ERROR, s.phase)
        assertEquals(UiText.res(R.string.home_title_server_down), s.title)
        assertEquals(UiText.res(R.string.notif_server_down), s.notifText)
        // a single hang is not a conclusion yet: the usual "Connecting"
        val one = HomeLogic.compute(inp(running = true, status = status, protocol = true, hangs = 1, worked = true))
        assertEquals(Phase.WAITING, one.phase)
        assertEquals(UiText.res(R.string.home_title_connecting), one.title)
    }

    @Test
    fun serverDownNeedsEvidenceThatItWasUp() {
        // a newcomer: the server has never worked, a long refusal and hangs do not turn it red - the previous "Start
        // the head unit server"
        val fresh = HomeLogic.compute(inp(running = true, status = "bridge: waiting for head unit server in AA", refusedMs = 60_000))
        assertEquals(Phase.OFF, fresh.phase)
        assertEquals(UiText.res(R.string.home_title_off), fresh.title)
        assertEquals(true, fresh.showChain)
        assertEquals(Phase.WAITING, HomeLogic.compute(inp(running = true, status = "bridge: AA disconnected", hangs = 5)).phase)
    }

    @Test
    fun serverDownOnlyWhileBridgeAttemptsAndNotOnceConnected() {
        // no bridge (no cable): past refusals mean nothing
        assertEquals(Phase.OFF, HomeLogic.compute(inp(serverRunning = false, refusedMs = 60_000, hangs = 3, worked = true)).phase)
        // a session is running: the usual "Everything works", even if the counters have not been reset yet
        val connected = HomeLogic.compute(inp(running = true, status = "bridge: AA -> CarLife", refusedMs = 60_000, hangs = 3, worked = true))
        assertEquals(Phase.CONNECTED, connected.phase)
        // USB drop: grace keeps the session, there are no refusals
        val grace = HomeLogic.compute(inp(running = true, status = "bridge: USB lost, AA kept alive for 8 s", refusedMs = 60_000, worked = true))
        assertEquals(Phase.RECONNECTING, grace.phase)
    }

    @Test
    fun cableButServerRefusesIsOff() {
        val s = HomeLogic.compute(inp(running = true, status = "bridge: waiting for head unit server in AA", protocol = true))
        assertEquals(Phase.OFF, s.phase)
        assertEquals(Tone.PRI, s.tone)
        assertEquals(true, s.showChain)
        assertEquals(StageState.DONE, s.stages[1].second.first)
    }

    @Test
    fun cableConnectingIsWaiting() {
        val s = HomeLogic.compute(inp(running = true, status = "bridge: start"))
        assertEquals(Phase.WAITING, s.phase)
        assertEquals(UiText.res(R.string.home_title_connecting), s.title)
        assertNull(s.primary)
    }
}
