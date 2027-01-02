// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Digests;

/** A token from outside is taken only whole: its form, its algorithm, its times, its audience, its key and its replay identifier. */
@VeridgerKind("UNIT")
class ExternalJwtVerifierTest {

    private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
    private static final long SECOND = NOW.getEpochSecond();
    private static final String ISSUER = "https://issuer.example";
    private static final String AUDIENCE = "urn:audience";
    private static final String RS_HEADER = "{\"alg\":\"RS256\",\"kid\":\"r1\",\"typ\":\"JWT\"}";
    private static final String ES_HEADER = "{\"alg\":\"ES256\",\"kid\":\"e1\"}";
    private static final List<VerificationKey> KEYS = List.of(new VerificationKey("r1", "RS256", SignedTokens.RSA.getPublic()),
            new VerificationKey("e1", null, SignedTokens.EC.getPublic()));

    private final ExternalJwtVerifier verifier = new ExternalJwtVerifier(
            new ExternalJwtVerifier.Limits(16 * 1024, Duration.ofHours(1), Duration.ofSeconds(60)), Clock.fixed(NOW, ZoneOffset.UTC));

    private static String claims(String members) {
        return "{\"iss\":\"" + ISSUER + "\",\"aud\":\"" + AUDIENCE + "\",\"sub\":\"job\"" + members + "}";
    }

    private static String times(long issued, long expires) {
        return ",\"iat\":" + issued + ",\"exp\":" + expires;
    }

    private static String good() {
        return claims(times(SECOND, SECOND + 600));
    }

    private static String rs(String payload) {
        return SignedTokens.rs256(RS_HEADER, payload, SignedTokens.RSA.getPrivate());
    }

    private static String es(String payload) {
        return SignedTokens.es256(ES_HEADER, payload, SignedTokens.EC.getPrivate());
    }

    private Optional<ExternalJwtVerifier.Verified> verify(String token, List<VerificationKey> keys) {
        return verifier.parse(token).flatMap(parsed -> verifier.verify(parsed, ISSUER, AUDIENCE, _ -> true, _ -> keys));
    }

    private Optional<ExternalJwtVerifier.Verified> verify(String token) {
        return verify(token, KEYS);
    }

    // TODO-CASE An RS256 and an ES256 token verify, and the parsed form shows its issuer, key and algorithm only.
    @Test
    void takesBothAlgorithms() {
        assertThat(verify(rs(good()))).hasValueSatisfying(verified -> {
            assertThat(verified.subject()).isEqualTo("job");
            assertThat(verified.expiresAt()).isEqualTo(NOW.plusSeconds(600));
            assertThat(verified.claims()).containsEntry("iss", ISSUER);
            assertThat(verified.toString()).doesNotContain("job");
        });
        assertThat(verify(es(good()))).isPresent();
        ExternalJwtVerifier.Parsed parsed = verifier.parse(es(good())).orElseThrow();
        assertThat(parsed.issuer()).isEqualTo(ISSUER);
        assertThat(parsed.keyId()).isEqualTo("e1");
        assertThat(parsed.algorithm()).isEqualTo(ExternalJwtVerifier.Algorithm.ES256);
        assertThat(parsed.toString()).isEqualTo("Parsed[algorithm=ES256, keyId=e1]");
    }

    // TODO-CASE A header with crit is refused even with a good signature.
    @Test
    void aCriticalExtensionIsRefused() {
        String header = "{\"alg\":\"RS256\",\"kid\":\"r1\",\"crit\":[\"exp\"],\"exp\":1}";
        assertThat(verifier.parse(SignedTokens.rs256(header, good(), SignedTokens.RSA.getPrivate()))).isEmpty();
    }

    // TODO-CASE Without a jti the other valid signature of an ES256 token gives the same replay identifier, of the header and payload.
    @Test
    void theReplayIdentifierDoesNotDependOnTheSignature() {
        String token = es(good());
        String other = SignedTokens.otherSignature(token);
        assertThat(other).isNotEqualTo(token);

        String expected = Digests.sha256Hex("tok:" + token.substring(0, token.lastIndexOf('.')));
        assertThat(verify(token)).hasValueSatisfying(verified -> assertThat(verified.replayIdentifier()).isEqualTo(expected));
        assertThat(verify(other)).hasValueSatisfying(verified -> assertThat(verified.replayIdentifier()).isEqualTo(expected));
    }

    // TODO-CASE A visible jti names the replay identifier; a blank one does not.
    @Test
    void aVisibleJtiNamesTheReplayIdentifier() {
        assertThat(verify(rs(claims(times(SECOND, SECOND + 600) + ",\"jti\":\"once\""))))
                .hasValueSatisfying(verified -> assertThat(verified.replayIdentifier()).isEqualTo(Digests.sha256Hex("jti:once")));
        String blank = rs(claims(times(SECOND, SECOND + 600) + ",\"jti\":\"  \""));
        assertThat(verify(blank)).hasValueSatisfying(
                verified -> assertThat(verified.replayIdentifier()).isEqualTo(Digests.sha256Hex("tok:" + blank.substring(0, blank.lastIndexOf('.')))));
    }

