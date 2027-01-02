// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The head unit's side of CarLink pairing. The identity key, the car ID and the paired phones are kept in one private
 * file, so a phone that paired once connects again without the PIN, as with a real car.
 */
public final class Pairing {
    enum Outcome { ACCEPTED, PIN_NEEDED, WRONG_PIN, REFUSED }

    /** [frame] goes back to the phone. [cipher] exists only after [Outcome.ACCEPTED]. */
    record Reply(byte[] frame, Outcome outcome, SessionCipher cipher, String phone) {}

    private static final int VERSION_1_5 = 1281, NORMAL_CAST = 1;
    private static final int PAIR_AGAIN = 1, FAILED = 3;
    private static final int POINT = 64, NONCE = 32, PROOF = 32;
    private static final int MAX_PHONES = 16, FORMAT = 1;

    private final File store;
    private final Map<String, byte[]> phones = new LinkedHashMap<>();
    private KeyPair identity;
    private String pin;
    private final String wirelessPin = String.format(Locale.ROOT, "%06d", new SecureRandom().nextInt(1_000_000));

    public Pairing(File store) throws IOException {
        this.store = store;
        try {
            if (store.isFile()) {
                load();
                return;
            }
        } catch (IOException damaged) {
            // An unreadable file only costs the paired phones; they pair again with the new PIN.
        }
        reset();
    }

    /** What the phone's user types with a cable: eight digits. On USB the PIN is the Base64 form of the 6-byte car ID. */
    public String pin() {
        return pin;
    }

    /** Without a cable it has six digits, and is another one each time the emulator starts. */
    public String wirelessPin() {
        return wirelessPin;
    }

    /** Sixteen bytes by which a phone finds this car again, and that say nothing else about it. */
    public synchronized byte[] token() {
        return Arrays.copyOf(sha256(point(identity.getPublic())), 16);
    }

    /** Whether the phone with this ID has paired before. */
    synchronized boolean knows(String client) {
        return phones.containsKey(Base64.getEncoder().encodeToString(client.getBytes(StandardCharsets.UTF_8)));
    }

