package com.headswap.desk.aa

import carlife.phone.protocol.*
import carlife.phone.security.HuAuth
import carlife.phone.session.Handshake
import carlife.phone.session.ProtocolHandshake
import carlife.phone.session.OutCmd

import carlife.phone.video.AnnexB
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import com.headswap.desk.aa.AapSessionTest.Phone as FakePhone

class FakeLink : CarlifeLink {
    val sent = CopyOnWriteArrayList<ByteArray>()
    val texts = CopyOnWriteArrayList<String>()
    @Volatile var hides = 0
    @Volatile var accept = true
    override fun sendVideo(payload: ByteArray): Boolean {
        if (!accept) return false
        sent.add(payload)
        return true
    }

    override fun showPlaceholder(text: String) {
        texts.add(text)
    }

    override fun hidePlaceholder() {
        hides++
    }

    @Volatile var takeovers = 0
    override fun sendVideoTakeover(payload: ByteArray): Boolean {
        val ok = sendVideo(payload)
        if (ok) takeovers++
        return ok
    }

    class Audio(val chan: Int, val type: Int, val payload: ByteArray)

    val audio = CopyOnWriteArrayList<Audio>()
    override fun sendAudio(channel: Int, type: Int, payload: ByteArray): Boolean {
        if (!accept) return false
        audio.add(Audio(channel, type, payload))
        events.add("A${channel}:0x%x".format(type))
        return true
    }

    val modules = CopyOnWriteArrayList<Pair<Int, Int>>()
    /** All audio control in send order: "A<channel>:0x<type>" and "M<module>=<status>". */
    val events = CopyOnWriteArrayList<String>()
    override fun sendModuleStatus(module: Int, status: Int): Boolean {
        if (!accept) return false
        modules.add(module to status)
        events.add("M$module=$status")
        return true
    }

    @Volatile var desktops = 0
    override fun goToDesktop() {
        desktops++
    }

    @Volatile var mediaDrops = 0
    override fun dropQueuedMedia(): Int {
        mediaDrops++
        return 0
    }
}

class FakePeer : AaPeer {
    /** Single-finger projection (action, x, y) of the first pointer - for the old checks. */
    val touches = CopyOnWriteArrayList<Triple<Int, Int, Int>>()

    /** Full form: (action, action_index, fingers). */
    val events = CopyOnWriteArrayList<Triple<Int, Int, List<TouchPoint>>>()
    @Volatile var keyframes = 0
    override fun sendTouch(action: Int, actionIndex: Int, points: List<TouchPoint>) {
        events.add(Triple(action, actionIndex, points))
        touches.add(Triple(action, points[0].x, points[0].y))
    }

    override fun requestKeyFrame() {
        keyframes++
    }

    val keys = CopyOnWriteArrayList<Int>()
    override fun sendKey(keycode: Int) {
        keys.add(keycode)
    }

    val rotary = CopyOnWriteArrayList<Int>()
    override fun sendRotary(delta: Int) {
        rotary.add(delta)
    }

    @Volatile var natives = 0
    override fun sendVideoFocusNative() {
        natives++
    }

    val nights = CopyOnWriteArrayList<Boolean>()
    override fun sendNightMode(night: Boolean) {
        nights.add(night)
    }
}

class AaBridgeCoreTest {
    private val sps = Golden.hex("00000001 67 42c01f da0140")
    private val pps = Golden.hex("00000001 68 ce3c80")
    private val cfg = sps + pps
    private val idr = Golden.hex("00000001 65") + ByteArray(100) { (it + 1).toByte() }
    private val p1 = Golden.hex("00000001 41") + ByteArray(30) { 0x22 }
    private var now = 0L
    private val link = FakeLink()
    private val logs = CopyOnWriteArrayList<String>()
    private val core = AaBridgeCore({ l, _ -> logs.add(l) }, { now }).also { it.attach(link) }

    private fun types(b: ByteArray) = AnnexB.nalTypes(b)

    @Test
    fun mobisFlagFromHuInfoOrChannelForcesTranscode() {
        // h242: Tucson (Mobis CCNC) is recognized by HU_INFO, the fallback sign is channel 20022188
        assertFalse(core.huMobisNx4c)
        core.onHuInfo("Samsung", "SM-A", "a", "exynos")
        core.onHuStatistic("20082122")
        assertFalse(core.huMobisNx4c)
        core.onHuInfo("Mobis", "AVN5", "other", "OTHER")      // another Mobis HU does not turn the flag on by manufacturer
        assertFalse(core.huMobisNx4c)
        core.transcodeEnabled = false
        core.onHuInfo("Mobis", "CCNC", "NX4C", "CCNC")
        assertTrue(core.huMobisNx4c)
        assertTrue(core.transcodeEnabled)
        assertEquals(1, logs.count { it == "MOBIS CCNC: Baidu mode is on" })
        core.onHuStatistic("20022188")                        // does not write the line again
        assertEquals(1, logs.count { it == "MOBIS CCNC: Baidu mode is on" })
        core.attach(link)
        assertFalse(core.huMobisNx4c)
        core.onHuStatistic("20022188")
        assertTrue(core.huMobisNx4c)
        core.attach(link)
        core.onHuInfo(null, null, null, "CCNC")               // board only
        assertTrue(core.huMobisNx4c)
    }

    @Test
    fun huThemeDrivesAaNightModeAndSurvivesPeerReconnect() {
        val p = FakePeer()
        core.peer = p
        assertEquals(listOf(false), p.nights.toList())        // before CHANGE_MD_THEME - day
        core.onCarlifeTheme(AaBridgeCore.THEME_DARK)
        core.onCarlifeTheme(AaBridgeCore.THEME_AUTO)
        core.onCarlifeTheme(null)                              // without the field the theme is left alone
        core.onCarlifeTheme(AaBridgeCore.THEME_DARK)
        assertEquals(listOf(false, true, false, true), p.nights.toList())
        assertEquals(AaBridgeCore.THEME_DARK, core.huTheme)
        val p2 = FakePeer()
        core.peer = p2                                         // a new AA session gets the current theme right away
        assertEquals(listOf(true), p2.nights.toList())
    }

    @Test
    fun startsWithPlaceholderAndHidesItOnFirstIdrGluedWithConfig() {
        assertEquals(listOf(AaBridgeCore.TEXT_CONNECTING), link.texts.toList())
        assertEquals(AaBridgeCore.Source.PLACEHOLDER, core.activeSource)
        core.onCarlifeStart()
        core.onCodecConfig(cfg)
        core.onFrame(idr, 1)
        assertEquals(1, link.sent.size)
        assertArrayEquals(cfg + idr, link.sent[0])            // SPS+PPS+IDR in one message
        assertEquals(listOf(7, 8, 5), types(link.sent[0]))
        assertEquals(1, link.hides)
        assertEquals(1, link.takeovers)                       // the first AA IDR atomically turns off the placeholder frames
        assertEquals(AaBridgeCore.Source.AA, core.activeSource)
    }

    @Test
    fun dropsPFramesUntilIdrThenPassesThem() {
        core.onCarlifeStart()
        core.onCodecConfig(cfg)
        core.onFrame(p1, 1)
        core.onFrame(p1, 2)
        assertEquals(0, link.sent.size)
        assertEquals(2L, core.dropped)
        assertEquals(0, link.hides)                           // while there has been no IDR, the placeholder stays
        core.onFrame(idr, 3)
        core.onFrame(p1, 4)
        assertEquals(2, link.sent.size)
        assertArrayEquals(p1, link.sent[1])
        assertEquals(2L, core.dropped)
    }

    @Test
    fun idrWithInlineSpsPpsIsNotGluedTwice() {
        core.onCarlifeStart()
        core.onCodecConfig(cfg)
        core.onFrame(cfg + idr, 1)
        assertArrayEquals(cfg + idr, link.sent[0])
        assertEquals(listOf(7, 8, 5), types(link.sent[0]))
    }

    @Test
    fun threeByteStartCodesAreNormalizedToFour() {
        val cfg3 = Golden.hex("000001 67 42c01f da0140 000001 68 ce3c80")
        val idr3 = Golden.hex("000001 65 aabbcc")
        val p3 = Golden.hex("000001 41 11")
        core.onCarlifeStart()
        core.onCodecConfig(cfg3)
        core.onFrame(idr3, 1)
        core.onFrame(p3, 2)
        assertArrayEquals(cfg + Golden.hex("00000001 65 aabbcc"), link.sent[0])
        assertArrayEquals(Golden.hex("00000001 41 11"), link.sent[1])
    }

    @Test
    fun idrWithoutAnyConfigIsDropped() {
        core.onCarlifeStart()
        core.onFrame(idr, 1)
        assertEquals(0, link.sent.size)
        assertEquals(AaBridgeCore.Source.PLACEHOLDER, core.activeSource)
    }

    @Test
    fun nothingGoesBeforeCarlifeStart() {
        core.onCodecConfig(cfg)
        core.onFrame(idr, 1)
        assertEquals(0, link.sent.size)
        assertEquals(1L, core.dropped)
    }

