// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.security.PublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.VisibleText;
import io.github.jaeseongs95.commons.crypto.Ed25519;
import io.github.jaeseongs95.commons.crypto.Ed25519Jws;
import io.github.jaeseongs95.commons.crypto.JwsException;

/**
 * Verifies the {@code EdDSA} access tokens that a server issued itself. The header must be exactly what the server writes: the string members {@code alg} ({@code EdDSA}),
 * {@code typ} and {@code kid}, and no other member, so that no {@code crit} extension and no key of the token ({@code jku}, {@code jwk}, {@code x5u}, {@code x5c}) is ever accepted.
 * The payload must be a JSON object with no name twice.
 */
public final class EdDsaAccessTokens {

    private static final Set<String> HEADER_MEMBERS = Set.of("alg", "typ", "kid");

    private final String type;
    private final int maxKeyIdLength;
    private final int maxTokenChars;
    private final Duration clockSkew;
    private final PublicKey unknownKey = Ed25519.generateKeyPair().getPublic();

    /**
     * A verifier of the tokens of one type.
     *
     * @param type the {@code typ} of the header, such as {@code at+jwt}
     * @param maxKeyIdLength the longest {@code kid}
     * @param maxTokenChars the longest token
     * @param clockSkew how far the clock of the issuing host may be off; zero for none
     * @throws IllegalArgumentException when a value is not positive (the skew: negative)
     */
    public EdDsaAccessTokens(String type, int maxKeyIdLength, int maxTokenChars, Duration clockSkew) {
        this.type = Objects.requireNonNull(type, "type");
        if (type.isBlank() || maxKeyIdLength < 1 || maxTokenChars < 1 || clockSkew.isNegative()) {
            throw new IllegalArgumentException("the type must not be blank, the lengths must be positive and clockSkew not negative");
        }
        this.maxKeyIdLength = maxKeyIdLength;
        this.maxTokenChars = maxTokenChars;
        this.clockSkew = clockSkew;
    }

    /**
     * A verified token. Its text form names no claim.
     *
     * @param keyId the key that verified it
     * @param issuedAt the {@code iat}
     * @param expiresAt the {@code exp}
     * @param claims every claim of the payload
     */
    public record Verified(String keyId, Instant issuedAt, Instant expiresAt, Map<String, Object> claims) {
        @Override
        public String toString() {
            return "Verified[keyId=" + keyId + "]";
        }
    }

    /**
     * Verifies a token: its signature, {@code iss} and {@code aud} exactly, {@code exp} after {@code iat}, and the present time within both with the clock skew. What else the
     * claims must say is the caller's to check.
     *
     * @param token the token
     * @param issuer the expected issuer
     * @param audience the expected audience
     * @param now the present time
     * @param keys the key of a {@code kid} that may verify now; nothing for an unknown or ended one, for which a signature is verified all the same, so that the time of a
     *        refusal does not tell which key ids exist
     * @return the token, or empty on any mismatch
     */
    public Optional<Verified> verify(@Nullable String token, String issuer, String audience, Instant now, Function<String, Optional<PublicKey>> keys) {
        Objects.requireNonNull(issuer, "issuer");
        Objects.requireNonNull(audience, "audience");
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(keys, "keys");
        if (token == null || !Ed25519Jws.looksLikeCompactJws(token, maxTokenChars)) {
            return Optional.empty();
        }
        AtomicReference<String> found = new AtomicReference<>();
        Ed25519Jws.Verified verified;
        try {
            verified = Ed25519Jws.verify(token, maxTokenChars, header -> {
                Optional<String> keyId = keyId(header);
                if (keyId.isEmpty()) {
                    return null;
                }
                Optional<PublicKey> key = keys.apply(keyId.get());
                if (key.isEmpty()) {
                    return unknownKey;
                }
                found.set(keyId.get());
                return key.get();
            });
        } catch (JwsException rejected) {
            return Optional.empty();
        }
        String keyId = found.get();
        Optional<Map<String, Object>> payload = JsonObjects.read(verified.payloadBytes());
        if (keyId == null || payload.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> claims = payload.get();
        if (!issuer.equals(claims.get("iss")) || !audience.equals(claims.get("aud")) || !(claims.get("iat") instanceof Integer || claims.get("iat") instanceof Long)
                || !(claims.get("exp") instanceof Integer || claims.get("exp") instanceof Long)) {
            return Optional.empty();
        }
        long iat = ((Number) claims.get("iat")).longValue();
        long exp = ((Number) claims.get("exp")).longValue();
        long present = now.getEpochSecond();
        if (exp <= iat || exp <= present - clockSkew.toSeconds() || iat > present + clockSkew.toSeconds() || iat < Instant.MIN.getEpochSecond()
                || exp > Instant.MAX.getEpochSecond()) {
            return Optional.empty();
        }
        return Optional.of(new Verified(keyId, Instant.ofEpochSecond(iat), Instant.ofEpochSecond(exp), claims));
    }

    private Optional<String> keyId(byte[] header) {
        return JsonObjects.read(header)
                .filter(members -> HEADER_MEMBERS.equals(members.keySet()) && "EdDSA".equals(members.get("alg")) && type.equals(members.get("typ")))
                .map(members -> members.get("kid") instanceof String kid ? kid : "")
                .filter(kid -> VisibleText.hasVisibleGlyph(kid) && kid.length() <= maxKeyIdLength);
    }
}
