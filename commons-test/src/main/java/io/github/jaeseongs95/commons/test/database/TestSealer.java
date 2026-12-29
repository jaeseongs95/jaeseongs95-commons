// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.crypto.SealedValue;
import io.github.jaeseongs95.commons.crypto.SecretName;
import io.github.jaeseongs95.commons.crypto.SecretSealException;
import io.github.jaeseongs95.commons.crypto.SecretSealer;

/**
 * A sealer for tests that have no key store: AES-256-GCM with a random IV per value and the name and the data as additional data, with one fixed key, so
 * a value opens only under the name and data it was sealed with (the contract of {@link SecretSealer}). The stored text is not the form of any product's sealer.
 * All sealers of this class open each other's values, so what one test context sealed in a shared database is opened by the next.
 */
public final class TestSealer implements SecretSealer {
    /** The two codes of a failure of a sealer. */
    private enum Refusal {
        SECRET_KEY_UNAVAILABLE, SECRET_UNREADABLE;

        SecretSealException failure(@Nullable Throwable cause) {
            return new SecretSealException(name(), cause);
        }
    }

    private final byte[] key = "commons-test-run-sealer-key-0001".getBytes(StandardCharsets.US_ASCII);
    private final SecureRandom random = new SecureRandom();

    @Override
    public SealedValue seal(SecretName name, byte[] plaintext, Map<String, String> aad) {
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            cipher.updateAAD(additionalData(name, aad));
            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            return new SealedValue("t1." + encoder.encodeToString(iv) + "." + encoder.encodeToString(cipher.doFinal(plaintext)));
        } catch (GeneralSecurityException cause) {
            throw Refusal.SECRET_KEY_UNAVAILABLE.failure(cause);
        }
    }

    @Override
    public byte[] open(SealedValue sealed, SecretName name, Map<String, String> aad) {
        try {
            String[] parts = sealed.text().split("\\.", -1);
            if (parts.length != 3) {
                throw Refusal.SECRET_UNREADABLE.failure(null);
            }
            Base64.Decoder decoder = Base64.getUrlDecoder();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, decoder.decode(parts[1])));
            cipher.updateAAD(additionalData(name, aad));
            return cipher.doFinal(decoder.decode(parts[2]));
        } catch (GeneralSecurityException | IllegalArgumentException cause) {
            throw Refusal.SECRET_UNREADABLE.failure(cause);
        }
    }

    private static byte[] additionalData(SecretName name, Map<String, String> aad) {
        StringBuilder text = new StringBuilder(name.value());
        for (Map.Entry<String, String> entry : new TreeMap<>(aad).entrySet()) {
            text.append('\u0000').append(entry.getKey()).append('\u0000').append(entry.getValue());
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }
}