    @Test
    fun carlifeStartResetsGateAndRequestsKeyframeWhenAaIsAlreadyStreaming() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeStart()
        core.onCodecConfig(cfg)
        core.onFrame(idr, 1)                                  // gate open
        core.onFrame(p1, 2)
        assertEquals(2, link.sent.size)
        now = 10_000
        core.onCarlifeStart()                                 // the HU restarted video: a new IDR is needed
        core.onFrame(p1, 3)                                   // P before the IDR dropped
        assertEquals(2, link.sent.size)
        core.tick()
        assertEquals("key frame right away: AA is already playing", 1, peer.keyframes)
        core.tick()
        assertEquals("at most once every 4 s", 1, peer.keyframes)
        now += 4000
        core.tick()
        assertEquals(2, peer.keyframes)
        core.onFrame(idr, 4)                                  // after the IDR the requests stop
        assertArrayEquals(cfg + idr, link.sent[2])
        now += AaBridgeCore.SPS_CROP_KICK_MS + 10_000
        core.tick()
        assertEquals("the repeated h529 frame was at the first start of the session, there is none after the second START", 2, peer.keyframes)
        assertEquals(0, logs.count { it.contains("repeated key frame") })
    }

    @Test
    fun noRepeatedKeyframeAfterPauseStartAndNewFirstIdr() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeStart()
        core.onCodecConfig(cfg)
        core.onFrame(idr, 1)                                  // the session's first IDR at now=0
        now = AaBridgeCore.SPS_CROP_KICK_MS
        core.tick()
        assertEquals("repeated frame at the first start", 1, peer.keyframes)
        now = 10_000
        core.onCarlifePause()
        core.onCarlifeStart()                                 // the NATIVE -> PROJECTED cycle from START itself
        assertEquals("START after PAUSE: a cycle from START", 2, peer.keyframes)
        core.onFrame(idr, 2)                                  // a new first IDR after START
        now += AaBridgeCore.SPS_CROP_KICK_MS + 10_000
        core.tick()
        assertEquals("no repeated frame after PAUSE/START", 2, peer.keyframes)
        assertEquals(1, logs.count { it.contains("repeated key frame") })
    }

    @Test
    fun repeatedKeyframeAgainOnNewCarlifeSession() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeStart()
        core.onCodecConfig(cfg)
        core.onFrame(idr, 1)
        now = AaBridgeCore.SPS_CROP_KICK_MS
        core.tick()
        assertEquals(1, peer.keyframes)
        now = 20_000
        core.attach(FakeLink())                               // USB came back with AA alive: a new CarLife session
        core.onCarlifeStart()
        assertEquals("START of a new session: a cycle", 2, peer.keyframes)
        core.onFrame(idr, 2)
        now += AaBridgeCore.SPS_CROP_KICK_MS - 1
        core.tick()
        assertEquals("no repeated frame before 2000 ms", 2, peer.keyframes)
        now += 1
        core.tick()
        assertEquals("the repeated frame is back in a new session", 3, peer.keyframes)
        now += 10_000
        core.tick()
        assertEquals("exactly one", 3, peer.keyframes)
        assertEquals(2, logs.count { it.contains("repeated key frame") })
    }

    /** Passthrough, the IDR went out at now=0, then P-frames; the peer is connected. */
    private fun h295Setup(hondaFlag: Boolean): FakePeer {
        val peer = FakePeer()
        core.peer = peer
        if (hondaFlag) core.onHuStatistic(AaBridgeCore.HONDA_20772121_CHANNEL)
        core.onCarlifeStart()
        core.onCodecConfig(cfg)
        core.onFrame(idr, 1)
        core.onFrame(p1, 2)
        return peer
    }

    @Test
    fun h295TouchAfterIdleAndStaleIdrRequestsKeyframeCycleAndKeepsGateOpen() {
        val peer = h295Setup(true)
        val sentBefore = link.sent.size
        now = 5000
        core.onCarlifeTouch(0, 10, 10)
        assertEquals("the touch went to AA", 1, peer.touches.size)
        assertEquals("a full cycle right away", 1, peer.keyframes)
        assertTrue(logs.any { it == "BRIDGE h295: a touch 5000 ms without an IDR, the first touch of the session -> keyframe cycle" })
        core.onFrame(p1, 3)                                   // the gate is open: a P-frame passes
        assertEquals(sentBefore + 1, link.sent.size)
        assertArrayEquals(p1, link.sent.last())
        core.onTouch(0)                                       // the HU's second DOWN (~2 ms): the pause in touches is ~0, no trigger
        assertEquals(1, peer.keyframes)
        core.tick()                                           // there is no separate h295 fallback; the tick only gives the repeat h529 frame (more than 2 s since the IDR at 0)
        assertEquals(2, peer.keyframes)
        core.tick()
        assertEquals("the repeated frame happens only once", 2, peer.keyframes)
        now = 5400
        core.onFrame(idr, 4)                                  // an IDR in the normal branch (the gate is open), without a takeover
        assertEquals(1, link.takeovers)
        assertEquals(1, link.hides)
        core.onFrame(p1, 5)
        assertArrayEquals(p1, link.sent.last())
    }

    @Test
    fun h295AwaitedBareIdrIsGluedWithAaConfig() {
        h295Setup(true)
        now = 5000
        core.onTouch(0)
        now = 7500
        core.onFrame(idr, 4)
        assertArrayEquals(cfg + idr, link.sent.last())
        assertEquals(listOf(7, 8, 5), types(link.sent.last()))
        assertTrue(logs.any { it.startsWith("BRIDGE h295: IDR 2500 ms after the touch, nal=[5] -> [7, 8, 5]") })
        now = 7600
        core.onFrame(idr, 5)                                  // the wait is over: the next IDR as in main
        assertArrayEquals(idr, link.sent.last())
        core.onFrame(p1, 6)
        assertArrayEquals(p1, link.sent.last())
    }

    @Test
    fun h295AwaitedIdrWithInlineSpsPpsIsNotGluedAgain() {
        h295Setup(true)
        now = 5000
        core.onTouch(0)
        now = 6000
        core.onFrame(cfg + idr, 4)
        assertArrayEquals(cfg + idr, link.sent.last())
        assertTrue(logs.any { it.startsWith("BRIDGE h295: IDR 1000 ms after the touch, nal=[7, 8, 5] -> [7, 8, 5]") })
    }

    @Test
    fun h295IdrWithoutTriggerIsNotGlued() {
        h295Setup(true)
        now = 100
        core.onFrame(idr, 4)
        assertArrayEquals(idr, link.sent.last())
        now = 2000                                            // the IDR is fresh: no trigger even after a pause
        core.onTouch(0)
        core.onFrame(idr, 5)
        assertArrayEquals(idr, link.sent.last())
        assertTrue(logs.none { it.startsWith("BRIDGE h295: IDR ") })
    }

    @Test
    fun h295PFramesAfterTriggerAreNotTouched() {
        h295Setup(true)
        now = 5000
        core.onTouch(0)
        core.onFrame(p1, 3)
        assertArrayEquals(p1, link.sent.last())
    }

    @Test
    fun h295IdrAfterGiveUpIsNotGlued() {
        h295Setup(true)
        now = 5000
        core.onTouch(0)
        now = 15_100
        core.tick()                                           // 10.1 s without an IDR: the wait is dropped
        core.onFrame(idr, 4)
        assertArrayEquals(idr, link.sent.last())
        assertTrue(logs.none { it.startsWith("BRIDGE h295: IDR ") })
    }

    @Test
    fun h295NoTriggerIfPreviousTouchWasLessThanIdleAgo() {
        val peer = h295Setup(true)
        now = 1000
        core.onTouch(0)                                       // the IDR is fresh, but the touch is remembered
        now = 3000
        core.onTouch(2)                                       // MOVE counts as a touch too
        now = 6900                                            // the IDR is old, the previous touch was 3.9 s ago (< 4 s)
        core.onTouch(0)
        assertEquals("a pause of 3.9 s < 4 s", 0, peer.keyframes)
        now = 10_900                                          // the previous touch was exactly 4 s ago
        core.onTouch(0)
        assertEquals(1, peer.keyframes)
    }

    @Test
    fun h295FreshIdrDoesNotTriggerEvenAfterIdle() {
        val peer = h295Setup(true)
        now = 2000                                            // the IDR was 2 s ago (<= 2.5 s)
        core.onTouch(0)
        assertEquals(0, peer.keyframes)
    }

    @Test
    fun h295RateLimitsRepeatedTriggers() {
        val peer = h295Setup(true)
        now = 5000
        core.onTouch(0)
        assertEquals(1, peer.keyframes)
        now = 9100                                            // a pause of 4.1 s, but 4.1 s since the trigger is > 3 s: allowed again
        core.onTouch(0)
        assertEquals(2, peer.keyframes)
        now = 13_200
        core.onFrame(idr, 4)
        now = 20_000
        core.tick()
        assertEquals("tick adds only the repeated h529 frame, no h295 cycles", 3, peer.keyframes)
        core.tick()
        assertEquals(3, peer.keyframes)
    }

    @Test
    fun repeatedKeyframe2sAfterFirstIdrWithoutCrop() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeStart()
        core.onCodecConfig(cfg)
        core.onFrame(idr, 1)                                  // passthrough without SPS crop (R1080), IDR at now=0
        now = AaBridgeCore.SPS_CROP_KICK_MS - 1
        core.tick()
        assertEquals("no repeated frame before 2000 ms", 0, peer.keyframes)
        assertTrue(logs.none { it.contains("repeated key frame") })
        now = AaBridgeCore.SPS_CROP_KICK_MS
        core.tick()
        assertEquals(1, peer.keyframes)
        assertEquals(1, logs.count { it.contains("repeated key frame") })
        now += 10_000
        core.tick()
        assertEquals("only once", 1, peer.keyframes)
        assertEquals(1, logs.count { it.contains("repeated key frame") })
    }

    @Test
    fun h295DoesNothingWithoutHondaFlag() {
        val peer = h295Setup(false)
        now = 60_000
        core.onTouch(0)
        assertEquals(0, peer.keyframes)
        core.onFrame(p1, 3)
        assertArrayEquals(p1, link.sent.last())               // gate open
    }

    @Test
    fun h295MoveUpAreNotTriggersAndAttachResetsFlag() {
        val peer = h295Setup(true)
        now = 60_000
        core.onTouch(2)                                       // MOVE is not a trigger
        core.onTouch(1)                                       // UP is not a trigger
        assertEquals(0, peer.keyframes)
        assertTrue(core.huHonda20772121)
        core.attach(link)                                     // a new session resets the HU flag
        assertFalse(core.huHonda20772121)
        core.onHuStatistic(AaBridgeCore.HONDA_20832125_CHANNEL) // Vezel: the same workaround after reversing
        assertTrue(core.huHonda20772121)
    }

    private fun AaBridgeCore.onTouch(action: Int) = onCarlifeTouch(action, 10, 10)

    @Test
    fun keyframeRequestWaitsForDelayWhenAaVideoAppearsAfterStart() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeStart()
        now = 1000
        core.onCodecConfig(cfg)                               // AA video started, but no IDR
        core.tick()                                           // wait countdown
        now = 2000
        core.tick()
        assertEquals(0, peer.keyframes)                       // 1 s < 1.5 s
        now = 2600
        core.tick()
        assertEquals(1, peer.keyframes)
    }

    @Test
    fun touchMapping() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeTouch(0, 40, 675)
        core.onCarlifeTouch(2, 41, 676)
        core.onCarlifeTouch(1, 41, 676)
        core.onCarlifeTouch(3, 1, 1)                          // no counterpart
        assertEquals(listOf(Triple(0, 40, 675), Triple(2, 41, 676), Triple(1, 41, 676)), peer.touches.toList())
        core.peer = null
        core.onCarlifeTouch(0, 5, 5)                          // AA not connected: ignored without exceptions
        assertEquals(3, peer.touches.size)
        assertTrue(logs.any { it.contains("DOWN 40,675") })
    }

    @Test
    fun desktopCancelReleasesBothPointersAndStartsFreshGesture() {
        val peer = FakePeer()
        core.peer = peer
        core.desktopInputEnabled = true
        core.onCarlifeTouch(0, 100, 100)
        core.onCarlifeTouch(261, 100, 100, 300, 300)
        core.onCarlifeTouch(3, 0, 0)
        assertEquals(Triple(3, 0, pts(0, 100, 100, 1, 300, 300)), peer.events.last())
        core.onCarlifeTouch(3, 0, 0) // A second cancellation must not synthesize a contact.
        assertEquals(3, peer.events.size)
        core.onCarlifeTouch(0, 50, 60)
        core.onCarlifeTouch(1, 50, 60)
        assertEquals(Triple(0, 0, pts(0, 50, 60)), peer.events[3])
        assertEquals(Triple(1, 0, pts(0, 50, 60)), peer.events[4])
    }

    @Test
    fun desktopDetachCancelsContactsWithoutReplayingBufferedMoves() {
        val peer = FakePeer()
        core.peer = peer
        core.desktopInputEnabled = true
        core.touchDecimationProvider = { TouchDecimation.X2 }
        core.onCarlifeTouch(0, 10, 10)
        core.onCarlifeTouch(2, 11, 11)
        core.onCarlifeTouch(2, 12, 12) // Buffered, not sent to the desktop yet.
        core.onCarlifeClosed(FakeLink()) // Stale session must not cancel the current gesture.
        assertEquals(2, peer.events.size)
        core.onCarlifeClosed(link)
        assertEquals(Triple(3, 0, pts(0, 11, 11)), peer.events.last())
        core.attach(FakeLink())
        core.onCarlifeTouch(0, 20, 20)
        assertEquals(listOf(0, 2, 3, 0), peer.events.map { it.first })
        assertEquals(Triple(0, 0, pts(0, 20, 20)), peer.events.last())
    }

    @Test
    fun desktopCancelDropsPendingMovePacerTimer() {
        val timers = FakeTimers()
        val c = AaBridgeCore({ _, _ -> }, { timers.now }, audioSchedule = timers::schedule).also { it.attach(link) }
        val peer = FakePeer()
        c.peer = peer
        c.desktopInputEnabled = true
        c.onHuStatistic("20082114") // Delphi smoothing queues the second move.
        c.onCarlifeTouch(0, 10, 10)
        c.onCarlifeTouch(2, 11, 11)
        c.onCarlifeTouch(2, 12, 12)
        c.onCarlifeTouch(3, 0, 0)
        timers.advance(TouchBurstPacer.DEFAULT_INTERVAL_MS * 2)
        assertEquals(listOf(0, 2, 3), peer.events.map { it.first })
    }

    @Test
    fun vwCns2DelphiSpreadsMoveBurst() {
        val timers = FakeTimers()
        val c = AaBridgeCore({ l, _ -> logs.add(l) }, { timers.now }, audioSchedule = timers::schedule).also { it.attach(link) }
        val peer = FakePeer()
        c.peer = peer
        c.onHuStatistic("20082114")                           // h425: the HU buffers MOVE for ~190 ms and sends them in a burst
        c.onCarlifeTouch(0, 10, 10)
        c.onCarlifeTouch(2, 11, 11)                           // the first MOVE of the burst goes out right away
        c.onCarlifeTouch(2, 12, 12)
        c.onCarlifeTouch(2, 13, 13)
        c.onCarlifeTouch(2, 14, 14)
        assertEquals(listOf(Triple(0, 10, 10), Triple(2, 11, 11)), peer.touches.toList())
        timers.advance(TouchBurstPacer.DEFAULT_INTERVAL_MS / 4)  // a burst of 4: step = interval / 4
        assertEquals(Triple(2, 12, 12), peer.touches.last())
        assertEquals(3, peer.touches.size)                    // the rest are still queued
        c.onCarlifeTouch(1, 14, 14)                           // UP: first the queue, then UP
        assertEquals(
            listOf(Triple(0, 10, 10), Triple(2, 11, 11), Triple(2, 12, 12), Triple(2, 13, 13), Triple(2, 14, 14), Triple(1, 14, 14)),
            peer.touches.toList(),
        )
    }

    @Test
    fun touchOnOtherHuDispatchesMovesImmediately() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeTouch(0, 10, 10)
        core.onCarlifeTouch(2, 11, 11)
        core.onCarlifeTouch(2, 12, 12)
        assertEquals(3, peer.touches.size)
    }

    @Test
    fun touchDecimationX2SkipsEverySecondMove() {
        val peer = FakePeer()
        core.peer = peer
        core.touchDecimationProvider = { TouchDecimation.X2 }
        core.onCarlifeTouch(0, 10, 10)
        for (y in 11..14) core.onCarlifeTouch(2, y, y)
        core.onCarlifeTouch(1, 14, 14)
        assertEquals(
            listOf(Triple(0, 10, 10), Triple(2, 11, 11), Triple(2, 13, 13), Triple(2, 14, 14), Triple(1, 14, 14)),
            peer.touches.toList(),
        )
        assertTrue(logs.any { it.contains("MOVE decimation ×2") })
    }

    private fun pts(vararg p: Int) = p.toList().chunked(3).map { TouchPoint(it[0], it[1], it[2]) }

    /** Some HUs repeat DOWN while the finger is still on the screen; the drag must go on. */
    @Test
    fun repeatedDownCannotSplitAnActiveDrag() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeTouch(0, 50, 50)
        core.onCarlifeTouch(0, 50, 50)
        now += 4000
        core.onCarlifeTouch(0, 53, 54)
        core.onCarlifeTouch(2, 60, 70)
        core.onCarlifeTouch(0, 50, 50)
        core.onCarlifeTouch(1, 60, 70)
        core.onCarlifeTouch(0, 50, 50)
        core.onCarlifeTouch(1, 50, 50)
        assertEquals(
            listOf(Triple(0, 50, 50), Triple(2, 53, 54), Triple(2, 60, 70), Triple(1, 60, 70), Triple(0, 50, 50), Triple(1, 50, 50)),
            peer.touches.toList(),
        )
    }

    @Test
    fun moveAndUpWithoutAFingerDownAreIgnored() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeTouch(2, 10, 10)
        core.onCarlifeTouch(261, 10, 10, 50, 50)
        core.onCarlifeTouch(1, 10, 10)
        assertTrue(peer.events.isEmpty())
    }

    @Test
    fun changingTheReceiverOrTheVideoSizeReleasesTheDesktopFinger() {
        val first = FakePeer()
        val second = FakePeer()
        core.peer = first
        core.desktopInputEnabled = true
        core.onCarlifeTouch(0, 100, 100)
        core.peer = second
        assertEquals(Triple(3, 0, pts(0, 100, 100)), first.events.last())
        core.onCarlifeTouch(2, 110, 110)                               // the rest of the old gesture
        core.onCarlifeTouch(1, 110, 110)
        assertTrue(second.events.isEmpty())
        core.onCarlifeTouch(0, 20, 20)
        core.videoMode = VideoMode.entries.first { it != core.videoMode }
        assertEquals(listOf(0, 3), second.events.map { it.first })
    }

    @Test
    fun pinchSecondFingerUpFirst() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeTouch(0, 100, 100)
        core.onCarlifeTouch(5 or (1 shl 8), 100, 100, 300, 300)        // 261
        core.onCarlifeTouch(2, 90, 90, 310, 310)
        core.onCarlifeTouch(2, 85, 85)                                 // px/py = 0: the second finger in its previous place
        core.onCarlifeTouch(2, 80, 80, 320, 320)
        core.onCarlifeTouch(6 or (1 shl 8), 80, 80, 320, 320)          // 262
        core.onCarlifeTouch(2, 81, 81)
        core.onCarlifeTouch(1, 81, 81)
        assertEquals(
            listOf(
                Triple(0, 0, pts(0, 100, 100)),
                Triple(5, 1, pts(0, 100, 100, 1, 300, 300)),
                Triple(2, 0, pts(0, 90, 90, 1, 310, 310)),
                Triple(2, 0, pts(0, 85, 85, 1, 310, 310)),
                Triple(2, 0, pts(0, 80, 80, 1, 320, 320)),
                Triple(6, 1, pts(0, 80, 80, 1, 320, 320)),
                Triple(2, 0, pts(0, 81, 81)),
                Triple(1, 0, pts(0, 81, 81)),
            ),
            peer.events.toList(),
        )
        assertTrue(logs.any { it.contains("POINTER_DOWN[1] fingers 2") })
    }

    @Test
    fun pinchFirstFingerUpKeepsId() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeTouch(0, 10, 10)
        core.onCarlifeTouch(261, 10, 10, 50, 50)
        core.onCarlifeTouch(6, 12, 12, 52, 52)                         // the finger of index 0 lifted
        core.onCarlifeTouch(2, 55, 55)                                 // the remaining finger is now in x,y, id 1
        core.onCarlifeTouch(1, 56, 56)
        core.onCarlifeTouch(0, 7, 7)                                   // a new gesture: id 0 again
        core.onCarlifeTouch(1, 7, 7)
        assertEquals(
            listOf(
                Triple(0, 0, pts(0, 10, 10)),
                Triple(5, 1, pts(0, 10, 10, 1, 50, 50)),
                Triple(6, 0, pts(0, 12, 12, 1, 52, 52)),
                Triple(2, 0, pts(1, 55, 55)),
                Triple(1, 0, pts(1, 56, 56)),
                Triple(0, 0, pts(0, 7, 7)),
                Triple(1, 0, pts(0, 7, 7)),
            ),
            peer.events.toList(),
        )
    }

    @Test
    fun pinchLostPointerUpAndThirdFinger() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeTouch(0, 10, 10)
        core.onCarlifeTouch(261, 10, 10)                               // without pointer fields: the second finger in x,y (as in Baidu)
        core.onCarlifeTouch(5 or (2 shl 8), 10, 10, 20, 20)            // a third finger: not forwarded
        core.onCarlifeTouch(1, 11, 11)                                 // POINTER_UP lost: first lift the second one
        assertEquals(
            listOf(
                Triple(0, 0, pts(0, 10, 10)),
                Triple(5, 1, pts(0, 10, 10, 1, 10, 10)),
                Triple(6, 1, pts(0, 10, 10, 1, 10, 10)),
                Triple(1, 0, pts(0, 11, 11)),
            ),
            peer.events.toList(),
        )
    }

    @Test
    fun hardKeyMapping() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeHardKey(16)                             // SEEK_ADD
        core.onCarlifeHardKey(15)                             // SEEK_SUB
        core.onCarlifeHardKey(0x1F)                           // MEDIA_START
        core.onCarlifeHardKey(0x2F)                           // DEL: no counterpart
        assertEquals(listOf(87, 88, 126), peer.keys.toList())
        assertTrue(logs.any { it.contains("wheel keycode=16 -> AA KEYCODE 87") })
        core.peer = null
        core.onCarlifeHardKey(16)                             // AA not connected: ignored without exceptions
        assertEquals(3, peer.keys.size)
        assertTrue(AaBridgeCore.HARD_KEY_TO_ANDROID.values.all { it in AapMessages.KEYCODES_SUPPORTED })
    }

    @Test
    fun desktopHomeMappingIsOptInAndKeepsMainAndBackKeys() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeHardKey(0x01) // CarLife HOME belongs to the HU in AA mode.
        assertTrue(peer.keys.isEmpty())
        core.onCarlifeHardKey(0x1E) // MAIN already maps to Android HOME.
        assertEquals(listOf(3), peer.keys.toList())

        core.mapHomeKey = true
        core.onCarlifeHardKey(0x01)
        core.onCarlifeHardKey(0x0E)
        assertEquals(listOf(3, 3, 4), peer.keys.toList())

        core.mapHomeKey = false
        core.onCarlifeHardKey(0x01)
        assertEquals(listOf(3, 3, 4), peer.keys.toList())
        core.mapHomeKey = true
        core.peer = null
        core.onCarlifeHardKey(0x01) // Disconnected desktop must not crash or queue a stale key.
        assertEquals(listOf(3, 3, 4), peer.keys.toList())
    }

    @Test
    fun seekKeysAnswerCall() {
        val peer = FakePeer()
        core.peer = peer
        var call = PhoneCall.RINGING
        core.phoneCallProvider = { call }
        core.onCarlifeHardKey(16)                             // a foreign HU: seek as before
        core.onCarlifeHardKey(0)                              // a foreign HU: keycode 0 ignored
        assertEquals(listOf(87), peer.keys.toList())
        peer.keys.clear()
        core.onHuStatistic("20082114")                        // VW CNS2 Delphi (a tester)
        core.onCarlifeHardKey(15)                             // ringing: back (green on the left) = answer
        core.onCarlifeHardKey(16)                             // ringing: forward (red on the right) = reject
        call = PhoneCall.ACTIVE
        core.onCarlifeHardKey(15)                             // in a call: back is swallowed
        core.onCarlifeHardKey(16)                             // in a call: forward = hang up
        call = PhoneCall.IDLE
        core.onCarlifeHardKey(16)                             // without a call seek again
        core.onCarlifeHardKey(0)                              // holding seek = pause/play
        assertEquals(listOf(5, 6, 6, 87, 85), peer.keys.toList())
        assertTrue(logs.any { it.contains("wheel keycode=15 -> AA KEYCODE 5 (call RINGING)") })
    }

    @Test
    fun selectorKnobToRotary() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeHardKey(6)                              // SELECTOR_NEXT
        core.onCarlifeHardKey(7)                              // SELECTOR_PREVIOUS
        core.onCarlifeHardKey(0x14)                           // OK: knob press
        assertEquals(listOf(1, -1), peer.rotary.toList())
        assertEquals(listOf(23), peer.keys.toList())
        assertTrue(logs.any { it.contains("knob keycode=6 -> AA rotary 1") })
        assertTrue(AapMessages.KEYCODE_ROTARY_CONTROLLER in AapMessages.KEYCODES_SUPPORTED)
        core.peer = null
        core.onCarlifeHardKey(6)                              // AA not connected: ignored without exceptions
        assertEquals(2, peer.rotary.size)
    }

    @Test
    fun sourceSwitchPlaceholderToAaAndBackThenToNewAaStream() {
        core.onCarlifeStart()
        core.onCodecConfig(cfg)
        core.onFrame(idr, 1)
        assertEquals(AaBridgeCore.Source.AA, core.activeSource)
        // AA ended after setup: the placeholder with the right text, CarLife is left alone
        core.onAaEnded(established = true)
        assertEquals(AaBridgeCore.Source.PLACEHOLDER, core.activeSource)
        assertEquals(AaBridgeCore.TEXT_AA_LOST, link.texts.last())
        // server restarted: a new session with a different config -> new SPS+PPS+IDR
        core.onAaConnecting()
        val sps2 = Golden.hex("00000001 67 4d401f ac2c a5")
        val cfg2 = sps2 + pps
        core.onFrame(idr, 5)                                  // an IDR without a config from the new session: nothing to glue
        assertEquals(1, link.sent.size)
        core.onCodecConfig(cfg2)
        core.onFrame(p1, 6)
        assertEquals(1, link.sent.size)
        core.onFrame(idr, 7)
        assertEquals(2, link.sent.size)
        assertArrayEquals(cfg2 + idr, link.sent[1])
        assertEquals(AaBridgeCore.Source.AA, core.activeSource)
        assertEquals(2, link.hides)
    }

    @Test
    fun refusedConnectionKeepsConnectingText() {
        core.onAaConnecting()
        core.onAaEnded(established = false)
        assertEquals(listOf(AaBridgeCore.TEXT_CONNECTING), link.texts.toList())
        assertEquals(AaBridgeCore.TEXT_CONNECTING, core.currentPlaceholderText)
    }

    @Test
    fun rejectedFrameClosesGateUntilNextIdr() {
        core.onCarlifeStart()
        core.onCodecConfig(cfg)
        core.onFrame(idr, 1)
        link.accept = false
        core.onFrame(p1, 2)                                   // the CarLife queue is full: frame lost
        link.accept = true
        core.onFrame(p1, 3)                                   // no P from now on: waiting for an IDR
        assertEquals(1, link.sent.size)
        core.onFrame(idr, 4)
        assertEquals(2, link.sent.size)
    }

    // --- "Exit" in AA (VIDEO_FOCUS NATIVE) -> CarLife GO_TO_DESKTOP ---
    @Test
    fun exitRequestSendsGoToDesktopThenNativeOnHuPause() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeStart()
        val keyframesBefore = peer.keyframes
        core.onAaNativeFocusRequest()
        assertEquals(1, link.desktops)
        assertEquals("AA gets the NATIVE -> PROJECTED cycle right away (Desay does not send PAUSE/START)", keyframesBefore + 1, peer.keyframes)
        assertEquals("NATIVE goes to AA only when the HU has really left (PAUSE)", 0, peer.natives)
        core.onCarlifePause()
        assertEquals(1, peer.natives)
        assertTrue(logs.any { it.contains("\"Exit\"") })
        core.onCarlifePause()                                 // a repeated PAUSE: the flag is already cleared
        assertEquals(1, peer.natives)
    }

    @Test
    fun huPauseWithoutExitRequestSendsNothingToAa() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeStart()
        core.onCarlifePause()
        assertEquals(0, peer.natives)
        assertEquals(0, link.desktops)
    }

    @Test
    fun exitRequestWithoutCarlifeStartOrLinkIsIgnored() {
        val peer = FakePeer()
        core.peer = peer
        core.onAaNativeFocusRequest()                         // CarLife not START yet
        core.onCarlifePause()
        assertEquals(0, link.desktops)
        assertEquals(0, peer.natives)
        val bare = AaBridgeCore({ _, _ -> }, { now })         // no CarLife link at all
        bare.peer = peer
        bare.onAaNativeFocusRequest()
        bare.onCarlifePause()
        assertEquals(0, peer.natives)
    }

    @Test
    fun exitPendingIsClearedByCloseAndReattach() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeStart()
        core.onAaNativeFocusRequest()
        core.onCarlifeClosed(link)
        core.attach(link)
        core.onCarlifeStart()
        core.onCarlifePause()
        assertEquals(0, peer.natives)
    }

    @Test
    fun returnToCarlifeAfterExitRequestsKeyFrameCycle() {
        val peer = FakePeer()
        core.peer = peer
        core.onCarlifeStart()
        core.onCodecConfig(cfg)
        core.onFrame(idr, 1)
        core.onAaNativeFocusRequest()
        core.onCarlifePause()
        assertEquals(1, peer.natives)
        val before = peer.keyframes
        core.onCarlifeStart()                                 // the HU came back: the NATIVE -> PROJECTED cycle
        assertEquals(before + 1, peer.keyframes)
    }
}

