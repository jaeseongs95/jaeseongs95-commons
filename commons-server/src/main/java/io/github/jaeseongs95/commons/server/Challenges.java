// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import lombok.extern.slf4j.Slf4j;

/**
 * One-time challenges that need no stored state until they are used: a random nonce, the time it ends and the purpose, sealed with a key of this process (HMAC-SHA256). A restart ends every
 * challenge that is open. That a challenge is used once is the caller's to keep: it records {@link Challenge#nonceHash()} and refuses a second record.
 */
@Slf4j
public final class Challenges {
    private static final int NONCE = 16;
    private static final int MAC = 32;
    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;
    private final Duration lifetime;

    public Challenges(Clock clock, Duration lifetime) {
        this.clock = clock;
        this.lifetime = lifetime;
        byte[] secret = new byte[MAC];
        random.nextBytes(secret);
        this.key = new SecretKeySpec(secret, ALGORITHM);
    }

    /** What the server knows of a challenge it made. */
    public record Challenge(String nonceHash, Instant expiresAt) {
    }

    public String issue(String purpose) {
        byte[] nonce = new byte[NONCE];
        random.nextBytes(nonce);
        byte[] body = ByteBuffer.allocate(NONCE + Long.BYTES).put(nonce).putLong(clock.instant().plus(lifetime).getEpochSecond()).array();
        byte[] sealed = ByteBuffer.allocate(body.length + MAC).put(body).put(mac(purpose, body)).array();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(sealed);
    }

    /** The challenge, when this process made it for this purpose and it has not ended; empty otherwise. */
    public Optional<Challenge> read(String text, String purpose) {
        byte[] sealed;
        try {
            sealed = Base64.getUrlDecoder().decode(text);
        } catch (IllegalArgumentException notBase64) {
            LOG.debug("A challenge that is no Base64 text is none of this server's", notBase64);
            return Optional.empty();
        }
        if (sealed.length != NONCE + Long.BYTES + MAC) {
            return Optional.empty();
        }
        byte[] body = Arrays.copyOf(sealed, NONCE + Long.BYTES);
        if (!MessageDigest.isEqual(mac(purpose, body), Arrays.copyOfRange(sealed, body.length, sealed.length))) {
            return Optional.empty();
        }
        Instant expiresAt = Instant.ofEpochSecond(ByteBuffer.wrap(body, NONCE, Long.BYTES).getLong());
        if (!clock.instant().isBefore(expiresAt)) {
            return Optional.empty();
        }
        return Optional.of(new Challenge(HexFormat.of().formatHex(sha256(Arrays.copyOf(body, NONCE))), expiresAt));
    }

    private byte[] mac(String purpose, byte[] body) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            mac.update(purpose.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) 0);
            return mac.doFinal(body);
        } catch (GeneralSecurityException missing) {
            throw new IllegalStateException("The Java runtime has no " + ALGORITHM + ".", missing);
        }
    }

    private static byte[] sha256(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (GeneralSecurityException missing) {
            throw new IllegalStateException("The Java runtime has no SHA-256.", missing);
        }
    }
}