    // TODO-CASE Text that is no canonical token of a taken algorithm, with UTF-8 objects and no name twice, is refused.
    @Test
    void refusesMalformedText() {
        String valid = rs(good());
        List<String> refused = List.of("", "   ", "x".repeat(16 * 1024 + 1), "no-dots", ".lead.dot", "one.dot", "a..c", valid + ".more", "a.b.", "!!.??.##",
                SignedTokens.input("null", good()) + ".AAAA", SignedTokens.input("{\"alg\":\"none\"}", good()) + ".AAAA",
                SignedTokens.input("{\"alg\":\"HS256\"}", good()) + ".AAAA", SignedTokens.input(RS_HEADER, "null") + ".AAAA",
                SignedTokens.input(RS_HEADER, "[]") + ".AAAA", SignedTokens.input("[]", good()) + ".AAAA", SignedTokens.input("{bad", good()) + ".AAAA",
                SignedTokens.input(RS_HEADER, "{bad") + ".AAAA", SignedTokens.input("{\"alg\":\"RS256\",\"kid\":7}", good()) + ".AAAA",
                SignedTokens.input("{\"alg\":\"RS256\",\"alg\":\"RS256\"}", good()) + ".AAAA",
                SignedTokens.input(RS_HEADER, "{\"sub\":\"a\",\"sub\":\"b\"}") + ".AAAA", SignedTokens.input(RS_HEADER, good() + "{}") + ".AAAA",
                latin1("{\"alg\":\"RS256\",\"kid\":\"\u00e9\"}") + "." + SignedTokens.URL.encodeToString("{}".getBytes(StandardCharsets.UTF_8)) + ".AAAA",
                SignedTokens.URL.encodeToString(RS_HEADER.getBytes(StandardCharsets.UTF_8)) + "." + latin1("{\"sub\":\"\u00e9\"}") + ".AAAA",
                valid + "=");
        for (String token : refused) {
            assertThat(verifier.parse(token)).as(token.length() > 200 ? token.substring(0, 200) : token).isEmpty();
        }
        assertThat(verifier.parse(null)).isEmpty();
        assertThat(verifier.parse("  " + valid + "  ")).isEqualTo(verifier.parse(valid)).isPresent();
    }

