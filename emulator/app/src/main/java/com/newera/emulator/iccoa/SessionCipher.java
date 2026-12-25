// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** The session envelope: IV size, IV, ciphertext size, AES-128-GCM ciphertext with its 16-byte tag. */
final class SessionCipher {
    private static final int IV = 12, TAG = 16;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    SessionCipher(byte[] key) {
        this.key = new SecretKeySpec(key, "AES");
    }

    byte[] seal(byte[] plain) {
        byte[] iv = new byte[IV];
        random.nextBytes(iv);
        try {
            byte[] sealed = cipher(Cipher.ENCRYPT_MODE, iv).doFinal(plain);
            return ByteBuffer.allocate(8 + IV + sealed.length).putInt(IV).put(iv).putInt(sealed.length).put(sealed).array();
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("AES-GCM is unavailable", error);
        }
    }

    byte[] open(byte[] envelope) throws IOException {
        ByteBuffer in = ByteBuffer.wrap(envelope);
        if (in.remaining() < 8 + IV + TAG) throw new IOException("Encrypted CarLink message is too short");
        int size = in.getInt();
        if (size < IV || size > 16) throw new IOException("Encrypted CarLink message has an invalid IV");
        byte[] iv = new byte[size];
        in.get(iv);
        if (in.remaining() < 4 || in.getInt() != in.remaining()) throw new IOException("Encrypted CarLink message has an invalid size");
        try {
            return cipher(Cipher.DECRYPT_MODE, iv).doFinal(envelope, in.position(), in.remaining());
        } catch (GeneralSecurityException error) {
            throw new IOException("CarLink message could not be decrypted", error);
        }
    }

    private Cipher cipher(int mode, byte[] iv) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG * 8, iv));
        return cipher;
    }
}