    /** Forgets every phone and becomes a different car: new identity, new car ID, new PIN. */
    public synchronized void reset() throws IOException {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            identity = generator.generateKeyPair();
        } catch (GeneralSecurityException error) {
            throw new IOException("P-256 keys are unavailable", error);
        }
        // Any eight Base64 characters are a valid 6-byte car ID; digits only are easy to type.
        pin = String.format(Locale.ROOT, "%08d", new SecureRandom().nextInt(100_000_000));
        phones.clear();
        save();
    }

    /** The last USB accessory string: car ID, model ID, name, PIN, protocol version, vendor data. */
    public String accessorySerial(String name) {
        StringBuilder id = new StringBuilder();
        for (byte value : Base64.getDecoder().decode(pin)) id.append(String.format(Locale.ROOT, "%02x", value));
        return id + ";00000000;" + name + ";" + pin + ";1.5;0000";
    }

    /** [pin] is the one that this phone was shown: {@link #pin} or {@link #wirelessPin}. */
    synchronized Reply answer(UCarFrame request, String screen, String pin) throws IOException {
        Proto.Fields in = Proto.read(request.body());
        byte[] nonce = in.bytes(6), client = in.bytes(7), agreement = in.bytes(4);
        String phone = in.text(8);
        if (nonce.length != NONCE || client.length == 0 || client.length > 64 || agreement.length != POINT)
            return refuse(request, screen, FAILED, Outcome.REFUSED, phone);
        String id = Base64.getEncoder().encodeToString(client);
        byte[] secret = pin.getBytes(StandardCharsets.US_ASCII);
        byte[] auth = in.bytes(2);
        boolean first = auth.length > 0;
        if (first) {
            if (auth.length != POINT || !MessageDigest.isEqual(in.bytes(3), hmac(sha256(nonce, secret), auth)))
                return refuse(request, screen, FAILED, Outcome.WRONG_PIN, phone);
        } else {
            auth = phones.get(id);
            if (auth == null) return refuse(request, screen, PAIR_AGAIN, Outcome.PIN_NEEDED, phone);
        }
        try {
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(key(auth));
            verifier.update(agreement);
            verifier.update(nonce);
            if (!verifier.verify(in.bytes(5))) return refuse(request, screen, FAILED, Outcome.REFUSED, phone);

            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair ephemeral = generator.generateKeyPair();
            byte[] ours = point(ephemeral.getPublic());
            byte[] carNonce = new byte[NONCE];
            new SecureRandom().nextBytes(carNonce);
            KeyAgreement exchange = KeyAgreement.getInstance("ECDH");
            exchange.init(ephemeral.getPrivate());
            exchange.doPhase(key(agreement), true);
            byte[] sessionKey = sessionKey(exchange.generateSecret(), sha256(nonce, carNonce));

            Signature signer = Signature.getInstance("SHA256withECDSA");
            signer.initSign(identity.getPrivate());
            signer.update(ours);
            signer.update(agreement);
            signer.update(carNonce);
            signer.update(nonce);
            Proto out = new Proto().number(1, VERSION_1_5);
            if (first) {
                byte[] car = point(identity.getPublic());
                out.bytes(2, car).bytes(3, hmac(sha256(carNonce, nonce, secret), car, auth));
            }
            out.bytes(4, ours).bytes(5, signer.sign()).bytes(6, carNonce);
            if (first) remember(id, auth);
            return new Reply(reply(request, screen, out, 0), Outcome.ACCEPTED, new SessionCipher(sessionKey), phone);
        } catch (GeneralSecurityException | IllegalArgumentException error) {
            return refuse(request, screen, FAILED, Outcome.REFUSED, phone);
        }
    }

    private Reply refuse(UCarFrame request, String screen, int result, Outcome outcome, String phone) {
        return new Reply(reply(request, screen, new Proto().number(1, VERSION_1_5), result), outcome, null, phone);
    }

    private static byte[] reply(UCarFrame request, String screen, Proto out, int result) {
        out.number(7, result).number(8, NORMAL_CAST).number(9, 1).text(10, screen);
        return UCarFrame.encode(UCarFrame.RESPONSE, UCarFrame.AUTH, 2, request.sequence(), out.encode());
    }

    private void remember(String id, byte[] auth) throws IOException {
        phones.remove(id);
        while (phones.size() >= MAX_PHONES) phones.remove(phones.keySet().iterator().next());
        phones.put(id, auth);
        save();
    }

    private void load() throws IOException {
        byte[] bytes = new byte[(int) Math.min(store.length(), 65536)];
        try (DataInputStream file = new DataInputStream(new FileInputStream(store))) {
            file.readFully(bytes);
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readInt() != FORMAT) throw new IOException("Unknown CarLink pairing file");
            pin = in.readUTF();
            KeyFactory keys = KeyFactory.getInstance("EC");
            identity = new KeyPair(keys.generatePublic(new X509EncodedKeySpec(blob(in))),
                    keys.generatePrivate(new PKCS8EncodedKeySpec(blob(in))));
            for (int left = in.readInt(); left > 0; left--) phones.put(in.readUTF(), blob(in));
        } catch (GeneralSecurityException error) {
            throw new IOException("CarLink pairing file is damaged", error);
        }
    }

    private static byte[] blob(DataInputStream in) throws IOException {
        byte[] value = new byte[in.readUnsignedShort()];
        in.readFully(value);
        return value;
    }

    private void save() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(FORMAT);
        out.writeUTF(pin);
        blob(out, identity.getPublic().getEncoded());
        blob(out, identity.getPrivate().getEncoded());
        out.writeInt(phones.size());
        for (Map.Entry<String, byte[]> phone : phones.entrySet()) {
            out.writeUTF(phone.getKey());
            blob(out, phone.getValue());
        }
        File next = new File(store.getPath() + ".new");
        try (FileOutputStream file = new FileOutputStream(next)) {
            bytes.writeTo(file);
            file.getFD().sync();
        }
        if (!next.renameTo(store)) throw new IOException("CarLink pairing could not be saved");
    }

    private static void blob(DataOutputStream out, byte[] value) throws IOException {
        out.writeShort(value.length);
        out.write(value);
    }

    /** HKDF-SHA256 with one output block, cut to an AES-128 key. */
    private static byte[] sessionKey(byte[] secret, byte[] salt) {
        byte[] info = "session_key".getBytes(StandardCharsets.US_ASCII);
        return Arrays.copyOf(hmac(hmac(salt, secret), info, new byte[]{1}), 16);
    }

    private static byte[] hmac(byte[] key, byte[]... parts) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            for (byte[] part : parts) mac.update(part);
            return mac.doFinal();
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", error);
        }
    }

    private static byte[] sha256(byte[]... parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (byte[] part : parts) digest.update(part);
            return digest.digest();
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static byte[] point(PublicKey key) {
        ECPoint point = ((ECPublicKey) key).getW();
        byte[] out = new byte[POINT];
        coordinate(point.getAffineX(), out, 32);
        coordinate(point.getAffineY(), out, 64);
        return out;
    }

    private static void coordinate(BigInteger value, byte[] out, int end) {
        byte[] bytes = value.toByteArray();
        int count = Math.min(32, bytes.length);
        System.arraycopy(bytes, bytes.length - count, out, end - count, count);
    }

    private PublicKey key(byte[] point) throws GeneralSecurityException {
        var curve = ((ECPublicKey) identity.getPublic()).getParams();
        BigInteger x = new BigInteger(1, Arrays.copyOf(point, 32));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(point, 32, POINT));
        BigInteger p = ((ECFieldFp) curve.getCurve().getField()).getP();
        BigInteger right = x.pow(3).add(curve.getCurve().getA().multiply(x)).add(curve.getCurve().getB()).mod(p);
        if (x.compareTo(p) >= 0 || y.compareTo(p) >= 0 || !y.pow(2).mod(p).equals(right))
            throw new GeneralSecurityException("Point is not on the curve");
        return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), curve));
    }
}