/** Virtual time for the core's audio timers: advance(ms) runs tasks in order, skips cancelled ones. */
class FakeTimers {
    private class T(val at: Long, val task: Runnable) : MicTimerHandle {
        var cancelled = false
        override fun cancel() {
            cancelled = true
        }
    }

    private val list = ArrayList<T>()
    var now = 0L
        private set

    fun schedule(delayMs: Long, task: Runnable): MicTimerHandle = T(now + delayMs, task).also { list.add(it) }

    fun advance(ms: Long) {
        val end = now + ms
        while (true) {
            val t = list.filter { !it.cancelled && it.at <= end }.minByOrNull { it.at } ?: break
            list.remove(t)
            now = t.at
            t.task.run()
        }
        now = end
    }
}

class AaBridgeAudioTest {
    private val link = FakeLink()
    private val logs = CopyOnWriteArrayList<String>()
    private val timers = FakeTimers()
    private val core = AaBridgeCore({ l, _ -> logs.add(l) }, audioSchedule = timers::schedule).also { it.attach(link) }
    private val MEDIA = AapMessages.CH_AUDIO_MEDIA
    private val SPEECH = AapMessages.CH_AUDIO_SPEECH
    private fun pcm(n: Int, v: Int = 1) = ByteArray(n) { (v + it % 5).toByte() }
    private fun hexs(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test
    fun delphiCallPausesMediaAndDropsTail() {
        // h425: the AA music tail on an incoming call clogged USB for ~20 s - pause right away, the tail is not sent
        // until play
        core.peer = FakePeer()
        var call = PhoneCall.IDLE
        core.phoneCallProvider = { call }
        core.onHuStatistic("20082114")
        core.onCarlifeStart()
        core.onMediaStatus(AaMediaStatus(2, "YandexMusic", 10, null, null, null))
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        call = PhoneCall.RINGING
        core.onMediaStatus(AaMediaStatus(3, "YandexMusic", 10, null, null, null))   // the player stopped for the ringtone
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 2)                   // the AA buffer tail
        core.onCarlifeHardKey(0x20)                                                 // the HU went into the call: no second pause
        core.onAudioStop(AapMessages.CH_AUDIO_MEDIA)
        assertEquals(listOf(0x30001, 0x30006, 0x30003), link.audio.map { it.type })
        call = PhoneCall.IDLE
        core.onAudioStart(AapMessages.CH_AUDIO_MEDIA)                               // after the call AA started playing again
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 3)
        assertEquals(listOf(0x30001, 0x30006, 0x30003, 0x30001, 0x30006), link.audio.map { it.type })
    }

    @Test
    fun delphiTelephonyRingingPausesMediaAtOnce() {
        // h425: telephony reports RINGING before the AA player changes status and AudioManager.mode becomes RINGTONE
        core.peer = FakePeer()
        core.onHuStatistic("20082114")
        core.onCarlifeStart()
        core.onMediaStatus(AaMediaStatus(2, "YandexMusic", 10, null, null, null))
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        core.onPhoneCallState(1)                                                    // RINGING, the player status did not change, mode is still NORMAL
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 2)                   // the AA buffer tail
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 3)
        assertEquals(listOf(0x30001, 0x30006, 0x30003), link.audio.map { it.type })
        assertEquals(1, link.mediaDrops)
        assertTrue(logs.any { it.contains("BRIDGE call RINGING (telephony)") })
    }

    @Test
    fun delphiTelephonyIdleReleasesPauseWhenPlayerPlaying() {
        // the call was dropped quickly, the AA player did not stop and there will be no play event: the end of the call
        // clears the pause
        core.peer = FakePeer()
        core.onHuStatistic("20082114")
        core.onCarlifeStart()
        core.onMediaStatus(AaMediaStatus(2, "YandexMusic", 10, null, null, null))
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        core.onPhoneCallState(1)
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 2)
        core.onPhoneCallState(0)                                                    // IDLE, the player was playing all along
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 3)
        assertEquals(listOf(0x30001, 0x30006, 0x30003, 0x30001, 0x30006), link.audio.map { it.type })
        assertTrue(logs.any { it.contains("BRIDGE the call ended, the AA player is playing") })
    }

    @Test
    fun delphiTelephonyIdleKeepsPauseWhenPlayerStopped() {
        core.peer = FakePeer()
        core.onHuStatistic("20082114")
        core.onCarlifeStart()
        core.onMediaStatus(AaMediaStatus(2, "YandexMusic", 10, null, null, null))
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        core.onPhoneCallState(1)
        core.onMediaStatus(AaMediaStatus(3, "YandexMusic", 10, null, null, null))   // the player stopped for the ringtone
        core.onPhoneCallState(0)
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 2)                   // the tail: the player is stopped, the pause holds
        assertEquals(listOf(0x30001, 0x30006, 0x30003), link.audio.map { it.type })
        core.onMediaStatus(AaMediaStatus(2, "YandexMusic", 10, null, null, null))   // the user started it again
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 3)
        assertEquals(listOf(0x30001, 0x30006, 0x30003, 0x30001, 0x30006), link.audio.map { it.type })
    }

    @Test
    fun telephonyRingingDoesNotTouchMediaOnOtherHu() {
        core.peer = FakePeer()
        core.onCarlifeStart()
        core.onMediaStatus(AaMediaStatus(2, "YandexMusic", 10, null, null, null))
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        core.onPhoneCallState(1)
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 2)
        core.onPhoneCallState(0)
        assertEquals(listOf(0x30001, 0x30006, 0x30006), link.audio.map { it.type })
        assertEquals(0, link.mediaDrops)
    }

    @Test
    fun callDoesNotTouchMediaOnOtherHu() {
        core.peer = FakePeer()
        core.phoneCallProvider = { PhoneCall.RINGING }
        core.onCarlifeStart()
        core.onMediaStatus(AaMediaStatus(2, "YandexMusic", 10, null, null, null))
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        core.onMediaStatus(AaMediaStatus(3, "YandexMusic", 10, null, null, null))
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 2)
        assertEquals(listOf(0x30001, 0x30006, 0x30006), link.audio.map { it.type })
    }

    @Test
    fun mediaInitThenDataOnMediaChannelWithExactCodesAndBodies() {
        core.onCarlifeStart()
        val d = pcm(3840)
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, d, 1)
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, d, 2)
        assertEquals(3, link.audio.size)
        val init = link.audio[0]
        assertEquals(3, init.chan)
        assertEquals(0x00030001, init.type)
        assertEquals("0880f70210021810", hexs(init.payload))           // CarlifeMusicInit{48000, 2, 16}
        assertEquals(3, link.audio[1].chan)
        assertEquals(0x00030006, link.audio[1].type)
        assertArrayEquals(d, link.audio[1].payload)
        assertEquals(0x00030006, link.audio[2].type)                   // the second packet without a repeated INIT
    }

    @Test
    fun mediaChunkSettingSplitsMusicIntoFixedPackets() {
        core.mediaChunkProvider = { MediaChunk.B2048 }
        core.onCarlifeStart()
        val d = pcm(8192)
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, d, 1)
        assertEquals(0x00030001, link.audio[0].type)
        val data = link.audio.drop(1)
        assertEquals(List(4) { 0x00030006 }, data.map { it.type })
        assertEquals(List(4) { 2048 }, data.map { it.payload.size })
        assertArrayEquals(d, data.flatMap { it.payload.toList() }.toByteArray())
        assertEquals(1, logs.count { it.contains("packets of 2048 B") })
    }

    @Test
    fun mediaChunkAutoKeepsAaPacketWhole() {
        core.mediaChunkProvider = { MediaChunk.AUTO }
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(8192), 1)
        assertEquals(listOf(0x00030001, 0x00030006), link.audio.map { it.type })
        assertEquals(8192, link.audio[1].payload.size)
        assertEquals(0, logs.count { it.contains("packets of") })
    }

    @Test
    fun speechGoesToTtsChannel() {
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_SPEECH, pcm(640), 1)
        assertEquals(listOf(4 to 0x00040001, 4 to 0x00040003), link.audio.map { it.chan to it.type })
        assertEquals("08807d10011810", hexs(link.audio[0].payload))     // CarlifeTTSInit{16000, 1, 16}
    }

    @Test
    fun bigChunkIsSplitAtTenKib() {
        core.onCarlifeStart()
        val d = pcm(25000)
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, d, 1)
        val data = link.audio.filter { it.type == 0x00030006 }
        assertEquals(listOf(10240, 10240, 4520), data.map { it.payload.size })
        assertArrayEquals(d, data.fold(ByteArray(0)) { a, c -> a + c.payload })
    }

    @Test
    fun mediaAndGuidanceSwitchEachInitOnceAndStopIndependently() {
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        core.onAudioData(AapMessages.CH_AUDIO_SPEECH, pcm(100), 2)       // a prompt over music
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 3)
        core.onAudioData(AapMessages.CH_AUDIO_SPEECH, pcm(100), 4)
        core.onAudioStop(AapMessages.CH_AUDIO_SPEECH)                    // the prompt ended
        timers.advance(1500)                                             // TTS_STOP goes out with a 1500 ms delay
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 5)        // music continues without a new INIT
        assertEquals(
            listOf(
                3 to 0x30001, 3 to 0x30006, 4 to 0x40001, 4 to 0x40003, 3 to 0x30006, 4 to 0x40003,
                4 to 0x40002, 3 to 0x30006,
            ),
            link.audio.map { it.chan to it.type }
        )
        assertEquals(0, link.audio[6].payload.size)                      // STOP without a body
        // the next prompt: a new INIT
        core.onAudioData(AapMessages.CH_AUDIO_SPEECH, pcm(100), 6)
        assertEquals(listOf(4 to 0x40001, 4 to 0x40003), link.audio.takeLast(2).map { it.chan to it.type })
    }

    @Test
    fun mediaStopSendsPauseOnlyIfStreamWasInitedAndNextDataReinits() {
        core.onCarlifeStart()
        core.onAudioStop(AapMessages.CH_AUDIO_MEDIA)                     // nothing was playing: nothing is sent
        assertEquals(0, link.audio.size)
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        core.onAudioStop(AapMessages.CH_AUDIO_MEDIA)                     // PAUSE 0x30003, not STOP
        core.onAudioStop(AapMessages.CH_AUDIO_MEDIA)                     // a repeated PAUSE is not duplicated
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 2)
        assertEquals(listOf(0x30001, 0x30006, 0x30003, 0x30001, 0x30006), link.audio.map { it.type })
        assertEquals(listOf(3 to 1, 3 to 0, 3 to 1), link.modules.toList())   // MUSIC=1 on INIT, 0 on PAUSE
    }

    @Test
    fun aaSessionEndStopsOpenStreams() {
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        core.onAudioData(AapMessages.CH_AUDIO_SPEECH, pcm(100), 2)
        core.onAaEnded(established = true)
        assertEquals(setOf(3 to 0x30002, 4 to 0x40002), link.audio.takeLast(2).map { it.chan to it.type }.toSet())
    }

    @Test
    fun videoPauseAndResumeKeepMusicWithoutAnotherInit() {
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        core.onCarlifePause()
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 2)
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 3)
        assertEquals(listOf(0x30001, 0x30006, 0x30006, 0x30006), link.audio.map { it.type })
        assertEquals(listOf(3 to 1), link.modules.toList())
    }

    @Test
    fun videoResumeKeepsPendingTtsStopUntilItsOwnDeadline() {
        // h482: the prompt ended on the HU screen, START came before 1500 ms - TTS_STOP was lost, music was muted. The
        // resumed picture must neither lose the STOP nor cut the end of the prompt.
        core.onCarlifeStart()
        core.onCarlifePause()
        core.onAudioData(AapMessages.CH_AUDIO_SPEECH, pcm(100), 1)
        core.onAudioStop(AapMessages.CH_AUDIO_SPEECH)
        timers.advance(800)
        core.onCarlifeStart()
        assertEquals(0, link.audio.count { it.type == 0x40002 })
        timers.advance(1500)
        assertEquals(1, link.audio.count { it.type == 0x40002 })
    }

    @Test
    fun carlifeStartWithoutPauseKeepsAudio() {
        // Desay G6S: START on every NAVI/MEDIA press without PAUSE - a repeated INIT broke the audio
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 2)
        assertEquals(listOf(0x30001, 0x30006, 0x30006), link.audio.map { it.type })
        assertEquals(listOf(3 to 1), link.modules.toList())
    }

    @Test
    fun startAfterReattachResetsInit() {
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        val link2 = FakeLink()
        core.attach(link2)
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 2)
        assertEquals(listOf(0x30001, 0x30006), link2.audio.map { it.type })
    }

    @Test
    fun systemChannelAndNotStartedAreDropped() {
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)          // CarLife not START yet
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_SYSTEM, pcm(100), 2)
        assertEquals(0, link.audio.size)
        assertEquals(2L, core.audioDropped)
    }

    @Test
    fun bluetoothModeAndUiSwitchStopUsbAudio() {
        assertTrue(core.audioViaUsb)
        core.onHuFeatureConfig(0)
        assertTrue(core.audioViaUsb)
        core.onHuFeatureConfig(1)
        assertFalse(core.audioViaUsb)
        assertTrue(logs.any { it.contains("AUDIO_TRANSMISSION_MODE=1") && it.contains("Bluetooth") })
        core.onCarlifeStart()
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        assertEquals(0, link.audio.size)
        val c2 = AaBridgeCore({ _, _ -> }).also { it.attach(FakeLink()) }
        c2.usbAudioEnabled = false
        assertFalse(c2.audioViaUsb)
    }

    @Test
    fun rejectedInitIsRetriedOnNextPacket() {
        core.onCarlifeStart()
        link.accept = false
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 1)
        link.accept = true
        core.onAudioData(AapMessages.CH_AUDIO_MEDIA, pcm(100), 2)
        assertEquals(listOf(0x30001, 0x30006), link.audio.map { it.type })
    }

    // ---------------------------------------------------------------- NAVI, TTS debounce, MEDIA queue, voice
    @Test
    fun naviStatusGoesBeforeFirstTtsInitOnlyOncePerSession() {
        core.onCarlifeStart()
        core.onAudioData(SPEECH, pcm(640), 1)
        core.onAudioData(SPEECH, pcm(640), 2)
        assertEquals(listOf("M2=1", "A4:0x40001", "A4:0x40003", "A4:0x40003"), link.events.toList())
        core.onAudioStop(SPEECH)
        timers.advance(1500)
        core.onAudioData(SPEECH, pcm(640), 3)                            // a new INIT, but NAVI is already held
        assertEquals(1, link.modules.count { it == 2 to 1 })
    }

    @Test
    fun naviResetByStopAllAndByCarlifeStart() {
        core.onCarlifeStart()
        core.onAudioData(SPEECH, pcm(640), 1)
        core.onAaEnded(established = true)
        assertEquals(listOf("M2=1", "A4:0x40001", "A4:0x40003", "A4:0x40002", "M2=0"), link.events.toList())
        core.onCarlifeStart()
        core.onAudioData(SPEECH, pcm(640), 2)
        assertEquals(2, link.modules.count { it == 2 to 1 })             // flag reset: NAVI=1 again in the new session
        core.onCarlifeClosed(link)
        assertEquals(1, link.modules.count { it == 2 to 0 })             // closing the session does not send NAVI=0 (USB is dead)
    }

    @Test
    fun vwCns3TtsGetsSilencePrerollAfterInitOnlyOnRealInit() {
        core.onHuInfo("Volkswagen", "CNS3")
        core.onHuStatistic("20082122")                                   // h222: hiss at the start of a prompt
        core.onCarlifeStart()
        val speech = pcm(2048, 7)
        core.onAudioStart(SPEECH)
        core.onAudioData(SPEECH, speech, 1)
        val tts = link.audio.filter { it.chan == 4 }
        assertEquals(0x40001, tts[0].type)
        val pre = tts.drop(1).dropLast(1)
        assertEquals(listOf(4096, 4096, 4096, 512), pre.map { it.payload.size })  // 400 ms of 16 kHz mono = 12800 B in Baidu chunks
        assertTrue(pre.all { p -> p.type == 0x40003 && p.payload.all { it == 0.toByte() } })
        assertArrayEquals(speech, tts.last().payload)                    // speech after the silence, unchanged
        // STOP cancelled by a new START: INIT is not repeated, nor is the pre-roll
        core.onAudioStop(SPEECH)
        timers.advance(1000)
        core.onAudioStart(SPEECH)
        core.onAudioData(SPEECH, speech, 2)
        assertEquals(tts.size + 1, link.audio.count { it.chan == 4 })
        // after a real TTS_STOP the next INIT comes with a pre-roll again
        core.onAudioStop(SPEECH)
        timers.advance(1500)
        val before = link.audio.size
        core.onAudioData(SPEECH, speech, 3)
        assertEquals(listOf(0x40001) + List(5) { 0x40003 }, link.audio.drop(before).map { it.type })
    }

    @Test
    fun ttsWithoutVwFlagHasNoPreroll() {
        core.onHuInfo("", "")
        core.onHuStatistic("20622116")                                   // Desay: a different HU
        core.onCarlifeStart()
        core.onAudioData(SPEECH, pcm(640), 1)
        assertEquals(listOf(0x40001, 0x40003), link.audio.map { it.type })
    }

    @Test
    fun ttsPrerollSettingSendsZerosOnAnyHuAndAutoSkipsNonVw() {
        core.ttsPrerollProvider = { TtsPreroll.MS100 }
        core.onHuStatistic("20622116")                                   // not VW
        core.onCarlifeStart()
        core.onAudioData(SPEECH, pcm(640), 1)
        val tts = link.audio.filter { it.chan == 4 }
        assertEquals(listOf(0x40001, 0x40003, 0x40003), tts.map { it.type })
        assertEquals(3200, tts[1].payload.size)                          // 100 ms of 16 kHz mono, in one chunk (< 4096)
        assertTrue(tts[1].payload.all { it == 0.toByte() })
        assertEquals(1, logs.count { it.contains("pre-roll 100 ms of silence (3200 B)") })
        // Auto on non-VW: no pre-roll
        val link2 = FakeLink()
        val c2 = AaBridgeCore({ _, _ -> }, audioSchedule = timers::schedule).also { it.attach(link2) }
        c2.ttsPrerollProvider = { TtsPreroll.AUTO }
        c2.onCarlifeStart()
        c2.onAudioData(SPEECH, pcm(640), 1)
        assertEquals(listOf(0x40001, 0x40003), link2.audio.map { it.type })
    }

    @Test
    fun ttsPrerollOffSkipsPrerollOnVw() {
        core.ttsPrerollProvider = { TtsPreroll.MS0 }
        core.onHuStatistic("20082122")
        core.onCarlifeStart()
        core.onAudioData(SPEECH, pcm(640), 1)
        assertEquals(listOf(0x40001, 0x40003), link.audio.map { it.type })
    }

    @Test
    fun voiceChunkAutoOnDelphiSplitsVrSpeechIntoKib() {
        core.onHuStatistic("20082114")
        core.micModeProvider = { MicMode.CAR }
        core.onCarlifeStart()
        core.onVoiceSession(1)
        val s = pcm(2048, 3)
        core.onAudioData(SPEECH, s, 1)
        val data = link.audio.filter { it.type == 0x50003 }
        assertEquals(listOf(1024, 1024), data.map { it.payload.size })
        assertArrayEquals(s, data.flatMap { it.payload.toList() }.toByteArray())
        assertEquals(1, logs.count { it.contains("BRIDGE voice: packets of 1024 B (auto for the HU)") })
    }

    @Test
    fun voiceChunkSettingSplitsTtsOnNonDelphi() {
        core.voiceChunkProvider = { VoiceChunk.B512 }
        core.onCarlifeStart()
        val s = pcm(2048, 4)
        core.onAudioData(SPEECH, s, 1)
        assertEquals(0x40001, link.audio[0].type)
        val data = link.audio.drop(1)
        assertEquals(List(4) { 0x40003 }, data.map { it.type })
        assertEquals(List(4) { 512 }, data.map { it.payload.size })
        assertArrayEquals(s, data.flatMap { it.payload.toList() }.toByteArray())
        assertEquals(1, logs.count { it.contains("BRIDGE voice: packets of 512 B (setting)") })
    }

    @Test
    fun voiceChunkAutoOnOtherHuKeepsAaPacketWhole() {
        core.onCarlifeStart()
        core.onAudioData(SPEECH, pcm(2048), 1)
        assertEquals(listOf(0x40001, 0x40003), link.audio.map { it.type })
        assertEquals(2048, link.audio[1].payload.size)
        assertEquals(0, logs.count { it.contains("BRIDGE voice") })
    }

    @Test
    fun voiceChunkSizesPrerollZerosWhenSet() {
        core.voiceChunkProvider = { VoiceChunk.B1024 }
        core.onHuStatistic("20082122")                                   // VW CNS3, Auto pre-roll 400 ms = 12800 B
        core.onCarlifeStart()
        core.onAudioData(SPEECH, pcm(640), 1)
        val pre = link.audio.filter { it.chan == 4 }.drop(1).dropLast(1)
        assertEquals(List(12) { 1024 } + 512, pre.map { it.payload.size })
    }

    @Test
    fun ttsStartStopStartWithinOneSecondGivesOneInitAndNoStopBetween() {
        core.onCarlifeStart()
        core.onAudioStart(SPEECH)
        core.onAudioData(SPEECH, pcm(640), 1)
        core.onAudioStop(SPEECH)
        timers.advance(1000)
        core.onAudioStart(SPEECH)                                        // SPEECH START cancels the delayed STOP
        core.onAudioData(SPEECH, pcm(640), 2)
        timers.advance(5000)
        assertEquals(listOf(0x40001, 0x40003, 0x40003), link.audio.map { it.type })
        // ch4 data also cancels the timer
        core.onAudioStop(SPEECH)
        timers.advance(1400)
        core.onAudioData(SPEECH, pcm(640), 3)
        timers.advance(5000)
        assertEquals(0, link.audio.count { it.type == 0x40002 })
        // and the real STOP comes exactly 1500 ms later
        core.onAudioStop(SPEECH)
        timers.advance(1499)
        assertEquals(0, link.audio.count { it.type == 0x40002 })
        timers.advance(1)
        assertEquals(1, link.audio.count { it.type == 0x40002 })
    }

    @Test
    fun stopAllAudioSendsTtsStopImmediatelyAndCancelsTimer() {
        core.onCarlifeStart()
        core.onAudioData(SPEECH, pcm(640), 1)
        core.onAudioStop(SPEECH)
        core.onAaEnded(established = true)
        assertEquals(1, link.audio.count { it.type == 0x40002 })
        timers.advance(5000)
        assertEquals(1, link.audio.count { it.type == 0x40002 })         // timer cancelled: no second STOP
    }

    @Test
    fun mediaStopDuringTtsWaitsForTtsStopPlus300() {
        core.onCarlifeStart()
        core.onAudioData(MEDIA, pcm(100), 1)
        core.onAudioData(SPEECH, pcm(100), 2)
        core.onAudioStop(MEDIA)                                          // PAUSE is deferred
        assertEquals(0, link.audio.count { it.type == 0x30003 })
        core.onAudioStop(SPEECH)
        timers.advance(1500)                                             // the actual TTS_STOP
        assertEquals(1, link.audio.count { it.type == 0x40002 })
        timers.advance(299)
        assertEquals(0, link.audio.count { it.type == 0x30003 })
        timers.advance(1)
        assertEquals(
            listOf("A3:0x30001", "M3=1", "A3:0x30006", "M2=1", "A4:0x40001", "A4:0x40003", "A4:0x40002", "A3:0x30003", "M3=0"),
            link.events.toList()
        )
    }

    @Test
    fun mediaDataIsDroppedWhileTtsBusyAndMediaNotInitedThenReinitsAfterRelease() {
        core.onCarlifeStart()
        core.onAudioData(MEDIA, pcm(100), 1)
        core.onAudioStop(MEDIA)                                          // PAUSE right away: TTS is not running
        core.onAudioData(SPEECH, pcm(100), 2)
        for (i in 0 until 1001) core.onAudioData(MEDIA, pcm(100), 10L + i)   // MEDIA not initialized, TTS busy
        assertEquals(listOf(0x30001, 0x30006, 0x30003, 0x40001, 0x40003), link.audio.map { it.type })
        assertEquals(3, logs.count { it.contains("MEDIA data dropped") })   // #1, #500, #1000
        core.onAudioStop(SPEECH)
        timers.advance(1500 + 299)
        core.onAudioData(MEDIA, pcm(100), 3)                             // still within the +300 window
        assertEquals(1, link.audio.count { it.type == 0x30001 })         // no repeated INIT yet
        timers.advance(1)
        core.onAudioData(MEDIA, pcm(100), 4)
        assertEquals(listOf(0x40002, 0x30001, 0x30006), link.audio.takeLast(3).map { it.type })
    }

    @Test
    fun mediaDataKeepsFlowingWhenInitedAndTtsPlays() {
        core.onCarlifeStart()
        core.onAudioData(MEDIA, pcm(100), 1)
        core.onAudioData(SPEECH, pcm(100), 2)
        core.onAudioData(MEDIA, pcm(100), 3)                             // the HU ducks by itself
        assertEquals(listOf(0x30001, 0x30006, 0x40001, 0x40003, 0x30006), link.audio.map { it.type })
    }

    @Test
    fun vwCns2DelphiRoutesAssistantSpeechToVrDuringVoiceSession() {
        core.onHuStatistic("20082114")                                   // h425: the assistant reply on TTS is not heard
        core.micModeProvider = { MicMode.CAR }
        core.onCarlifeStart()
        core.onVoiceSession(1)
        val s = pcm(2048, 3)
        core.onAudioStart(SPEECH)
        core.onAudioData(SPEECH, s, 1)
        core.onAudioData(SPEECH, s, 2)
        core.onAudioStop(SPEECH)
        val vr = link.audio.filter { it.chan == 5 }
        assertEquals(listOf(0x50002, 0x50003, 0x50003, 0x50003, 0x50003, 0x50004), vr.map { it.type })
        assertEquals("08807d10011810", hexs(vr[0].payload))             // {16000, 1, 16}
        assertArrayEquals(s.copyOfRange(0, 1024), vr[1].payload)        // Auto on Delphi: 1024 B packets
        assertArrayEquals(s.copyOfRange(1024, 2048), vr[2].payload)
        assertTrue(link.audio.none { it.chan == 4 })
        assertTrue("VR=0 not before the voice session ends", "M4=0" !in link.events)
        core.onVoiceSession(2)
        timers.advance(1000)
        assertTrue("after voice and VR STOP - VR=0 again (volume)", "M4=0" in link.events)
    }

    @Test
    fun vwCns2DelphiDelaysFirstTtsInitAfterNaviAndKeepsSpeech() {
        val l = FakeLink()
        val c = AaBridgeCore({ m, _ -> logs.add(m) }, clockMs = { timers.now }, audioSchedule = timers::schedule).also { it.attach(l) }
        c.ttsPrerollProvider = { TtsPreroll.MS0 }
        c.onHuStatistic("20082114")                                      // h425: the first prompt of the session is silent
        c.onCarlifeStart()
        val a = pcm(2048, 1)
        val b = pcm(2048, 2)
        c.onAudioStart(SPEECH)
        c.onAudioData(SPEECH, a, 1)
        timers.advance(100)
        c.onAudioData(SPEECH, b, 2)
        assertTrue(l.audio.none { it.chan == 4 })                          // NAVI=1 went out, no INIT yet: speech is buffered
        assertTrue("M2=1" in l.events)
        timers.advance(200)
        val tts = l.audio.filter { it.chan == 4 }
        assertEquals(0x40001, tts[0].type)
        assertArrayEquals(a + b, tts.drop(1).flatMap { it.payload.toList() }.toByteArray())
        // the next phrase: NAVI=1 has been held for a long time - no delay
        c.onAudioStop(SPEECH)
        timers.advance(1500)
        val before = l.audio.size
        c.onAudioData(SPEECH, a, 3)
        assertEquals(0x40001, l.audio[before].type)
    }

    @Test
    fun vwCns2DelphiShortPhraseStoppedWhileWaitingForInitStillPlays() {
        val l = FakeLink()
        val c = AaBridgeCore({ m, _ -> logs.add(m) }, clockMs = { timers.now }, audioSchedule = timers::schedule).also { it.attach(l) }
        c.ttsPrerollProvider = { TtsPreroll.MS0 }
        c.onHuStatistic("20082114")
        c.onCarlifeStart()
        c.onAudioStart(SPEECH)
        c.onAudioData(SPEECH, pcm(2048), 1)
        c.onAudioStop(SPEECH)
        timers.advance(300)
        assertEquals(listOf(0x40001, 0x40003, 0x40003), l.audio.filter { it.chan == 4 }.map { it.type })  // Auto on Delphi: 1024 B each
        timers.advance(1500)
        assertEquals(0x40002, l.audio.last { it.chan == 4 }.type)        // STOP after the flush, with the usual delay
    }

    @Test
    fun speechInVoiceSessionStaysOnTtsWithoutDelphiOrWithPhoneMic() {
        core.onCarlifeStart()
        core.onVoiceSession(1)
        core.onAudioData(SPEECH, pcm(2048), 1)
        assertTrue(link.audio.none { it.chan == 5 })
        assertEquals(0x40001, link.audio.first { it.chan == 4 }.type)

        val l2 = FakeLink()
        val c2 = AaBridgeCore({ l, _ -> logs.add(l) }, audioSchedule = timers::schedule).also { it.attach(l2) }
        c2.onHuStatistic("20082114")
        c2.micModeProvider = { MicMode.PHONE }
        c2.onCarlifeStart()
        c2.onVoiceSession(1)
        c2.onAudioData(SPEECH, pcm(2048), 1)
        assertTrue(l2.audio.none { it.chan == 5 })
    }

    @Test
    fun voiceKeyDoubleFromHuIsDebounced() {
        var now = 1_000L
        val c = AaBridgeCore({ l, _ -> logs.add(l) }, clockMs = { now })
        val peer = FakePeer()
        c.peer = peer
        c.onCarlifeHardKey(0x21)                                         // h425: Delphi sends VR_START twice within 1-2 ms
        now += 2
        c.onCarlifeHardKey(0x21)
        assertEquals(listOf(AaBridgeCore.KEYCODE_SEARCH), peer.keys.toList())
        now += 600
        c.onCarlifeHardKey(0x21)
        assertEquals(listOf(AaBridgeCore.KEYCODE_SEARCH, AaBridgeCore.KEYCODE_SEARCH), peer.keys.toList())
    }

    @Test
    fun voiceStartPausesMediaStopsForwardingAndBurstExitsOnce() {
        core.onCarlifeStart()
        core.onAudioData(MEDIA, pcm(100), 1)
        core.onVoiceSession(1)
        assertEquals(listOf("A3:0x30001", "M3=1", "A3:0x30006", "A3:0x30003", "M3=0"), link.events.toList())
        core.onAudioData(MEDIA, pcm(100), 2)                             // voice is on: MEDIA_DATA is not forwarded
        assertEquals(3, link.audio.size)
        // a burst 2/2/1/2/2: one exit, 500 ms after the last 2
        core.onVoiceSession(2)
        timers.advance(200)
        core.onVoiceSession(2)
        timers.advance(200)
        core.onVoiceSession(1)                                           // exit cancelled
        timers.advance(1000)
        core.onAudioData(MEDIA, pcm(100), 3)
        assertEquals(3, link.audio.size)                                 // voice is still on
        core.onVoiceSession(2)
        timers.advance(100)
        core.onVoiceSession(2)
        timers.advance(399)
        core.onAudioData(MEDIA, pcm(100), 4)
        assertEquals(3, link.audio.size)
        timers.advance(1)
        assertEquals(1, logs.count { it.contains("voice session: exit, ") })
        core.onAudioData(MEDIA, pcm(100), 5)                             // after the exit: INIT on the first data
        assertEquals(listOf(0x30001, 0x30006, 0x30003, 0x30001, 0x30006), link.audio.map { it.type })
        timers.advance(5000)
        assertEquals(1, logs.count { it.contains("voice session: exit, ") })
    }

    @Test
    fun voicePauseWaitsForTtsSerialization() {
        core.onCarlifeStart()
        core.onAudioData(MEDIA, pcm(100), 1)
        core.onAudioData(SPEECH, pcm(100), 2)
        core.onVoiceSession(1)
        assertEquals(0, link.audio.count { it.type == 0x30003 })
        core.onAudioStop(SPEECH)
        timers.advance(1799)
        assertEquals(0, link.audio.count { it.type == 0x30003 })
        timers.advance(1)
        assertEquals(1, link.audio.count { it.type == 0x30003 })
    }

    @Test
    fun ttsFirstPacketsLogPeakAndRms() {
        core.onCarlifeStart()
        val pcm = ByteArray(8)                                           // samples 0, 1000, -2000, 0
        pcm[2] = (1000 and 0xFF).toByte(); pcm[3] = (1000 shr 8).toByte()
        pcm[4] = ((-2000) and 0xFF).toByte(); pcm[5] = ((-2000) shr 8).toByte()
        for (i in 1..5) core.onAudioData(SPEECH, pcm, i.toLong())
        val diag = logs.filter { it.contains("BRIDGE TTS packet") }
        assertEquals(3, diag.size)
        assertTrue(diag[0].contains("peak=2000") && diag[0].contains("rms=1118"))
        core.onAudioData(SPEECH, ByteArray(8), 6L)
        assertEquals(3, logs.count { it.contains("BRIDGE TTS packet") })
        // a new TTS session: three packets again, zeros marked
        core.onAudioStop(SPEECH)
        timers.advance(1500)
        for (i in 1..4) core.onAudioData(SPEECH, ByteArray(8), i.toLong())
        val diag2 = logs.filter { it.contains("BRIDGE TTS packet") }.drop(3)
        assertEquals(3, diag2.size)
        assertTrue(diag2.all { it.contains("peak=0") && it.contains("ALL ZEROS") })
    }

    @Test
    fun mediaInitedFlagFollowsInitAndPause() {
        core.onCarlifeStart()
        assertFalse(core.isMediaInited)
        core.onAudioData(MEDIA, pcm(100), 1)
        assertTrue(core.isMediaInited)
        core.onAudioStop(MEDIA)
        assertFalse(core.isMediaInited)
    }

    @Test
    fun flagsOffRestoreImmediateBehaviour() {
        try {
            AaBridgeCore.TTS_DEBOUNCE_ENABLED = false
            AaBridgeCore.NAVI_STATUS_ENABLED = false
            AaBridgeCore.MODULE_MUSIC_ENABLED = false
            AaBridgeCore.MEDIA_PAUSE_ENABLED = false
            AaBridgeCore.VOICE_SESSION_ENABLED = false
            core.onCarlifeStart()
            core.onAudioData(MEDIA, pcm(100), 1)
            core.onAudioData(SPEECH, pcm(100), 2)
            core.onAudioStop(MEDIA)                                      // no queue and no PAUSE: MEDIA_STOP at once
            core.onAudioStop(SPEECH)                                     // no debounce: TTS_STOP at once
            core.onVoiceSession(1)
            assertEquals(listOf(0x30001, 0x30006, 0x40001, 0x40003, 0x30002, 0x40002), link.audio.map { it.type })
            assertEquals(0, link.modules.size)
        } finally {
            AaBridgeCore.TTS_DEBOUNCE_ENABLED = true
            AaBridgeCore.NAVI_STATUS_ENABLED = true
            AaBridgeCore.MODULE_MUSIC_ENABLED = true
            AaBridgeCore.MEDIA_PAUSE_ENABLED = true
            AaBridgeCore.VOICE_SESSION_ENABLED = true
        }
    }
}