    private static String latin1(String text) {
        return SignedTokens.URL.encodeToString(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    // TODO-CASE A signature whose unused base64 bits are not zero is refused, so that a token has one text.
    @Test
    void refusesNonCanonicalBase64() {
        String token = es(good());
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        // 64 bytes are 86 characters whose last carries four unused bits
        char last = alphabet.charAt(alphabet.indexOf(token.charAt(token.length() - 1)) + 1);
        assertThat(verifier.parse(token.substring(0, token.length() - 1) + last)).isEmpty();
    }

    // TODO-CASE Issuer, audience, subject and the caller's rules are checked before a key is asked for.
    @Test
    void theClaimsAreCheckedBeforeTheKeys() {
        AtomicInteger asked = new AtomicInteger();
        String times = times(SECOND, SECOND + 600);
        List<String> refused = List.of("{\"iss\":7,\"aud\":\"" + AUDIENCE + "\",\"sub\":\"job\"" + times + "}",
                "{\"iss\":\"https://other.example\",\"aud\":\"" + AUDIENCE + "\",\"sub\":\"job\"" + times + "}",
                "{\"iss\":\"" + ISSUER + "\",\"aud\":\"urn:other\",\"sub\":\"job\"" + times + "}",
                "{\"iss\":\"" + ISSUER + "\",\"aud\":7,\"sub\":\"job\"" + times + "}", "{\"iss\":\"" + ISSUER + "\",\"aud\":[7],\"sub\":\"job\"" + times + "}",
                "{\"iss\":\"" + ISSUER + "\",\"sub\":\"job\"" + times + "}", "{\"iss\":\"" + ISSUER + "\",\"aud\":\"" + AUDIENCE + "\"" + times + "}",
                "{\"iss\":\"" + ISSUER + "\",\"aud\":\"" + AUDIENCE + "\",\"sub\":\" \"" + times + "}");
        for (String payload : refused) {
            assertThat(verifier.verify(verifier.parse(rs(payload)).orElseThrow(), ISSUER, AUDIENCE, _ -> true, _ -> {
                asked.incrementAndGet();
                return KEYS;
            })).as(payload).isEmpty();
        }
        assertThat(verifier.verify(verifier.parse(rs(good())).orElseThrow(), ISSUER, AUDIENCE, _ -> false, _ -> {
            asked.incrementAndGet();
            return KEYS;
        })).isEmpty();
        assertThat(asked).hasValue(0);
        assertThat(verify(rs("{\"iss\":\"" + ISSUER + "\",\"aud\":[7,\"" + AUDIENCE + "\"],\"sub\":\"" + "s".repeat(610) + "\"" + times + "}"))).isPresent();
    }

    // TODO-CASE The times must be whole numbers within the lifetime and the clock skew, also at the ends of what a time can be.
    @Test
    void theTimesAreBounded() {
        List<String> refused = List.of("", ",\"iat\":" + SECOND, ",\"exp\":" + SECOND, times(SECOND, SECOND), times(SECOND, SECOND - 1),
                times(SECOND, SECOND + 4000), times(SECOND - 600, SECOND - 61), times(SECOND + 61, SECOND + 600), times(SECOND, 40_000_000_000_000_000L),
                times(Long.MIN_VALUE, Long.MAX_VALUE), times(Instant.MAX.getEpochSecond() - 10, Instant.MAX.getEpochSecond()), times(Long.MIN_VALUE, SECOND),
                ",\"iat\":" + SECOND + ",\"exp\":123456789012345678901234567890", ",\"iat\":" + SECOND + ",\"exp\":1e30",
                ",\"iat\":\"" + SECOND + "\",\"exp\":" + (SECOND + 60), times(SECOND, SECOND + 600) + ",\"nbf\":\"soon\"",
                times(SECOND, SECOND + 600) + ",\"nbf\":" + Long.MAX_VALUE, times(SECOND, SECOND + 600) + ",\"nbf\":" + (SECOND + 61));
        for (String members : refused) {
            assertThat(verify(rs(claims(members)))).as(members).isEmpty();
        }
        List<String> taken = List.of(times(SECOND - 600, SECOND - 59), times(SECOND + 59, SECOND + 600), times(SECOND, SECOND + 3600),
                times(SECOND, SECOND + 600) + ",\"nbf\":" + (SECOND + 59), times(SECOND, SECOND + 600) + ",\"nbf\":null");
        for (String members : taken) {
            assertThat(verify(rs(claims(members)))).as(members).isPresent();
        }
    }

    // TODO-CASE Only a key of the named id and algorithm and of enough strength verifies, and a damaged signature does not.
    @Test
    void onlyAFittingKeyVerifies() {
        String rsToken = rs(good());
        PublicKey weak = SignedTokens.rsa(1024).getPublic();
        var weakPair = SignedTokens.rsa(1024);
        assertThat(verify(SignedTokens.rs256(RS_HEADER, good(), weakPair.getPrivate()), List.of(new VerificationKey("r1", null, weakPair.getPublic())))).isEmpty();
        assertThat(verify(rsToken, List.of(new VerificationKey("r1", null, weak)))).isEmpty();
        assertThat(verify(rsToken, List.of(new VerificationKey("r1", null, SignedTokens.EC.getPublic())))).isEmpty();
        assertThat(verify(rsToken, List.of(new VerificationKey("r2", null, SignedTokens.RSA.getPublic())))).isEmpty();
        assertThat(verify(rsToken, List.of(new VerificationKey("r1", "ES256", SignedTokens.RSA.getPublic())))).isEmpty();
        assertThat(verify(rsToken, List.of())).isEmpty();
        assertThat(verify(es(good()), List.of(new VerificationKey(null, null, SignedTokens.RSA.getPublic())))).isEmpty();
        assertThat(verify(es(good()), List.of(new VerificationKey(null, null, SignedTokens.ec("secp384r1").getPublic())))).isEmpty();
        assertThat(verify(SignedTokens.input(ES_HEADER, good()) + ".AAAA")).isEmpty();
        assertThat(verify(rsToken.substring(0, rsToken.lastIndexOf('.') + 1) + "AAAA")).isEmpty();
        assertThat(verify(es(good()).substring(0, es(good()).lastIndexOf('.') + 1) + SignedTokens.URL.encodeToString(new byte[64]))).isEmpty();
        // a token or a key without an id is tried with every key
        assertThat(verify(SignedTokens.rs256("{\"alg\":\"RS256\",\"kid\":\" \"}", good(), SignedTokens.RSA.getPrivate()))).isPresent();
        assertThat(verify(rsToken, List.of(new VerificationKey(null, " ", SignedTokens.RSA.getPublic())))).isPresent();
        assertThat(verify(rsToken, List.of(new VerificationKey(null, null, SignedTokens.EC.getPublic()),
                new VerificationKey(null, null, SignedTokens.RSA.getPublic())))).isPresent();
    }
}
