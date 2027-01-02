package org.aionlink.wifi

import com.google.protobuf.CodedInputStream
import java.io.DataInputStream
import java.net.InetAddress
import java.net.Socket
import org.aionlink.iccoa.ExperimentalAuthCrypto
import org.aionlink.iccoa.ObservedUCarHeader
import org.aionlink.iccoa.UCarFrameReader
import org.aionlink.iccoa.UCarFrameWriter
import org.junit.Assert.*
import org.junit.Test

/** Synthetic car client on loopback; frames and key are generated for this test only. */
class SessionControlServerTest {
    @Test fun sendsMacInfoAndHeartbeatAndAcknowledgesSendSync() {
        val key = ByteArray(16) { (it * 3).toByte() }
        val testKey = key.copyOf()
        val stages = java.util.Collections.synchronizedList(mutableListOf<String>())
        SessionControlServer(InetAddress.getLoopbackAddress(), key, port = 0) { stages += it.stage }.use { server ->
            server.start()
            assertTrue(key.all { it == 0.toByte() })
            Socket(InetAddress.getLoopbackAddress(), server.boundPort).use { car ->
                car.soTimeout = 3000
                val input = DataInputStream(car.getInputStream())
                fun next(): Pair<ObservedUCarHeader, ByteArray> {
                    val header = ByteArray(20); input.readFully(header)
                    val parsed = UCarFrameReader.header(header)
                    return parsed to ByteArray(parsed.totalBytes - 20).also { input.readFully(it) }
                }
                val frames = listOf(next(), next())
                val mac = frames.first { it.first.method == 22 }
                assertEquals(UCarFrameWriter.TYPE_SEND_SYNC, mac.first.messageType); assertEquals(1, mac.first.category)
                assertEquals(0, mac.second.size)
                val heartbeat = frames.first { it.first.method == 1 }
                assertEquals(UCarFrameWriter.TYPE_SEND, heartbeat.first.messageType); assertEquals(1, heartbeat.first.source)
                val plain = ExperimentalAuthCrypto.sessionOpen(testKey, heartbeat.second)
                assertEquals(0x08, plain[0].toInt())
                val sealed = ExperimentalAuthCrypto.sessionSeal(testKey, UCarFrameWriter.varintField(1, 42))
                // Car-sourced PB3 SEND_SYNC heartbeat: flags = source 0 | PB3 << 1 | SEND_SYNC << 3.
                car.getOutputStream().write(UCarFrameWriter.frame(UCarFrameWriter.flags(0, 1, 3), 1, 1, sealed, 77, 0))
                var ack: ObservedUCarHeader? = null
                repeat(4) { if (ack == null) next().first.takeIf { it.category == UCarFrameWriter.CATEGORY_ACK }?.let { ack = it } }
                assertEquals(77L, ack!!.sequence); assertEquals(UCarFrameWriter.TYPE_RES, ack!!.messageType); assertEquals(20, ack!!.totalBytes)
            }
        }
        assertTrue(stages.containsAll(listOf("LISTENING", "CONNECTED")))
    }

