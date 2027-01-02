// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import java.nio.charset.StandardCharsets;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.util.Base64URL;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.base.VisibleText;

/**
 * Verifies a signed JWT that an issuer outside this program made, in two steps: {@link #parse} reads it without trusting it, so that the caller can look up whether it trusts the
 * issuer, and {@link #verify} checks it. Only {@code RS256} with a key of at least 2048 bits and {@code ES256} are taken. Every part must be unpadded canonical base64url, the header
 * and the payload must be UTF-8 JSON objects with no name twice, and a header with a {@code crit} member is refused, because no extension is understood here (RFC 7515, 4.1.11).
 *
 * <p>The replay identifier of a token is the SHA-256 of {@code jti:} and its {@code jti}, or, without a visible one, of {@code tok:} and its signing input (the header and payload
 * parts). It does not depend on the signature, of which more than one can be valid for the same content.
 */
public final class ExternalJwtVerifier {

    private static final int MIN_RSA_BITS = 2048;
    private static final int ES256_SIGNATURE_BYTES = 64;
    private static final int P256_BITS = 256;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    /** The algorithms that are taken. */
    public enum Algorithm {
        /** RSASSA-PKCS1-v1_5 with SHA-256. */
        RS256,
        /** ECDSA on P-256 with SHA-256. */
        ES256
    }

    /**
     * The bounds of a token.
     *
     * @param maxTokenChars the longest text that is read
     * @param maxLifetime the longest time from {@code iat} to {@code exp}
     * @param clockSkew how far the clock of the issuer may be off; zero for none
     */
    public record Limits(int maxTokenChars, Duration maxLifetime, Duration clockSkew) {
        /** Refuses values that no token can meet. */
        public Limits {
            if (maxTokenChars < 1 || maxLifetime.isNegative() || maxLifetime.isZero() || clockSkew.isNegative()) {
                throw new IllegalArgumentException("maxTokenChars and maxLifetime must be positive and clockSkew not negative");
            }
        }
    }

    /** A token that was read and not verified: nothing of it can be trusted. */
    public static final class Parsed {
        private final Algorithm algorithm;
        private final @Nullable String keyId;
        private final Map<String, Object> claims;
        private final String signingInput;
        private final String signature;

        private Parsed(Algorithm algorithm, @Nullable String keyId, Map<String, Object> claims, String signingInput, String signature) {
            this.algorithm = algorithm;
            this.keyId = keyId;
            this.claims = claims;
            this.signingInput = signingInput;
            this.signature = signature;
        }

        /**
         * The algorithm of the header.
         *
         * @return the algorithm
         */
        public Algorithm algorithm() {
            return algorithm;
        }

        /**
         * The key that the header names.
         *
         * @return the {@code kid}, or null
         */
        public @Nullable String keyId() {
            return keyId;
        }

        /**
         * The issuer that the payload claims.
         *
         * @return the {@code iss} text, or null
         */
        public @Nullable String issuer() {
            return claims.get("iss") instanceof String issuer ? issuer : null;
        }

        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Parsed that && signingInput.equals(that.signingInput) && signature.equals(that.signature);
        }

        @Override
        public int hashCode() {
            return 31 * signingInput.hashCode() + signature.hashCode();
        }

