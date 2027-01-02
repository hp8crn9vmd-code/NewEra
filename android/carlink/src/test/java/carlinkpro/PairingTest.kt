// SPDX-License-Identifier: GPL-3.0-or-later
package carlinkpro

import java.io.*
import java.nio.file.Files
import java.security.*
import java.security.spec.ECGenParameterSpec
import javax.crypto.*
import org.aionlink.iccoa.*
import org.junit.*
import org.junit.Assert.*

class PairingTest {
    private val root = Files.createTempDirectory("trust-test")
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val signer = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
    private val identity = signer.generateKeyPair()
    private val usb = UsbRoute(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream())
    private val store get() = TrustedDevices(root, key)
    private fun issue(request: ProvisionRequest, pair: KeyPair = identity) =
        Provision(pair, "own-id".toByteArray(), "test-phone",
            if (request.known) null else "123456".toByteArray(), Long.MAX_VALUE)
    private fun pairAgain(block: () -> Unit) = assertEquals(End.PAIR_AGAIN_REQUIRED, assertThrows(RouteFailure::class.java) { block() }.end)

    @After fun clean() { usb.close(); root.toFile().deleteRecursively() }

    private fun enroll(route: Route = usb) {
        store.authorize("peer", route) { issue(it) }!!.use { grant ->
            grant.auth(route is UsbRoute).use { auth ->
                val response = ExperimentalNormalAuthTest().peer(auth.request())
                assertEquals(PeerCheck.VERIFIED_PROOF_AND_SIGNATURE, auth.verify(response))
                grant.binding!!.accept()
            }
        }
    }

    @Test fun storedIdentityRejectsTamperingAndSubstitution() {
        enroll()
        val file = root.toFile().listFiles()!!.single { it.name.endsWith(".peer") }
        assertEquals(92L, file.length())
        pairAgain { store.authorize("peer", usb) { issue(it, signer.generateKeyPair()) } }
        pairAgain { store.authorize("peer", usb) { issue(it).apply { clientId[0]++ } } }
        file.writeBytes(file.readBytes().apply { this[lastIndex]++ })
        pairAgain { store.authorize("peer", usb) { issue(it) } }
        assertTrue(store.forget("peer", TransportKind.USB))
        assertFalse(store.forget("peer", TransportKind.USB))
    }

    @Test fun resumeRequiresStoredSignatureAndNeverSendsPin() {
        enroll()
        store.authorize("peer", usb) { issue(it) }!!.use { grant ->
            assertTrue(grant.pin.isEmpty())
            grant.auth(true).use { auth ->
                val request = auth.request()
                val reader = com.google.protobuf.CodedInputStream.newInstance(ExperimentalAuthWire.requestBody(request))
                val tags = mutableListOf<Int>()
                while (!reader.isAtEnd) {
                    val tag = reader.readTag()
                    tags.add(tag ushr 3)
                    reader.skipField(tag)
                }
                assertEquals(listOf(1,4,5,6,7,8,10), tags)
                val forged = ExperimentalNormalAuthTest().peer(request)
                val reply = ExperimentalAuthWire.Response(1281, null, null, forged.agreementPoint,
                    forged.agreementSignature, forged.nonce, 0, 1)
                assertEquals(PeerCheck.BAD_SIGNATURE, auth.verify(reply))
                assertThrows(IllegalStateException::class.java) { auth.sessionKeyCopy() }
            }
        }
    }

    @Test fun overWifiAKnownPhoneNamesItselfButSendsNoPin() {
        enroll(Route(loop))
        store.authorize("peer", Route(loop)) { issue(it) }!!.use { grant ->
            grant.auth(false).use { auth ->
                val reader = com.google.protobuf.CodedInputStream.newInstance(ExperimentalAuthWire.requestBody(auth.request()))
                val tags = mutableListOf<Int>()
                while (!reader.isAtEnd) { val tag = reader.readTag(); tags.add(tag ushr 3); reader.skipField(tag) }
                assertEquals(listOf(1,4,5,6,7,8,10,11), tags)
            }
        }
    }

    @Test fun aStrangerWithAnotherKeyIsNotTheKnownCar() {
        enroll(Route(loop))
        store.authorize("peer", Route(loop)) { issue(it) }!!.use { grant ->
            grant.auth(false).use { auth ->
                assertEquals(PeerCheck.BAD_PROOF, auth.verify(ExperimentalNormalAuthTest().peer(auth.request())))
            }
        }
    }

    @Test fun aNewPinReplacesTheRecordOnlyOnceTheConnectionStands() {
        fun record() = root.toFile().listFiles()!!.single { it.name.endsWith(".peer") }.readBytes()
        enroll(Route(loop))
        val first = record()
        fun withPin(accept: Boolean) = store.authorize("peer", Route(loop)) {
            assertTrue(it.known)
            Provision(identity, "own-id".toByteArray(), "test-phone", "123456".toByteArray(), Long.MAX_VALUE)
        }!!.use { grant ->
            grant.auth(false).use { auth ->
                assertEquals(PeerCheck.VERIFIED_PROOF_AND_SIGNATURE, auth.verify(ExperimentalNormalAuthTest().peer(auth.request())))
                if (accept) grant.binding!!.accept()
            }
        }
        withPin(accept = false)
        assertArrayEquals(first, record())
        withPin(accept = true)
        assertFalse(first.contentEquals(record()))
    }

    @Test fun withoutARecordAPinIsNeeded() {
        assertNull(store.authorize("peer", usb) { Provision(identity, "own-id".toByteArray(), "test-phone", null, Long.MAX_VALUE) })
    }

    @Test fun transportAndGrantAreSingleUse() {
        store.authorize("peer", usb) { issue(it) }!!.use { grant ->
            val binding = grant.binding!!
            assertFalse(binding.claim(Route(loop), grant.clientId))
            assertFalse(binding.claim(usb, byteArrayOf(1)))
            assertTrue(binding.claim(usb, grant.clientId))
            assertFalse(binding.claim(usb, grant.clientId))
        }
    }

    @Test fun noSilentEnrollmentOnDenialOrExpiry() {
        assertNull(store.authorize("peer", usb) { null })
        val expired = Provision(identity, byteArrayOf(1), "test", "123456".toByteArray(), 0)
        assertNull(store.authorize("peer", usb) { expired })
        assertTrue(expired.pin!!.all { it == 0.toByte() })
        assertTrue(expired.clientId.all { it == 0.toByte() })
        store.authorize("peer", usb) { issue(it) }!!.use {
            assertThrows(IllegalStateException::class.java) { it.binding!!.accept() }
        }
        assertFalse(store.forget("peer", TransportKind.USB))
    }
}