    @Test fun requestsConfigOnceAndReportsCarFrames() {
        val key = ByteArray(16) { 7 }
        val testKey = key.copyOf()
        val carFrames = java.util.concurrent.LinkedBlockingQueue<CarFrame>()
        val configs = java.util.concurrent.LinkedBlockingQueue<String>()
        SessionControlServer(InetAddress.getLoopbackAddress(), key, port = 0, onFrame = { carFrames += it }) {
            if (it.carConfig != "no answer") configs += it.carConfig
        }.use { server ->
            server.start()
            Socket(InetAddress.getLoopbackAddress(), server.boundPort).use { car ->
                car.soTimeout = 3000
                val input = DataInputStream(car.getInputStream())
                val methods = mutableListOf<ObservedUCarHeader>()
                repeat(3) {
                    val header = ByteArray(20); input.readFully(header)
                    val parsed = UCarFrameReader.header(header)
                    input.readFully(ByteArray(parsed.totalBytes - 20))
                    methods += parsed
                }
                val request = methods.single { it.method == SessionControlServer.METHOD_GET_CONFIG_REQUEST }
                assertEquals(UCarFrameWriter.TYPE_REQ, request.messageType); assertEquals(20, request.totalBytes)
                val response = byteArrayOf(0x0A, 2, 0x11, 0x22) + UCarFrameWriter.varintField(5, 1920) +
                    byteArrayOf(0x8A.toByte(), 0x01, 2, 'v'.code.toByte(), '1'.code.toByte())
                car.getOutputStream().write(UCarFrameWriter.frame(UCarFrameWriter.flags(0, 1, UCarFrameWriter.TYPE_RES), 1,
                    SessionControlServer.METHOD_GET_CONFIG_RESPONSE, ExperimentalAuthCrypto.sessionSeal(testKey, response), request.sequence, 0))
                val summary = configs.poll(3, java.util.concurrent.TimeUnit.SECONDS)
                assertEquals("videoWidth=1920; sdk=v1", summary)
                car.getOutputStream().write(UCarFrameWriter.frame(UCarFrameWriter.flags(0, 1, UCarFrameWriter.TYPE_SEND), 1,
                    SessionControlServer.METHOD_DISCONNECT, ByteArray(0), 90, 0))
                var last: CarFrame? = null
                repeat(2) { last = carFrames.poll(3, java.util.concurrent.TimeUnit.SECONDS) }
                assertEquals(listOf(1, SessionControlServer.METHOD_DISCONNECT, UCarFrameWriter.TYPE_SEND), last?.run { listOf(category, method, messageType) })
            }
        }
        assertEquals("disconnect", SessionControlServer.methodName(23))
        assertEquals("unknown", SessionControlServer.methodName(99))
        assertEquals("ack", SessionControlServer.methodName(0))
    }

    @Test fun answersFusionAppRequestsUnderTheRequestSequence() {
        val key = ByteArray(16) { 9 }
        val testKey = key.copyOf()
        val sent = java.util.concurrent.LinkedBlockingQueue<String>()
        SessionControlServer(InetAddress.getLoopbackAddress(), key, port = 0, onSent = { sent += it }) { }.use { server ->
            server.start()
            Socket(InetAddress.getLoopbackAddress(), server.boundPort).use { car ->
                car.soTimeout = 3000
                val input = DataInputStream(car.getInputStream())
                fun until(method: Int): Pair<ObservedUCarHeader, ByteArray> {
                    while (true) {
                        val header = ByteArray(20); input.readFully(header)
                        val parsed = UCarFrameReader.header(header)
                        val body = ByteArray(parsed.totalBytes - 20).also { input.readFully(it) }
                        if (parsed.method == method) return parsed to ExperimentalAuthCrypto.sessionOpen(testKey, body)
                    }
                }
                fun carSend(type: Int, method: Int, body: ByteArray, seq: Long) = car.getOutputStream().write(UCarFrameWriter.frame(
                    UCarFrameWriter.flags(0, 1, type), 1, method, body, seq, 0))
                carSend(UCarFrameWriter.TYPE_REQ, SessionControlServer.METHOD_GET_APP_LIST_REQUEST, ByteArray(0), 40)
                val list = until(SessionControlServer.METHOD_GET_APP_LIST_RESPONSE)
                assertEquals(40L, list.first.sequence); assertEquals(UCarFrameWriter.TYPE_RES, list.first.messageType)
                assertEquals(1, list.first.source); assertArrayEquals(CarAppMessages.appList(), list.second)
                // InvokeApp{id=0, START, displayMode=0} is all defaults, so its body is empty.
                carSend(UCarFrameWriter.TYPE_SEND_SYNC, SessionControlServer.METHOD_INVOKE_APP, ByteArray(0), 42)
                val state = until(SessionControlServer.METHOD_APP_STATE_CHANGED)
                // parseAppStateChangedMessage in the car rejects any other type.
                assertEquals(UCarFrameWriter.TYPE_SEND_SYNC, state.first.messageType); assertNotEquals(42L, state.first.sequence)
                assertEquals("app_state_changed; type=3; fields=[2=1]", sent.poll(3, java.util.concurrent.TimeUnit.SECONDS))
                assertArrayEquals(byteArrayOf(16, 1), state.second) // isNeedShow; id, display and STARTED are 0.
                carSend(UCarFrameWriter.TYPE_REQ, SessionControlServer.METHOD_GET_APP_DETAIL_REQUEST, ByteArray(0), 41)
                val detail = until(SessionControlServer.METHOD_GET_APP_DETAIL_RESPONSE)
                assertEquals(41L, detail.first.sequence); assertArrayEquals(CarAppMessages.appDetail(), detail.second)
                // Nothing about the app is sent unrequested: the AION closed the session after an unrequested state.
                repeat(4) {
                    val header = ByteArray(20)
                    try { input.readFully(header) } catch (_: java.net.SocketTimeoutException) { return@repeat }
                    val parsed = UCarFrameReader.header(header)
                    input.readFully(ByteArray(parsed.totalBytes - 20))
                    assertNotEquals(SessionControlServer.METHOD_APP_STATE_CHANGED, parsed.method)
                }
            }
        }
    }