        @Override
        public String toString() {
            return "Parsed[algorithm=" + algorithm + ", keyId=" + keyId + "]";
        }
    }

    /**
     * A verified token. Its text form names no claim.
     *
     * @param subject the {@code sub}
     * @param replayIdentifier identifies this token for a caller that takes each one once, 64 hexadecimal digits
     * @param expiresAt the {@code exp}
     * @param claims every claim of the payload
     */
    public record Verified(String subject, String replayIdentifier, Instant expiresAt, Map<String, Object> claims) {
        @Override
        public String toString() {
            return "Verified[expiresAt=" + expiresAt + "]";
        }
    }

    private final Limits limits;
    private final Clock clock;

    /**
     * A verifier.
     *
     * @param limits the bounds of a token
     * @param clock the present time
     */
    public ExternalJwtVerifier(Limits limits, Clock clock) {
        this.limits = Objects.requireNonNull(limits, "limits");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Reads a token without verifying it. White space and invisible characters around it are left out.
     *
     * @param token the text, or null
     * @return the token, or empty when it is not a well-formed token of a taken algorithm
     */
    public Optional<Parsed> parse(@Nullable String token) {
        if (token == null || token.length() > limits.maxTokenChars()) {
            return Optional.empty();
        }
        String text = VisibleText.stripEdges(token);
        String[] parts = text.split("\\.", -1);
        if (parts.length != 3) {
            return Optional.empty();
        }
        Optional<byte[]> header = canonical(parts[0]);
        Optional<byte[]> payload = canonical(parts[1]);
        if (header.isEmpty() || payload.isEmpty() || canonical(parts[2]).isEmpty()) {
            return Optional.empty();
        }
        Optional<Map<String, Object>> members = JsonObjects.read(header.get());
        Optional<Map<String, Object>> claims = JsonObjects.read(payload.get());
        if (members.isEmpty() || claims.isEmpty() || members.get().containsKey("crit")) {
            return Optional.empty();
        }
        Object keyId = members.get().get("kid");
        if (keyId != null && !(keyId instanceof String)) {
            return Optional.empty();
        }
        Object name = members.get().get("alg");
        for (Algorithm algorithm : Algorithm.values()) {
            if (algorithm.name().equals(name)) {
                return Optional.of(new Parsed(algorithm, (String) keyId, claims.get(), parts[0] + "." + parts[1], parts[2]));
            }
        }
        return Optional.empty();
    }

    /**
     * Checks a token: the issuer is exactly {@code issuer}; {@code aud} is {@code audience} or a list that holds it; {@code exp} and {@code iat} are whole numbers, {@code exp} is
     * after {@code iat} by at most the lifetime, and the present time is within both and an {@code nbf}, each with the clock skew; {@code sub} is visible text; the caller accepts
     * the claims; and a key of the issuer verifies the signature. The keys are asked for only when everything before holds.
     *
     * @param token the token
     * @param issuer the issuer that the caller trusts
     * @param audience the audience that the token must be for
     * @param accepted the claim rules of the caller
     * @param keys gives the keys of the issuer for the {@code kid} of the token (which can be null)
     * @return the verified token, or empty when a check fails
     */
    public Optional<Verified> verify(Parsed token, String issuer, String audience, Predicate<Map<String, Object>> accepted,
            Function<@Nullable String, List<VerificationKey>> keys) {
        Objects.requireNonNull(issuer, "issuer");
        Objects.requireNonNull(audience, "audience");
        Map<String, Object> claims = token.claims;
        if (!issuer.equals(claims.get("iss")) || !isFor(claims.get("aud"), audience)) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Duration skew = limits.clockSkew();
        Optional<Instant> expiry = time(claims.get("exp"));
        Optional<Instant> issuedAt = time(claims.get("iat"));
        if (expiry.isEmpty() || issuedAt.isEmpty()) {
            return Optional.empty();
        }
        Instant exp = expiry.get();
        Instant iat = issuedAt.get();
        if (!exp.isAfter(iat) || Duration.between(iat, exp).compareTo(limits.maxLifetime()) > 0 || now.isAfter(exp.plus(skew)) || iat.isAfter(now.plus(skew))) {
            return Optional.empty();
        }
        Object notBefore = claims.get("nbf");
        if (notBefore != null) {
            Optional<Instant> nbf = time(notBefore);
            if (nbf.isEmpty() || nbf.get().isAfter(now.plus(skew))) {
                return Optional.empty();
            }
        }
        if (!(claims.get("sub") instanceof String subject) || !VisibleText.hasVisibleGlyph(subject) || !accepted.test(claims)
                || !signed(token, keys.apply(token.keyId))) {
            return Optional.empty();
        }
        String replayed = claims.get("jti") instanceof String jti && VisibleText.hasVisibleGlyph(jti) ? "jti:" + jti : "tok:" + token.signingInput;
        return Optional.of(new Verified(subject, Digests.sha256Hex(replayed), exp, claims));
    }

    /** A time claim: a whole number of seconds that stays a time with the clock skew added. */
    private Optional<Instant> time(@Nullable Object value) {
        if (!(value instanceof Integer || value instanceof Long)) {
            return Optional.empty();
        }
        long seconds = ((Number) value).longValue();
        if (seconds < Instant.MIN.getEpochSecond() || seconds > Instant.MAX.minus(limits.clockSkew()).getEpochSecond()) {
            return Optional.empty();
        }
        return Optional.of(Instant.ofEpochSecond(seconds));
    }

    private static boolean isFor(@Nullable Object claim, String audience) {
        return audience.equals(claim) || claim instanceof List<?> list && list.contains(audience);
    }

    private static boolean signed(Parsed token, List<VerificationKey> keys) {
        byte[] input = token.signingInput.getBytes(StandardCharsets.US_ASCII);
        for (VerificationKey key : keys) {
            if (VisibleText.hasVisibleGlyph(token.keyId) && key.keyId() != null && !Objects.equals(token.keyId, key.keyId())) {
                continue;
            }
            if (VisibleText.hasVisibleGlyph(key.algorithm()) && !token.algorithm.name().equals(key.algorithm())) {
                continue;
            }
            if (verifies(token, key, input)) {
                return true;
            }
        }
        return false;
    }

    private static boolean verifies(Parsed token, VerificationKey key, byte[] input) {
        try {
            JWSVerifier verifier;
            JWSAlgorithm algorithm;
            if (token.algorithm == Algorithm.RS256) {
                if (!(key.publicKey() instanceof RSAPublicKey rsa) || rsa.getModulus().bitLength() < MIN_RSA_BITS) {
                    return false;
                }
                verifier = new RSASSAVerifier(rsa);
                algorithm = JWSAlgorithm.RS256;
            } else {
                if (!(key.publicKey() instanceof ECPublicKey ec) || ec.getParams().getCurve().getField().getFieldSize() != P256_BITS
                        || Base64.getUrlDecoder().decode(token.signature).length != ES256_SIGNATURE_BYTES) {
                    return false;
                }
                verifier = new ECDSAVerifier(ec);
                algorithm = JWSAlgorithm.ES256;
            }
            return verifier.verify(new JWSHeader(algorithm), input, new Base64URL(token.signature));
        } catch (JOSEException unverifiable) {
            return false;
        }
    }

    /** The bytes of a part in unpadded base64url whose unused bits are zero, so that no content has two texts. */
    private static Optional<byte[]> canonical(String part) {
        if (part.isEmpty() || part.indexOf('=') >= 0) {
            return Optional.empty();
        }
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(part);
            return ENCODER.encodeToString(bytes).equals(part) ? Optional.of(bytes) : Optional.empty();
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }
}
