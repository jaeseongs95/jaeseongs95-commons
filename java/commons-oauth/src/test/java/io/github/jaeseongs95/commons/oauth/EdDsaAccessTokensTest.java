// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.PublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.crypto.Ed25519;
import io.github.jaeseongs95.commons.crypto.Ed25519Jws;

/** An access token of the own server is taken only with exactly the header the server writes, a known key, and claims that hold now. */
@VeridgerKind("UNIT")
class EdDsaAccessTokensTest {

    private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
    private static final long SECOND = NOW.getEpochSecond();
    private static final String HEADER = "{\"alg\":\"EdDSA\",\"typ\":\"at+jwt\",\"kid\":\"k1\"}";

    private final KeyPair pair = Ed25519.generateKeyPair();
    private final EdDsaAccessTokens tokens = new EdDsaAccessTokens("at+jwt", 32, 4096, Duration.ofSeconds(60));

    private static String claims(long issued, long expires) {
        return "{\"iss\":\"issuer\",\"aud\":\"audience\",\"iat\":" + issued + ",\"exp\":" + expires + ",\"sub\":\"who\"}";
    }

    private static String good() {
        return claims(SECOND, SECOND + 600);
    }

    private String sign(String header, String payload) {
        return Ed25519Jws.sign(header.getBytes(StandardCharsets.UTF_8), payload.getBytes(StandardCharsets.UTF_8), pair.getPrivate());
    }

    private Optional<EdDsaAccessTokens.Verified> verify(String token) {
        return tokens.verify(token, "issuer", "audience", NOW, keyId -> "k1".equals(keyId) ? Optional.of(pair.getPublic()) : Optional.<PublicKey>empty());
    }

    // TODO-CASE A token with the exact header verifies in any member order, with its key id, times and claims.
    @Test
    void takesTheHeaderInAnyOrder() {
        assertThat(verify(sign(HEADER, good()))).hasValueSatisfying(verified -> {
            assertThat(verified.keyId()).isEqualTo("k1");
            assertThat(verified.issuedAt()).isEqualTo(NOW);
            assertThat(verified.expiresAt()).isEqualTo(NOW.plusSeconds(600));
            assertThat(verified.claims()).containsEntry("sub", "who");
            assertThat(verified.toString()).doesNotContain("who");
        });
        assertThat(verify(sign("{\"kid\":\"k1\",\"typ\":\"at+jwt\",\"alg\":\"EdDSA\"}", good()))).isPresent();
    }

    // TODO-CASE A header with another member, another value, a missing or unusable kid, a name twice or that is no object is refused.
    @Test
    void refusesEveryOtherHeader() {
        String base = "\"alg\":\"EdDSA\",\"typ\":\"at+jwt\",\"kid\":\"k1\"";
        List<String> headers = new java.util.ArrayList<>();
        for (String extra : List.of("\"crit\":[]", "\"jku\":\"u\"", "\"jwk\":{}", "\"x5u\":\"u\"", "\"x5c\":[]", "\"cty\":\"JWT\"", "\"b64\":false",
                "\"kid\":\"k1\"", "\"alg\":\"EdDSA\"")) {
            headers.add("{" + base + "," + extra + "}");
        }
        for (String alg : List.of("\"none\"", "\"HS256\"", "\"eddsa\"")) {
            headers.add("{\"alg\":" + alg + ",\"typ\":\"at+jwt\",\"kid\":\"k1\"}");
        }
        headers.add("{\"typ\":\"at+jwt\",\"kid\":\"k1\"}");
        for (String typ : List.of("\"JWT\"", "null")) {
            headers.add("{\"alg\":\"EdDSA\",\"typ\":" + typ + ",\"kid\":\"k1\"}");
        }
        headers.add("{\"alg\":\"EdDSA\",\"kid\":\"k1\"}");
        headers.add("{\"alg\":\"EdDSA\",\"typ\":\"at+jwt\"}");
        for (String kid : List.of("\"\"", "\" \"", "\"" + "k".repeat(33) + "\"", "[\"k1\"]", "\"unknown\"")) {
            headers.add("{\"alg\":\"EdDSA\",\"typ\":\"at+jwt\",\"kid\":" + kid + "}");
        }
        headers.add("[]");
        headers.add("null");
        headers.add("not json");
        for (String header : headers) {
            assertThat(verify(sign(header, good()))).as(header).isEmpty();
        }
        assertThat(verify("not-a-jws")).isEmpty();
        assertThat(tokens.verify(null, "issuer", "audience", NOW, _ -> Optional.of(pair.getPublic()))).isEmpty();
    }

    // TODO-CASE Another issuer or audience, times outside the clock skew, a name twice and a payload that is no object are refused.
    @Test
    void refusesWrongClaims() {
        List<String> refused = List.of(claims(SECOND, SECOND + 600).replace("\"issuer\"", "\"other\""),
                claims(SECOND, SECOND + 600).replace("\"audience\"", "\"other\""), claims(SECOND - 600, SECOND - 60), claims(SECOND + 61, SECOND + 600),
                claims(SECOND, SECOND - 1), claims(SECOND, SECOND), "{\"iss\":\"issuer\",\"aud\":\"audience\",\"exp\":" + (SECOND + 60) + "}",
                "{\"iss\":\"issuer\",\"aud\":\"audience\",\"iat\":" + SECOND + "}", good().replace("\"sub\":\"who\"", "\"sub\":\"a\",\"sub\":\"b\""), "null",
                "[1]", "[]", "[" + good() + "]", "\"\"", "\"text\"", "7", "true", good().substring(0, 20));
        for (String payload : refused) {
            assertThat(verify(sign(HEADER, payload))).as(payload).isEmpty();
        }
        assertThat(verify(sign(HEADER, claims(SECOND + 60, SECOND + 600)))).isPresent();
        assertThat(verify(sign(HEADER, claims(SECOND - 600, SECOND - 59)))).isPresent();
    }

    // TODO-CASE A token signed by another key, or whose key cannot be used, is refused.
    @Test
    void refusesAnotherKey() {
        String token = sign(HEADER, good());
        assertThat(tokens.verify(token, "issuer", "audience", NOW, _ -> Optional.of(Ed25519.generateKeyPair().getPublic()))).isEmpty();
        assertThat(tokens.verify(token, "issuer", "audience", NOW, _ -> Optional.of(SignedTokens.RSA.getPublic()))).isEmpty();
        assertThat(tokens.verify(token, "issuer", "audience", NOW, _ -> Optional.empty())).isEmpty();
    }
}
