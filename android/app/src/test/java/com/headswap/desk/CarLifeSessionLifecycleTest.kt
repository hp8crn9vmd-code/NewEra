package com.headswap.desk

import carlife.phone.protocol.DeviceInfo
import carlife.phone.protocol.Msgs
import carlife.phone.protocol.PbReader
import carlife.phone.protocol.PbWriter
import carlife.phone.protocol.Wire
import com.headswap.desk.aa.CallStateSource
import com.headswap.desk.aa.CarChoice
import com.headswap.desk.aa.CarChoices
import com.headswap.desk.aa.CarPreset
import com.headswap.desk.aa.AaBridgeCore
import com.headswap.desk.aa.DesktopResolution
import com.headswap.desk.aa.DesktopVideoSelection
import com.headswap.desk.link.CarTransport
import com.headswap.desk.link.TransportCaps
import com.headswap.desk.link.VideoWrite
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Test

/** Starting and ending a CarLife session against a head unit that misbehaves. */
class CarLifeSessionLifecycleTest {
    private open class Peer : CarTransport {
        override val caps = TransportCaps.USB_AOA
        override val label = "test head unit"
        override val rxBytes = 0L
        override val queuedVideoBytes = 0L
        override val queuedVideoFrames = 0
        override val drainBytesPerSec = 0.0
        override fun queueSize(chan: Int) = 0
        val closed = AtomicBoolean()
        override fun close() { closed.set(true) }
        lateinit var sink: (Int, ByteArray) -> Unit
        override fun start(sink: (Int, ByteArray) -> Unit, onWritten: (Int, ByteArray) -> Unit, onClosed: (String) -> Unit) {
            this.sink = sink
        }
        val video = java.util.Collections.synchronizedList(ArrayList<ByteArray>())
        override fun send(chan: Int, inner: ByteArray) { if (chan == Ch.VIDEO) video += inner }
        override fun sendVideoFragment(inner: ByteArray, frame: VideoWrite, last: Boolean) {}
    }

    private fun session(peer: CarTransport, config: SessionConfig = SessionConfig(), onClosed: (String) -> Unit) =
        CarLifeSession(peer, config, AaBridgeCore(log = { _, _ -> }), onClosed = onClosed)