    @Test fun appMessagesMatchTheFieldsTheCarValidates() {
        val list = CodedInputStream.newInstance(CarAppMessages.appList())
        assertEquals(8, list.readTag()); assertEquals(1, list.readInt32()) // total must equal the entries sent.
        assertEquals(18, list.readTag())
        val app = CodedInputStream.newInstance(list.readByteArray())
        assertEquals(8, app.readTag()); assertEquals(CarAppMessages.APP_ID, app.readInt32())
        assertEquals(18, app.readTag()); assertEquals("NewEra", app.readString())
        assertEquals(24, app.readTag()); assertEquals(1, app.readInt32())
        assertTrue(list.isAtEnd)
        val detail = CodedInputStream.newInstance(CarAppMessages.appDetail())
        assertEquals(8, detail.readTag()); assertEquals(2, detail.readInt32())
        assertEquals(18, detail.readTag()); val first = detail.readByteArray()
        assertEquals(18, detail.readTag()); val product = CodedInputStream.newInstance(detail.readByteArray())
        assertTrue(detail.isAtEnd)
        assertTrue(first.isNotEmpty())
        assertEquals(8, product.readTag()); assertEquals(CarAppMessages.PRODUCT_ID, product.readInt32())
        val icon = java.util.Base64.getDecoder().decode(CarAppMessages.ICON_PNG_BASE64)
        assertArrayEquals(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()), icon.copyOf(4))
    }

    private fun fields(body: ByteArray): Map<Int, Long> {
        val out = mutableMapOf<Int, Long>()
        ProtoScan.walk(body, onVarint = { field, value -> out[field] = value })
        return out
    }

    @Test fun appStateFollowsTheInvocationAndIgnoresBadInput() {
        // id=7, RESUME, displayMode=1.
        val resume = UCarFrameWriter.varintField(1, 7) + UCarFrameWriter.varintField(3, 3) + UCarFrameWriter.varintField(4, 1)
        assertEquals(mapOf(1 to 7L, 2 to 1L, 3 to 1L, 4 to 3L), fields(CarAppMessages.appState(resume)!!))
        // STOP without display mode: the car sends -1 and must not show anything.
        val stop = UCarFrameWriter.varintField(3, 1) + UCarFrameWriter.varintField(4, -1)
        assertEquals(mapOf(3 to -1L, 4 to 1L), fields(CarAppMessages.appState(stop)!!))
        // UPDATE only changes the display mode of a visible app.
        assertEquals(3L, fields(CarAppMessages.appState(UCarFrameWriter.varintField(3, 4))!!)[4])
        assertNull(CarAppMessages.appState(UCarFrameWriter.varintField(3, 9)))
        assertNull(CarAppMessages.appState(byteArrayOf(0x12, 0x7F)))
    }

    @Test fun passiveChannelDoesNotAnswerAppRequests() {
        val key = ByteArray(16) { 6 }
        SessionControlServer(InetAddress.getLoopbackAddress(), key, port = 0, active = false) { }.use { server ->
            server.start()
            Socket(InetAddress.getLoopbackAddress(), server.boundPort).use { car ->
                car.soTimeout = 500
                car.getOutputStream().write(UCarFrameWriter.frame(UCarFrameWriter.flags(0, 1, UCarFrameWriter.TYPE_REQ), 1,
                    SessionControlServer.METHOD_GET_APP_LIST_REQUEST, ByteArray(0), 3, 0))
                assertThrows(java.net.SocketTimeoutException::class.java) { car.getInputStream().read() }
            }
        }
    }

    @Test fun truncatedConfigIsMarkedAndNeverThrows() {
        assertEquals("videoHeight=960; truncated=yes", CarConfigSummary.of(UCarFrameWriter.varintField(6, 960) + byteArrayOf(0x12, 0x7F)))
        assertEquals("no known fields", CarConfigSummary.of(byteArrayOf()))
    }

    @Test fun passiveChannelOnlyAcknowledges() {
        val key = ByteArray(16) { 5 }
        val testKey = key.copyOf()
        SessionControlServer(InetAddress.getLoopbackAddress(), key, port = 0, active = false) { }.use { server ->
            server.start()
            Socket(InetAddress.getLoopbackAddress(), server.boundPort).use { car ->
                car.soTimeout = 3000
                val sealed = ExperimentalAuthCrypto.sessionSeal(testKey, byteArrayOf(8, 1))
                car.getOutputStream().write(UCarFrameWriter.frame(UCarFrameWriter.flags(0, 1, 3), 2, 1, sealed, 9, 0))
                val header = ByteArray(20); DataInputStream(car.getInputStream()).readFully(header)
                val first = UCarFrameReader.header(header)
                // No BluetoothMacInfo or heartbeat precedes the ACK on a passive channel.
                assertEquals(UCarFrameWriter.CATEGORY_ACK, first.category); assertEquals(9L, first.sequence)
            }
        }
    }

    @Test fun aSilentCarIsReportedAsLost() {
        val stages = java.util.concurrent.LinkedBlockingQueue<String>()
        SessionControlServer(InetAddress.getLoopbackAddress(), ByteArray(16), port = 0, carSilenceMs = 300) { stages += it.stage }.use { server ->
            server.start()
            Socket(InetAddress.getLoopbackAddress(), server.boundPort).use {
                // The car connects and then sends nothing, as when its Wi-Fi Direct link silently disappears.
                val seen = mutableListOf<String>()
                val deadline = System.currentTimeMillis() + 5000
                while ("CAR_SILENT" !in seen && System.currentTimeMillis() < deadline) stages.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS)?.let { seen += it }
                assertTrue(seen.toString(), "CAR_SILENT" in seen)
                assertTrue("CAR_SILENT" in SessionControlServer.LOST_STAGES)
            }
        }
    }

    @Test fun aCarThatClosesTheChannelIsReportedAsLost() {
        val stages = java.util.concurrent.LinkedBlockingQueue<String>()
        SessionControlServer(InetAddress.getLoopbackAddress(), ByteArray(16), port = 0) { stages += it.stage }.use { server ->
            server.start()
            Socket(InetAddress.getLoopbackAddress(), server.boundPort).close()
            val seen = mutableListOf<String>()
            val deadline = System.currentTimeMillis() + 5000
            while (seen.none { it in SessionControlServer.LOST_STAGES } && System.currentTimeMillis() < deadline)
                stages.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS)?.let { seen += it }
            assertTrue(seen.toString(), seen.any { it in SessionControlServer.LOST_STAGES })
        }
    }

    private fun open(body: ByteArray, key: ByteArray) = ExperimentalAuthCrypto.sessionOpen(key, body)

    @Test fun aPassiveChannelTakesTheNextConnection() {
        val key = ByteArray(16) { 5 }
        val heard = java.util.concurrent.LinkedBlockingQueue<Pair<Int, List<Byte>>>()
        SessionControlServer(InetAddress.getLoopbackAddress(), key.copyOf(), port = 0, active = false,
            onFrame = { heard += it.method to it.body.toList() }) { }.use { server ->
            server.start()
            for (round in 1..3) Socket(InetAddress.getLoopbackAddress(), server.boundPort).use { car ->
                car.getOutputStream().write(UCarFrameWriter.frame(UCarFrameWriter.flags(0, 0, 0), SessionControlServer.CATEGORY_MEDIA,
                    SessionControlServer.METHOD_MICROPHONE_DATA, ExperimentalAuthCrypto.sessionSeal(key, byteArrayOf(round.toByte(), 0)), 1, 0))
                assertEquals(9 to listOf(round.toByte(), 0.toByte()), heard.poll(3, java.util.concurrent.TimeUnit.SECONDS))
            }
        }
    }

    @Test fun aStrangerInTheNetworkTakesNobodysPlace() {
        val stages = java.util.concurrent.LinkedBlockingQueue<String>()
        val any = InetAddress.getByName("0.0.0.0")
        SessionControlServer(any, ByteArray(16), port = 0) { stages += it.stage }.use { server ->
            server.expectedPeer = InetAddress.getByName("127.0.0.3")
            server.start()
            Socket().use { stranger ->
                stranger.bind(java.net.InetSocketAddress("127.0.0.2", 0))
                stranger.connect(java.net.InetSocketAddress("127.0.0.1", server.boundPort))
                stranger.soTimeout = 3000
                assertEquals(-1, stranger.getInputStream().read())
            }
            assertEquals(listOf("LISTENING"), stages.toList())
            Socket().use { car ->
                car.bind(java.net.InetSocketAddress("127.0.0.3", 0))
                car.connect(java.net.InetSocketAddress("127.0.0.1", server.boundPort))
                car.soTimeout = 3000
                assertTrue("greeted", car.getInputStream().read() >= 0)
            }
        }
    }

    @Test fun thePhoneSendsItsOwnMessages() {
        val key = ByteArray(16) { 6 }
        SessionControlServer(InetAddress.getLoopbackAddress(), key.copyOf(), port = 0) { }.use { server ->
            assertFalse("nobody is there", server.send(6))
            server.start()
            Socket(InetAddress.getLoopbackAddress(), server.boundPort).use { car ->
                car.soTimeout = 3000
                val input = car.getInputStream()
                UCarFrameReader.read(input)
                assertTrue(server.send(SessionControlServer.METHOD_MICROPHONE_STATE, ControlMessages.microphone(true)))
                val frame = generateSequence { UCarFrameReader.read(input) }.first { it.header.method == SessionControlServer.METHOD_MICROPHONE_STATE }
                assertEquals(mapOf(1 to 1L, 2 to 16000L, 3 to 1L, 4 to 2L), fields(open(frame.bodyCopy(), key)))
            }
        }
    }

    @Test fun whatThePhoneSaysOfItself() {
        assertEquals(mapOf(4 to 1L), fields(ControlMessages.phoneState(true, carlinkpro.PhoneCondition())))
        assertEquals(mapOf(2 to 1L, 5 to 1L, 6 to 1L), fields(ControlMessages.phoneState(false, carlinkpro.PhoneCondition(true, true, true))))
        assertEquals(mapOf(1 to 0L, 2 to 16000L, 3 to 1L, 4 to 2L), fields(ControlMessages.microphone(false)))
        val sound = ControlMessages.sound(ControlMessages.SOUND_STARTED)
        assertEquals(mapOf(1 to 16L, 2 to 0L, 3 to 48000L, 4 to 2L, 5 to 2L), fields(sound))
        assertTrue(String(sound, Charsets.ISO_8859_1).endsWith("audio/mp4a-latm"))
        assertEquals(mapOf(1 to 1L, 2 to 57239L), fields(ControlMessages.port(byteArrayOf(8, 1))!!))
        for (other in listOf(byteArrayOf(), byteArrayOf(8, 2), byteArrayOf(8, 1, 16, 1))) assertNull(ControlMessages.port(other))
    }
}
