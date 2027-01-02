// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Digests;

/**
 * Tickets that carry their own content, {@code base64url(payload).base64url(HMAC-SHA256)}, sealed with a key that is made at random for this instance and never leaves the process. Each
 * instance has its own key, so a ticket of one use never verifies as another, and a restart ends every open ticket. What the payload says, and when it ends, is the caller's.
 *
 * <p>A ticket opens only in the one text that {@link #seal} writes: both parts must be canonical base64url (no padding, no spare bits in the last character), so no second text of the
 * same bytes passes for it.
 */
@Slf4j
public final class SealedTickets {
    private static final int KEY_BYTES = 32;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final byte[] key = new byte[KEY_BYTES];
    private final int maxLength;

    /**
     * Creates tickets with a fresh key.
     *
     * @param random the cryptographic random generator that makes the key
     * @param maxLength the longest ticket text, in characters; at least 1
     * @throws NullPointerException when {@code random} is null
     * @throws IllegalArgumentException when {@code maxLength} is less than 1
     */
    public SealedTickets(SecureRandom random, int maxLength) {
        Objects.requireNonNull(random, "random");
        if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be at least 1: " + maxLength);
        }
        this.maxLength = maxLength;
        random.nextBytes(key);
    }

    /**
     * Seals {@code payload} into a ticket.
     *
     * @param payload the non-empty content
     * @return the ticket text
     * @throws NullPointerException when {@code payload} is null
     * @throws IllegalArgumentException when {@code payload} is empty or the ticket would be longer than {@code maxLength}
     */
    public String seal(byte[] payload) {
        Objects.requireNonNull(payload, "payload");
        if (payload.length == 0) {
            throw new IllegalArgumentException("payload must not be empty");
        }
        String ticket = ENCODER.encodeToString(payload) + "." + ENCODER.encodeToString(Digests.hmacSha256(key, payload));
        if (ticket.length() > maxLength) {
            throw new IllegalArgumentException("The ticket would be longer than " + maxLength + " characters: " + ticket.length());
        }
        return ticket;
    }

    /**
     * The content of a ticket that this instance sealed; empty for anything else.
     *
     * @param ticket the ticket text, or null
     * @return the content, or empty
     */
    public Optional<byte[]> open(@Nullable String ticket) {
        if (ticket == null || ticket.length() > maxLength) {
            return Optional.empty();
        }
        int split = ticket.indexOf('.');
        if (split < 1) {
            return Optional.empty();
        }
        Optional<byte[]> payload = canonical(ticket.substring(0, split));
        Optional<byte[]> presented = canonical(ticket.substring(split + 1));
        if (payload.isEmpty() || presented.isEmpty() || !MessageDigest.isEqual(Digests.hmacSha256(key, payload.orElseThrow()), presented.orElseThrow())) {
            return Optional.empty();
        }
        return payload;
    }

    /** The bytes of {@code part} when it is their canonical base64url text; empty otherwise. */
    private static Optional<byte[]> canonical(String part) {
        byte[] bytes;
        try {
            bytes = Base64.getUrlDecoder().decode(part);
        } catch (IllegalArgumentException notBase64) {
            LOG.debug("A ticket that is no Base64 text is none of this server's", notBase64);
            return Optional.empty();
        }
        return part.equals(ENCODER.encodeToString(bytes)) ? Optional.of(bytes) : Optional.empty();
    }
}