    /** The size of the answer to VIDEO_ENCODER_INIT and what is remembered of the head unit. */
    private fun answer(choice: CarChoice, channel: String, asked: Pair<Int, Int>, fps: Int = 60): List<Int?> {
        val sent = java.util.Collections.synchronizedList(ArrayList<ByteArray>())
        val peer = object : Peer() { override fun send(chan: Int, inner: ByteArray) { if (chan == Ch.CMD) sent += inner } }
        val seen = ArrayList<String?>()
        val core = AaBridgeCore(log = { _, _ -> }).apply { carChoices = CarChoices(choice) }
        val session = CarLifeSession(peer, SessionConfig(desktopVideo = DesktopVideoSelection(DesktopResolution.AUTO, 0)), core,
            encodes = { _, _ -> true }, onHeadUnit = { seen += it }, onClosed = {})
        try {
            session.start()
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.HU_INFO, PbWriter().string(13, "Example").string(14, "One").toByteArray()))
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.STATISTIC_INFO, PbWriter().string(4, channel).toByteArray()))
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.VIDEO_ENCODER_INIT, Msgs.videoEncoderInfo(asked.first, asked.second, fps)))
            assertEquals(listOf<String?>(channel), seen)
            val done = sent.map { Wire.parseCmd(it)!! }.last { it.type == Msg.VIDEO_ENCODER_INIT_DONE }
            val fields = PbReader.parse(done.body)!!
            return (1..3).map { PbReader.int(fields, it) }
        } finally { session.close("test") }
    }

    @Test fun theCarSetsThePictureDuringTheHandshake() {
        assertEquals("recognised", listOf(1920, 720, 60), answer(CarChoice.AUTOMATIC, "21050015", 1280 to 480))
        assertEquals("not known", listOf(1280, 480, 60), answer(CarChoice.AUTOMATIC, "20622116", 1280 to 480))
        assertEquals("chosen", listOf(1920, 720, 30), answer(CarChoice(false, CarPreset.HONDA_CRV_2026), "21580005", 1280 to 480))
        assertEquals("another car", listOf(1280, 480, 60), answer(CarChoice.OTHER_CAR, "21050015", 1280 to 480))
    }

    /** Baidu's own head unit lets nobody pair before the phone has said that it is ready. */
    @Test fun aHeadUnitThatWantsToPairIsAnswered() {
        val sent = java.util.Collections.synchronizedList(ArrayList<ByteArray>())
        val peer = object : Peer() { override fun send(chan: Int, inner: ByteArray) { if (chan == Ch.CMD) sent += inner } }
        val config = SessionConfig(phoneBluetooth = { it("AA:BB:CC:00:00:01", "My phone") })
        val session = session(peer, config) {}
        fun told(type: Int) = synchronized(sent) { sent.map { Wire.parseCmd(it)!! }.filter { it.type == type }.map { PbReader.parse(it.body)!! } }
        fun says(status: Int) = peer.sink(Ch.CMD, Wire.cmdInner(Msg.HU_BT_PAIR_INFO, Msgs.btPairInfo("AA:BB:CC:00:00:02", "Car", status)))
        val heard = ArrayList<Int?>()
        com.headswap.desk.link.bt.CarReachState.forget()
        com.headswap.desk.link.bt.CarReachState.onTold = { heard += it }
        try {
            session.start()
            says(0)
            val answer = told(Msg.MD_BT_PAIR_INFO).single()
            assertEquals(listOf("AA:BB:CC:00:00:01", "My phone"), listOf(PbReader.str(answer, 1), PbReader.str(answer, 6)))
            assertEquals("ready", 1, PbReader.int(answer, 7))
            says(1)
            says(2)
            assertEquals("connected, and nothing more to say", 2, told(Msg.MD_BT_PAIR_INFO).size)
            repeat(20) { says(0) }
            assertTrue("not for ever", told(Msg.MD_BT_PAIR_INFO).size < 10)
            assertEquals("AA:BB:CC:00:00:02", com.headswap.desk.link.bt.CarReachState.told)
            assertEquals("the first word, and that it is ready", listOf<Int?>(0, 1), heard)

            assertNull("it has not said that it can begin by itself", com.headswap.desk.link.bt.CarReachState.invite)
            val features = PbWriter().int32(1, 1).message(2, PbWriter().string(1, "BLUETOOTH_AUTO_PAIR").int32(2, 1)).toByteArray()
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.HU_FEATURE_CONFIG_RESPONSE, features))
            assertTrue("nobody is asked before it is needed", told(Msg.START_BT_AUTOPAIR_REQUEST).isEmpty())
            com.headswap.desk.link.bt.CarReachState.invite!!()
            assertEquals("AA:BB:CC:00:00:01", PbReader.str(told(Msg.START_BT_AUTOPAIR_REQUEST).single(), 2))
        } finally { com.headswap.desk.link.bt.CarReachState.onTold = null; com.headswap.desk.link.bt.CarReachState.forget(); session.close("test") }
    }

    /** What the head unit is told for each of its requests for a size. */
    private fun answers(selection: DesktopVideoSelection, channel: String, vararg asked: Pair<Int, Int>): List<Pair<Int?, Int?>> {
        val sent = java.util.Collections.synchronizedList(ArrayList<ByteArray>())
        val peer = object : Peer() { override fun send(chan: Int, inner: ByteArray) { if (chan == Ch.CMD) sent += inner } }
        val session = CarLifeSession(peer, SessionConfig(desktopVideo = selection), AaBridgeCore(log = { _, _ -> }), encodes = { _, _ -> true }, onClosed = {})
        try {
            session.start()
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.STATISTIC_INFO, PbWriter().string(4, channel).toByteArray()))
            for ((w, h) in asked) peer.sink(Ch.CMD, Wire.cmdInner(Msg.VIDEO_ENCODER_INIT, Msgs.videoEncoderInfo(w, h, 30)))
            return sent.map { Wire.parseCmd(it)!! }.filter { it.type == Msg.VIDEO_ENCODER_INIT_DONE }
                .map { done -> PbReader.parse(done.body)!!.let { PbReader.int(it, 1) to PbReader.int(it, 2) } }
        } finally { session.close("test") }
    }

    @Test fun aHeadUnitThatGoesFromAWindowToItsWholeScreenIsFollowed() {
        fun automatic() = DesktopVideoSelection(DesktopResolution.AUTO, 0)
        assertEquals("wide, upright and back", listOf(1280 to 720, 720 to 1280, 1280 to 720),
            answers(automatic(), "20622116", 1280 to 720, 720 to 1280, 1280 to 720))
        assertEquals("a window of another shape", listOf(1280 to 720, 960 to 720), answers(automatic(), "20622116", 1280 to 720, 960 to 720))
        assertEquals("the same shape again", listOf(1280 to 720, 1280 to 720, 1280 to 720),
            answers(automatic(), "20622116", 1280 to 720, 1280 to 720, 1920 to 1080))
        assertEquals("nothing readable", listOf(1280 to 720, 1280 to 720), answers(automatic(), "20622116", 1280 to 720, 0 to 0))
        assertEquals("the size of the car stays", listOf(1920 to 720, 1920 to 720), answers(automatic(), "21050015", 1280 to 480, 800 to 480))
        assertEquals("the choice of the person stays", listOf(800 to 480, 800 to 480),
            answers(DesktopVideoSelection(DesktopResolution.R800_480, 0), "20622116", 1280 to 720, 720 to 1280))
        val restless = answers(automatic(), "20622116", *Array(20) { if (it % 2 == 0) 1280 to 720 else 720 to 1280 })
        assertEquals("not for ever", 9, restless.zipWithNext().count { (a, b) -> a != b } + 1)
    }

    /** From the settings on the phone, while the car shows the picture. */
    @Test fun anotherSizeChosenDuringTheConnectionIsToldToTheHeadUnitAtOnce() {
        val sent = java.util.concurrent.LinkedBlockingQueue<Pair<Int?, Int?>>()
        val peer = object : Peer() {
            override fun send(chan: Int, inner: ByteArray) {
                val message = if (chan == Ch.CMD) Wire.parseCmd(inner) else null
                if (message?.type == Msg.VIDEO_ENCODER_INIT_DONE) sent += PbReader.parse(message.body)!!.let { PbReader.int(it, 1) to PbReader.int(it, 2) }
            }
        }
        val session = CarLifeSession(peer, SessionConfig(desktopVideo = DesktopVideoSelection(DesktopResolution.AUTO, 0)),
            AaBridgeCore(log = { _, _ -> }), encodes = { _, _ -> true }, onClosed = {})
        fun told() = sent.poll(5, TimeUnit.SECONDS)
        try {
            session.start()
            session.hidePlaceholder() // There is no encoder in this process.
            assertFalse("Nothing is shown yet", session.takesSize)
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.VIDEO_ENCODER_INIT, Msgs.videoEncoderInfo(1280, 720, 30)))
            assertEquals(1280 to 720, told())
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.VIDEO_ENCODER_START, null))
            assertTrue(session.takesSize)
            session.takeSize(DesktopVideoSelection(DesktopResolution.R1600_900, 0))
            assertEquals(1600 to 900, told())
            session.takeSize(DesktopVideoSelection(DesktopResolution.R1600_900, 160))
            session.takeSize(DesktopVideoSelection(DesktopResolution.AUTO, 0))
            assertEquals("The same size again is no news, and automatic is what the head unit asked for", 1280 to 720, told())
            session.takeSize(DesktopVideoSelection(DesktopResolution.R720_1280, 0))
            assertEquals(720 to 1280, told())
        } finally { session.close("test") }
        assertFalse(session.takesSize)
    }

    /** Text and buttons get another size. The head unit asked for a larger picture of the same shape in between. */
    @Test fun anotherSizeOfTextLeavesThePictureAlone() {
        val sent = java.util.concurrent.LinkedBlockingQueue<Pair<Int?, Int?>>()
        val peer = object : Peer() {
            override fun send(chan: Int, inner: ByteArray) {
                val message = if (chan == Ch.CMD) Wire.parseCmd(inner) else null
                if (message?.type == Msg.VIDEO_ENCODER_INIT_DONE) sent += PbReader.parse(message.body)!!.let { PbReader.int(it, 1) to PbReader.int(it, 2) }
            }
        }
        val session = CarLifeSession(peer, SessionConfig(desktopVideo = DesktopVideoSelection(DesktopResolution.AUTO, 0)),
            AaBridgeCore(log = { _, _ -> }), encodes = { _, _ -> true }, onClosed = {})
        fun asks(width: Int, height: Int): Pair<Int?, Int?>? {
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.VIDEO_ENCODER_INIT, Msgs.videoEncoderInfo(width, height, 30)))
            return sent.poll(5, TimeUnit.SECONDS)
        }
        try {
            session.start()
            session.hidePlaceholder()
            assertEquals(1280 to 720, asks(1280, 720))
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.VIDEO_ENCODER_START, null))
            assertEquals("It repeats its question", 1280 to 720, asks(1920, 1080))
            session.takeSize(DesktopVideoSelection(DesktopResolution.AUTO, 160))
            assertNull(sent.poll(300, TimeUnit.MILLISECONDS))
            assertEquals("It is followed as before", 720 to 1280, asks(720, 1280))
            session.takeSize(DesktopVideoSelection(DesktopResolution.R1600_900, 160))
            assertEquals(1600 to 900, sent.poll(5, TimeUnit.SECONDS))
            session.takeSize(DesktopVideoSelection(DesktopResolution.AUTO, 160))
            assertEquals("Automatic is what it asked for last", 720 to 1280, sent.poll(5, TimeUnit.SECONDS))
        } finally { session.close("test") }
    }

    @Test fun aCableThatFailsDuringStartEndsTheSessionInsteadOfCrashing() {
        val peer = object : Peer() {
            override fun start(sink: (Int, ByteArray) -> Unit, onWritten: (Int, ByteArray) -> Unit, onClosed: (String) -> Unit) =
                onClosed("read EOF (the HU disconnected)")
        }
        val reason = AtomicReference<String>()
        session(peer) { reason.set(it) }.start()   // used to throw RejectedExecutionException from the timers
        assertEquals("read EOF (the HU disconnected)", reason.get())
        assertTrue(peer.closed.get())
    }

    @Test fun aClosedSessionTellsHowItWent() {
        val login = { ok: Boolean -> Wire.cmdInner(Msg.HU_AUTHEN_RESULT, Msgs.authenResult(ok)) }
        for ((ok, refused) in listOf(false to true, true to false)) {
            var lose: (String) -> Unit = {}
            val peer = object : Peer() {
                override val rxBytes = 12L
                override val outputEndpointLost = true
                override fun start(sink: (Int, ByteArray) -> Unit, onWritten: (Int, ByteArray) -> Unit, onClosed: (String) -> Unit) {
                    super.start(sink, onWritten, onClosed); lose = onClosed
                }
            }
            val session = session(peer) {}
            session.start()
            assertEquals(null, session.connectionRecord)
            peer.sink(Ch.CMD, login(ok))
            lose("write EIO")
            val record = session.connectionRecord!!
            assertEquals(listOf(true, false, true, false, refused), record.run { listOf(heard, picture, lost, paused, this.refused) })
        }
        val quiet = session(Peer()) {}
        quiet.start(); quiet.close("stopped by user")
        assertEquals(listOf(false, false), quiet.connectionRecord!!.run { listOf(heard, lost) })
    }

    @Test fun closingWhileMessagesArriveAlwaysReleasesTheTransport() {
        repeat(20) {
            val peer = Peer()
            val ended = CountDownLatch(1)
            val session = session(peer) { ended.countDown() }
            session.start()
            val reading = AtomicBoolean(true)
            val running = CountDownLatch(1)
            val reader = Thread {
                var type = 0x00078000
                while (reading.get()) {
                    peer.sink(Ch.CMD, Wire.cmdInner(type++, null))   // each one is a type not seen before
                    running.countDown()
                }
            }.apply { isDaemon = true; start() }
            try {
                assertTrue(running.await(3, TimeUnit.SECONDS))
                session.close("test")
                assertTrue(peer.closed.get())
                assertEquals(0L, ended.count)
            } finally { reading.set(false); reader.join(3_000) }
        }
    }

    @Test fun anIncomingCallBeforeHandshakeIsReportedOnceAfterReceiverIdentification() {
        val ringing = CountDownLatch(1)
        val ended = CountDownLatch(1)
        val notifications = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val peer = object : Peer() {
            override fun send(chan: Int, inner: ByteArray) {
                if (chan != Ch.CMD) return
                when (val type = java.nio.ByteBuffer.wrap(inner).getInt(4)) {
                    Msg.TELE_STATE_CHANGE_INCOMING -> { notifications += type; ringing.countDown() }
                    Msg.TELE_STATE_CHANGE_IDLE -> { notifications += type; ended.countDown() }
                }
            }
        }
        lateinit var stateListener: (Int) -> Unit
        val calls = object : CallStateSource {
            override fun start(onState: (Int) -> Unit): Boolean {
                stateListener = onState
                onState(CallStateSource.RINGING)
                return true
            }
            override fun stop() = Unit
        }
        val core = AaBridgeCore(log = { _, _ -> })
        val session = CarLifeSession(peer, SessionConfig(), core, calls = calls,
            deviceInfoProvider = { DeviceInfo() }, onClosed = {})
        try {
            session.start()
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.HU_PROTOCOL_VERSION, byteArrayOf(8, 2, 16, 0)))
            // STATISTIC_INFO channel, protobuf field 4.
            val channel = byteArrayOf(34, 8) + "20082122".toByteArray(Charsets.US_ASCII)
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.STATISTIC_INFO, channel))
            assertTrue(ringing.await(3, TimeUnit.SECONDS))
            stateListener(CallStateSource.RINGING)
            stateListener(CallStateSource.IDLE)
            assertTrue(ended.await(3, TimeUnit.SECONDS))
            assertEquals(listOf(Msg.TELE_STATE_CHANGE_INCOMING, Msg.TELE_STATE_CHANGE_IDLE), notifications)
        } finally {
            session.close("test finished")
        }
    }

    /** HeadSwap ADR 0045: some head units open their microphone only after this. Which others do, only the driver can find out. */
    @Test fun theDriverDecidesWhetherAnUnknownHeadUnitHearsAboutCalls() {
        val told = java.util.concurrent.LinkedBlockingQueue<Int>()
        val peer = object : Peer() {
            override fun send(chan: Int, inner: ByteArray) {
                if (chan != Ch.CMD) return
                val type = java.nio.ByteBuffer.wrap(inner).getInt(4)
                if (type in listOf(Msg.TELE_STATE_CHANGE_INCOMING, Msg.TELE_STATE_CHANGE_OUTGOING, Msg.TELE_STATE_CHANGE_IDLE)) told += type
            }
        }
        lateinit var phone: (Int) -> Unit
        val calls = object : CallStateSource {
            override fun start(onState: (Int) -> Unit): Boolean { phone = onState; return false } // The permission comes later.
            override fun stop() = Unit
        }
        val choice = java.util.concurrent.atomic.AtomicReference(com.headswap.desk.aa.CallsToCar.AUTOMATIC)
        val session = CarLifeSession(peer, SessionConfig(), AaBridgeCore(log = { _, _ -> }), calls = calls, callsToCar = choice::get,
            deviceInfoProvider = { DeviceInfo() }, onClosed = {})
        try {
            session.start()
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.HU_PROTOCOL_VERSION, byteArrayOf(8, 2, 16, 0)))
            peer.sink(Ch.CMD, Wire.cmdInner(Msg.STATISTIC_INFO, byteArrayOf(34, 8) + "99999999".toByteArray(Charsets.US_ASCII)))
            phone(CallStateSource.RINGING)
            assertEquals("not known to need it", null, told.poll(1_500, TimeUnit.MILLISECONDS))
            choice.set(com.headswap.desk.aa.CallsToCar.ALWAYS)
            assertEquals("during the same call", Msg.TELE_STATE_CHANGE_INCOMING, told.poll(3, TimeUnit.SECONDS))
            phone(CallStateSource.OFFHOOK)
            assertEquals(Msg.TELE_STATE_CHANGE_OUTGOING, told.poll(3, TimeUnit.SECONDS))
            choice.set(com.headswap.desk.aa.CallsToCar.NEVER)
            assertEquals("what was told is taken back", Msg.TELE_STATE_CHANGE_IDLE, told.poll(3, TimeUnit.SECONDS))
            phone(CallStateSource.IDLE)
            assertEquals(null, told.poll(1_200, TimeUnit.MILLISECONDS))
        } finally { session.close("test finished") }
    }

    @Test fun aRefusedDesktopKeyFrameLeavesThePlaceholderOnTheScreen() {
        val peer = Peer()
        val session = session(peer, SessionConfig(desktopVideo = DesktopVideoSelection(DesktopResolution.DEFAULT, 0))) {}
        val key = byteArrayOf(0, 0, 0, 1, 0x65, 1, 2, 3)
        try {
            session.start()
            // The projection has not started, so the timeline refuses the desktop's frame.
            assertFalse(session.sendVideoTakeoverAt(key, System.nanoTime() / 1000))
            assertTrue(peer.video.isEmpty())
            session.onFrame(key, true)
            assertEquals("the placeholder must keep going", 1, peer.video.size)
        } finally { session.close("test finished") }
    }
}