/** The bridge's AA session against a scripted phone over loopback: video -> CarLife link, CarLife touches -> phone. */
class AaBridgeIntegrationTest {
    @Test
    fun aaVideoReachesCarlifeAndCarlifeTouchReachesPhoneThenPlaceholderOnEnd() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val link = FakeLink()
        val logs = CopyOnWriteArrayList<String>()
        val core = AaBridgeCore({ l, _ -> logs.add(l) }).also { it.attach(link) }
        core.onCarlifeStart()
        val sessionRef = AtomicReference<AapSession>()
        val sessionCreated = CountDownLatch(1)
        val creds = AapCerts.load(TestAssets.opener, "jvc")
        val connector = AaConnector(
            core, creds, { l, _ -> logs.add(l) },
            options = { AapOptions(port = server.localPort, preVideoTimeoutMs = 10_000) },
            retryMs = 200,
            sessionFactory = { sink, o, lg, end ->
                AapSession(creds, sink, o, lg, onEnd = end).also {
                    if (sessionRef.compareAndSet(null, it)) sessionCreated.countDown()
                }
            },
        )
        connector.start()
        val sock = server.accept()
        assertTrue(sessionCreated.await(5, TimeUnit.SECONDS))
        val phone = FakePhone(sock, "jvc", false, "hu_bye", externalTouch = true)
        phone.session = sessionRef.get()
        phone.start()
        // wait until the video reaches the CarLife link
        val t0 = System.currentTimeMillis()
        while (link.sent.size < 2 && System.currentTimeMillis() - t0 < 20_000) Thread.sleep(20)
        assertEquals("the video did not arrive: " + logs.joinToString("\n"), 2, link.sent.size)
        assertArrayEquals(FakePhone.SPS_PPS + FakePhone.IDR, link.sent[0])           // SPS+PPS+IDR joined
        assertEquals(listOf(7, 8, 5), AnnexB.nalTypes(link.sent[0]))
        assertArrayEquals(FakePhone.SMALL, link.sent[1])
        assertEquals(1, link.hides)
        // HU touches -> AA phone
        core.onCarlifeTouch(0, 40, 675)
        core.onCarlifeTouch(1, 40, 675)
        // after two touches the phone ends the session itself (requestStop -> ByeBye)
        phone.join(20_000)
        assertEquals(null, phone.error)
        assertEquals(listOf(Triple(0, 40, 675), Triple(1, 40, 675)), phone.touches.toList())
        assertTrue(phone.touchTs.all { it > 0 })
        // AA ended: a placeholder with text, USB (link) is not closed
        val t1 = System.currentTimeMillis()
        while (link.texts.last() != AaBridgeCore.TEXT_AA_LOST && System.currentTimeMillis() - t1 < 10_000) Thread.sleep(20)
        assertEquals(AaBridgeCore.TEXT_AA_LOST, link.texts.last())
        // the server is gone: connection refused, the connector keeps retrying
        server.close()
        val a0 = connector.attempts
        val t2 = System.currentTimeMillis()
        while (connector.attempts < a0 + 3 && System.currentTimeMillis() - t2 < 10_000) Thread.sleep(20)
        assertTrue("no connection retries: ${connector.attempts} (was $a0)", connector.attempts >= a0 + 3)
        assertEquals("the text stays after refusals", AaBridgeCore.TEXT_AA_LOST, link.texts.last())
        val stopped = CountDownLatch(1)
        connector.stop { stopped.countDown() }
        assertTrue("the connector did not stop", stopped.await(10, TimeUnit.SECONDS))
        assertFalse(logs.isEmpty())
    }

    @Test
    fun refusedConnectionRetriesAndShowsStartServerText() {
        val port = ServerSocket(0).use { it.localPort }        // the port is free: connection refused
        val link = FakeLink()
        val logs = CopyOnWriteArrayList<String>()
        val core = AaBridgeCore({ l, _ -> logs.add(l) }).also { it.attach(link) }
        val creds = AapCerts.load(TestAssets.opener, "jvc")
        // own counter: the shared AaState.serverFailures remembers "the server worked" from neighboring tests
        val connector = AaConnector(core, creds, { l, _ -> logs.add(l) }, options = { AapOptions(port = port) }, retryMs = 100, failures = ServerFailures())
        connector.start()
        val t0 = System.currentTimeMillis()
        while (connector.attempts < 4 && System.currentTimeMillis() - t0 < 10_000) Thread.sleep(20)
        assertTrue(connector.attempts >= 4)
        // the server has not worked in this process yet: ask to turn it on right after the first refusal
        assertEquals(listOf(AaBridgeCore.TEXT_CONNECTING, AaBridgeCore.TEXT_START_SERVER), link.texts.toList())
        assertEquals(AaBridgeCore.Source.PLACEHOLDER, core.activeSource)
        assertEquals("one log entry about the server being unavailable", 1, logs.count { it.contains("BRIDGE the Android Auto head unit server is unavailable") })
        val stopped = CountDownLatch(1)
        connector.stop { stopped.countDown() }
        assertTrue(stopped.await(10, TimeUnit.SECONDS))
    }

    @Test
    fun fullAudioSinksAreAnnouncedAndPcmReachesCarlifeChannels() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val link = FakeLink()
        val logs = CopyOnWriteArrayList<String>()
        val core = AaBridgeCore({ l, _ -> logs.add(l) }).also { it.attach(link) }
        core.onCarlifeStart()
        val sessionRef = AtomicReference<AapSession>()
        val created = CountDownLatch(1)
        val creds = AapCerts.load(TestAssets.opener, "jvc")
        val connector = AaConnector(
            core, creds, { l, _ -> logs.add(l) },
            options = { AapOptions(port = server.localPort, sdProvider = { AapSdOptions(fullAudio = core.audioViaUsb) }) },
            retryMs = 200,
            sessionFactory = { sink, o, lg, end ->
                AapSession(creds, sink, o, lg, onEnd = end).also { if (sessionRef.compareAndSet(null, it)) created.countDown() }
            },
        )
        connector.start()
        val sock = server.accept()
        assertTrue(created.await(5, TimeUnit.SECONDS))
        val phone = FakePhone(sock, "jvc", false, "hu_bye", externalTouch = true, fullAudio = true)
        phone.session = sessionRef.get()
        phone.start()
        val t0 = System.currentTimeMillis()
        while (link.audio.size < 4 && System.currentTimeMillis() - t0 < 20_000) Thread.sleep(20)
        // the phone waits for two touches, then ends the session itself
        core.onCarlifeTouch(0, 1, 1)
        core.onCarlifeTouch(1, 1, 1)
        phone.join(20_000)
        assertEquals("phone error (SDR with audio / ack): ${phone.error}\n" + logs.joinToString("\n"), null, phone.error)
        // the same order as on the phone: MEDIA init+data, SPEECH init+data, MEDIA stop (-> CarLife PAUSE, TTS is
        // playing: the pause waits); SYSTEM (ch5) is not forwarded
        val seq = link.audio.map { it.chan to it.type }
        assertEquals(listOf(3 to 0x30001, 3 to 0x30006, 4 to 0x40001, 4 to 0x40003), seq.take(4))
        val t1 = System.currentTimeMillis()
        while (link.audio.size < 6 && System.currentTimeMillis() - t1 < 10_000) Thread.sleep(20)     // end of AA: stopAllAudio -> MEDIA_STOP + TTS_STOP
        assertEquals(setOf(3 to 0x30002, 4 to 0x40002), link.audio.drop(4).take(2).map { it.chan to it.type }.toSet())
        assertEquals(3840, link.audio[1].payload.size)
        assertEquals(640, link.audio[3].payload.size)
        assertEquals("0880f70210021810", link.audio[0].payload.joinToString("") { "%02x".format(it) })
        val stopped = CountDownLatch(1)
        server.close()
        connector.stop { stopped.countDown() }
        assertTrue(stopped.await(15, TimeUnit.SECONDS))
    }
}
