// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

import lombok.extern.slf4j.Slf4j;

import io.github.jaeseongs95.commons.base.Digests;

/**
 * One-time challenges that need no stored state until they are used: a random nonce, the time it ends and the purpose, sealed with a key of this process (HMAC-SHA256). A restart ends every
 * challenge that is open. A challenge is used once: {@link #consume} gives it to the caller only when the caller's record of first uses takes it.
 */
@Slf4j
public final class Challenges {
    private static final int NONCE = 16;
    private static final int MAC = 32;
    /** The length of the one text of a challenge: the base64url of the sealed bytes, without padding. */
    private static final int TEXT_LENGTH = (NONCE + Long.BYTES + MAC) * 4 / 3 + 1;

    private final byte[] key = new byte[MAC];
    private final SecureRandom random;
    private final Clock clock;
    private final Duration lifetime;

    /**
     * Creates a stateless challenge issuer and verifier with a fresh process-local HMAC key backed by a default {@link SecureRandom}.
     *
     * @param clock the clock used to stamp and validate challenge expiration
     * @param lifetime how long an issued challenge remains valid; at least one second, and counted in whole seconds
     * @throws NullPointerException when {@code clock} or {@code lifetime} is null
     * @throws IllegalArgumentException when {@code lifetime} is shorter than one second
     */
    public Challenges(Clock clock, Duration lifetime) {
        this(clock, lifetime, new SecureRandom());
    }

    /**
     * Creates a stateless challenge issuer and verifier with a fresh process-local HMAC key generated from {@code random}.
     *
     * @param clock the clock used to stamp and validate challenge expiration
     * @param lifetime how long an issued challenge remains valid; at least one second, and counted in whole seconds
     * @param random the cryptographic random generator used for the HMAC key and challenge nonces
     * @throws NullPointerException when {@code clock}, {@code lifetime}, or {@code random} is null
     * @throws IllegalArgumentException when {@code lifetime} is shorter than one second
     */
    public Challenges(Clock clock, Duration lifetime, SecureRandom random) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
        // The end is kept in whole seconds: a shorter life would end some challenges before they are read.
        if (lifetime.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("Challenge lifetime is at least one second: " + lifetime);
        }
        this.random = Objects.requireNonNull(random, "random");
        this.random.nextBytes(key);
    }

    /**
     * What the server knows of a challenge it made.
     *
     * @param nonceHash lowercase hex SHA-256 hash of the challenge's random nonce
     * @param expiresAt the instant (whole seconds) at which the challenge expires
     */
    public record Challenge(String nonceHash, Instant expiresAt) {
    }

    /**
     * Issues a new URL-safe Base64 challenge bound to {@code purpose}.
     *
     * @param purpose domain separator binding the challenge to a single operation
     * @return the sealed challenge token
     * @throws NullPointerException when {@code purpose} is null
     */
    public String issue(String purpose) {
        Objects.requireNonNull(purpose, "purpose");
        byte[] nonce = new byte[NONCE];
        random.nextBytes(nonce);
        byte[] body = ByteBuffer.allocate(NONCE + Long.BYTES).put(nonce).putLong(clock.instant().plus(lifetime).getEpochSecond()).array();
        byte[] sealed = ByteBuffer.allocate(body.length + MAC).put(body).put(mac(purpose, body)).array();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(sealed);
    }

    /**
     * Uses up the challenge: answers it when this process made it for {@code purpose}, it has not expired and {@code firstUse} takes it as not used before. What else the request has to
     * prove is best proven before this call, since a challenge that was taken is spent.
     *
     * @param text the encoded challenge text
     * @param purpose the expected purpose
     * @param firstUse asked only for a valid challenge: records {@link Challenge#nonceHash()} in one step and answers whether no record of it was there (a unique key, for one). It may
     *     forget a record after {@link Challenge#expiresAt()}. What it throws reaches the caller
     * @return the {@link Challenge}, or empty if invalid, altered, wrong purpose, expired or used before
     * @throws NullPointerException when an argument is null
     */
    public Optional<Challenge> consume(String text, String purpose, Predicate<Challenge> firstUse) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(firstUse, "firstUse");
        return read(text, purpose).filter(firstUse);
    }

    private Optional<Challenge> read(String text, String purpose) {
        // Judged before it is decoded, so that a long text costs nothing.
        if (text.length() != TEXT_LENGTH) {
            return Optional.empty();
        }
        byte[] sealed;
        try {
            sealed = Base64.getUrlDecoder().decode(text);
        } catch (IllegalArgumentException notBase64) {
            LOG.debug("A challenge that is no Base64 text is none of this server's", notBase64);
            return Optional.empty();
        }
        // Only the text that issue writes: the spare bits of the last character would give the same bytes a second text.
        if (sealed.length != NONCE + Long.BYTES + MAC || !Base64.getUrlEncoder().withoutPadding().encodeToString(sealed).equals(text)) {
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
        return Optional.of(new Challenge(Digests.sha256Hex(Arrays.copyOf(body, NONCE)), expiresAt));
    }

    private byte[] mac(String purpose, byte[] body) {
        return Digests.hmacSha256(key, purpose.getBytes(StandardCharsets.UTF_8), new byte[1], body);
    }
}
