// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.crypto.SealedValue;
import io.github.jaeseongs95.commons.crypto.SecretName;
import io.github.jaeseongs95.commons.crypto.SecretSealException;
import io.github.jaeseongs95.commons.crypto.SecretSealFailure;
import io.github.jaeseongs95.commons.crypto.SecretSealer;

/**
 * A sealer for tests that have no key store: AES-256-GCM with a random IV per value and the name and the data as additional data, with one fixed key, so
 * a value opens only under the name and data it was sealed with (the contract of {@link SecretSealer}). The stored text is not the form of any product's sealer.
 * All sealers of this class open each other's values, so what one test context sealed in a shared database is opened by the next.
 */
public final class TestSealer implements SecretSealer {
    private static final String FORMAT_TAG = "t1";
    private static final int IV_BYTES = 12;
    private static final int IV_ENCODED_LENGTH = 16;

    private final byte[] key = "commons-test-run-sealer-key-0001".getBytes(StandardCharsets.US_ASCII);
    private final SecureRandom random = new SecureRandom();

    /** Creates a test sealer backed by the shared fixed test key. */
    public TestSealer() {
    }

    @Override
    public SealedValue seal(SecretName name, byte[] plaintext, Map<String, String> aad) {
        Objects.requireNonNull(plaintext, "plaintext");
        byte[] additional = additionalData(name, aad);
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            cipher.updateAAD(additional);
            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            return new SealedValue(FORMAT_TAG + "." + encoder.encodeToString(iv) + "." + encoder.encodeToString(cipher.doFinal(plaintext)));
        } catch (GeneralSecurityException cause) {
            throw new SecretSealException(SecretSealFailure.SECRET_KEY_UNAVAILABLE, cause);
        }
    }

    @Override
    public byte[] open(SealedValue sealed, SecretName name, Map<String, String> aad) {
        Objects.requireNonNull(sealed, "sealed");
        byte[] additional = additionalData(name, aad);
        try {
            String[] parts = sealed.text().split("\\.", -1);
            if (parts.length != 3 || !FORMAT_TAG.equals(parts[0]) || parts[1].length() != IV_ENCODED_LENGTH) {
                throw new SecretSealException(SecretSealFailure.SECRET_UNREADABLE, null);
            }
            Base64.Decoder decoder = Base64.getUrlDecoder();
            byte[] iv = decoder.decode(parts[1]);
            if (iv.length != IV_BYTES) {
                throw new SecretSealException(SecretSealFailure.SECRET_UNREADABLE, null);
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            cipher.updateAAD(additional);
            return cipher.doFinal(decoder.decode(parts[2]));
        } catch (GeneralSecurityException | IllegalArgumentException cause) {
            throw new SecretSealException(SecretSealFailure.SECRET_UNREADABLE, cause);
        }
    }

    private static byte[] additionalData(SecretName name, Map<String, String> aad) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(aad, "aad");
        TreeMap<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, String> entry : aad.entrySet()) {
            sorted.put(requireAadText(entry.getKey()), requireAadText(entry.getValue()));
        }
        StringBuilder text = new StringBuilder(name.value());
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            text.append('\u0000').append(entry.getKey()).append('\u0000').append(entry.getValue());
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** A map can hand out {@code null} whatever its declared type says; that and a NUL, which separates the fields, are refused. */
    private static String requireAadText(@Nullable String text) {
        if (text == null || text.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException("AAD keys and values must be non-null and contain no NUL character");
        }
        return text;
    }
}
