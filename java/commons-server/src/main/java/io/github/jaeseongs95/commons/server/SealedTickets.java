// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.function.ToLongFunction;

import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import io.github.jaeseongs95.commons.base.Digests;

/**
 * Tickets that carry their own claims and end at a time the claims name, {@code base64url(JSON).base64url(HMAC-SHA256)}, sealed with a key that is made at random for this instance and never
 * leaves the process. Each instance has its own key, so a ticket of one use never verifies as another, and a restart ends every open ticket.
 *
 * <p>A ticket opens only in the one text that {@link #seal} writes: both parts must be canonical base64url (no padding, no spare bits in the last character), so no second text of the
 * same bytes passes for it.
 *
 * <p>Needs {@code tools.jackson.core:jackson-databind}, which this module does not bring.
 */
@Slf4j
public final class SealedTickets {
    private static final int KEY_BYTES = 32;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final byte[] key = new byte[KEY_BYTES];
    private final Clock clock;
    private final JsonMapper json;
    private final int maxLength;

    /**
     * Creates tickets with a fresh key.
     *
     * @param clock tells whether a ticket has ended
     * @param json writes and reads the claims
     * @param random the cryptographic random generator that makes the key
     * @param maxLength the longest ticket text, in characters, for sealing and opening; at least 1
     * @throws NullPointerException when an argument is null
     * @throws IllegalArgumentException when {@code maxLength} is less than 1
     */
    public SealedTickets(Clock clock, JsonMapper json, SecureRandom random, int maxLength) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.json = Objects.requireNonNull(json, "json");
        Objects.requireNonNull(random, "random");
        if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be at least 1: " + maxLength);
        }
        this.maxLength = maxLength;
        random.nextBytes(key);
    }

    /**
     * Seals {@code claims} into a ticket. When the ticket ends is a part of the claims, which {@link #open} asks for.
     *
     * @param claims what the ticket says, written as JSON
     * @return the ticket text
     * @throws NullPointerException when {@code claims} is null
     * @throws IllegalArgumentException when the ticket would be longer than {@code maxLength}
     * @throws JacksonException when {@code claims} cannot be written as JSON
     */
    public String seal(Object claims) {
        Objects.requireNonNull(claims, "claims");
        byte[] payload = json.writeValueAsBytes(claims);
        String ticket = ENCODER.encodeToString(payload) + "." + ENCODER.encodeToString(Digests.hmacSha256(key, payload));
        if (ticket.length() > maxLength) {
            throw new IllegalArgumentException("The ticket would be longer than " + maxLength + " characters: " + ticket.length());
        }
        return ticket;
    }

    /**
     * The claims of a ticket that this instance sealed and that has not ended; empty for anything else, also for claims that are no {@code type}.
     *
     * @param <T> the type of the claims
     * @param ticket the ticket text, or null
     * @param type the type of the claims
     * @param expiresAtEpochSecond the end of the claims in seconds since the epoch; from that second on the ticket is over
     * @return the claims, or empty
     * @throws NullPointerException when {@code type} or {@code expiresAtEpochSecond} is null
     */
    public <T> Optional<T> open(@Nullable String ticket, Class<T> type, ToLongFunction<T> expiresAtEpochSecond) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(expiresAtEpochSecond, "expiresAtEpochSecond");
        return payload(ticket).flatMap(payload -> claims(payload, type))
                .filter(claims -> clock.instant().getEpochSecond() < expiresAtEpochSecond.applyAsLong(claims));
    }

    /** The signed bytes of a ticket in its canonical text; empty otherwise. */
    private Optional<byte[]> payload(@Nullable String ticket) {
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

    private <T> Optional<T> claims(byte[] payload, Class<T> type) {
        try {
            return optional(json.readValue(payload, type));
        } catch (JacksonException otherShape) {
            LOG.debug("A ticket whose claims are not of the asked type is none of that use", otherShape);
            return Optional.empty();
        }
    }

    /** The claims that were read: Jackson reads the JSON literal {@code null} as {@code null}. */
    private static <T> Optional<T> optional(@Nullable T claims) {
        return Optional.ofNullable(claims);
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
