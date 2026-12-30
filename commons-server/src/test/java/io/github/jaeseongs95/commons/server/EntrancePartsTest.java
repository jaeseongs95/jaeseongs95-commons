// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Serial;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;
import jakarta.validation.ConstraintValidatorContext;

/** The refusals of the entrance's small parts: what a text, a key of an attempt or a token must be. */
@VeridgerKind("SEC")
class EntrancePartsTest {
    private static final Instant START = Instant.parse("2026-01-01T00:00:00.750Z");

    /** A clock the test moves. */
    private static final class Hands extends Clock {
        private Instant now = START;

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void aChallengeCarriesTheHashOfItsNonceAndItsEndInWholeSeconds() throws NoSuchAlgorithmException {
        Hands clock = new Hands();
        Challenges challenges = new Challenges(clock, Duration.ofMinutes(2));

        String text = challenges.issue("token");
        Challenges.Challenge challenge = challenges.read(text, "token").orElseThrow();

        byte[] nonce = Arrays.copyOf(Base64.getUrlDecoder().decode(text), 16);
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(nonce)), challenge.nonceHash());
        assertEquals(Instant.parse("2026-01-01T00:02:00Z"), challenge.expiresAt());
        assertNotEquals(text, challenges.issue("token"), "each challenge has a nonce of its own");

        clock.now = Instant.parse("2026-01-01T00:01:59.999Z");
        assertTrue(challenges.read(text, "token").isPresent());
        clock.now = challenge.expiresAt();
        assertTrue(challenges.read(text, "token").isEmpty(), "the end itself is past the challenge");
    }

    private static <T> T nullValue() {
        return new AtomicReference<T>().get();
    }

    @Test
    void challengesRejectsNullAndNegativeArguments() {
        Hands clock = new Hands();
        assertThrows(NullPointerException.class, () -> new Challenges(nullValue(), Duration.ofSeconds(1)));
        assertThrows(NullPointerException.class, () -> new Challenges(clock, nullValue()));
        assertThrows(IllegalArgumentException.class, () -> new Challenges(clock, Duration.ofMillis(-1)));

        Challenges challenges = new Challenges(clock, Duration.ofMinutes(1));
        assertThrows(NullPointerException.class, () -> challenges.issue(nullValue()));
        assertThrows(NullPointerException.class, () -> challenges.read(nullValue(), "purpose"));
        assertThrows(NullPointerException.class, () -> challenges.read("abc", nullValue()));
    }

    @Test
    void aTextThatIsNotAnUnchangedChallengeIsNone() {
        Challenges challenges = new Challenges(new Hands(), Duration.ofMinutes(2));
        String text = challenges.issue("token");
        byte[] sealed = Base64.getUrlDecoder().decode(text);
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();

        assertTrue(challenges.read("not base64 !*", "token").isEmpty());
        assertTrue(challenges.read("", "token").isEmpty());
        assertTrue(challenges.read(encoder.encodeToString(Arrays.copyOf(sealed, sealed.length - 1)), "token").isEmpty());
        assertTrue(challenges.read(encoder.encodeToString(Arrays.copyOf(sealed, sealed.length + 1)), "token").isEmpty());
        byte[] later = sealed.clone();
        later[23]++; // the last byte of the end time: a caller that gives itself more time
        assertTrue(challenges.read(encoder.encodeToString(later), "token").isEmpty());
    }

    @Test
    void aWindowOfAttemptsEndsAndTellingWhetherItIsUsedUpDoesNotCount() {
        Hands clock = new Hands();
        AttemptLimiter limiter = new AttemptLimiter(clock, 2, Duration.ofMinutes(1), 100);

        assertFalse(limiter.isExhausted("a"));
        assertTrue(limiter.tryAcquire("a"));
        assertFalse(limiter.isExhausted("a"));
        assertFalse(limiter.isExhausted("a"));
        assertTrue(limiter.tryAcquire("a"));
        assertTrue(limiter.isExhausted("a"));
        assertFalse(limiter.tryAcquire("a"));

        clock.now = START.plus(Duration.ofMinutes(1));
        assertFalse(limiter.isExhausted("a"));
        assertTrue(limiter.tryAcquire("a"));
        assertTrue(limiter.tryAcquire("a"));
        assertFalse(limiter.tryAcquire("a"), "the new window allows the same number again");
    }

    @Test
    void aFullLimiterRefusesANewKeyUntilAWindowEndsAndStillCountsTheKeysItHas() {
        Hands clock = new Hands();
        int maxKeys = 5;
        AttemptLimiter limiter = new AttemptLimiter(clock, 2, Duration.ofMinutes(1), maxKeys);
        for (int key = 0; key < maxKeys; key++) {
            assertTrue(limiter.tryAcquire("key-" + key));
        }

        assertFalse(limiter.tryAcquire("one-too-many"));
        assertTrue(limiter.tryAcquire("key-0"), "a key that has a window keeps it");

        clock.now = START.plus(Duration.ofMinutes(1));
        assertTrue(limiter.tryAcquire("one-too-many"), "ended windows make room");
    }

    private static int trackedKeys(AttemptLimiter limiter) throws ReflectiveOperationException {
        Field field = AttemptLimiter.class.getDeclaredField("windows");
        field.setAccessible(true);
        return ((Map<?, ?>) field.get(limiter)).size();
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0017")
    void saturatedLimiterEvictsInInsertionOrderAndRejectsUnknownKeyFloodInConstantTime() throws ReflectiveOperationException {
        Hands clock = new Hands();
        AttemptLimiter ordered = new AttemptLimiter(clock, 2, Duration.ofSeconds(10), 2);
        assertTrue(ordered.tryAcquire("first"));
        clock.now = START.plusSeconds(5);
        assertTrue(ordered.tryAcquire("second"));
        // "first" expires at +10s and resets at +11s (new end +21s); "second" (end +15s) must now be at the head.
        clock.now = START.plusSeconds(11);
        assertTrue(ordered.tryAcquire("first"));
        assertFalse(ordered.tryAcquire("third"));
        clock.now = START.plusSeconds(16);
        assertTrue(ordered.tryAcquire("third"), "second expired at +15s and must be evicted at the head");
        assertFalse(ordered.isExhausted("first"));

        // Backward wall-clock jump (NTP step) must keep expiration ordering monotonic so head eviction never stalls.
        Hands backward = new Hands();
        AttemptLimiter ntpSafe = new AttemptLimiter(backward, 1, Duration.ofSeconds(10), 2);
        assertTrue(ntpSafe.tryAcquire("k1"));
        backward.now = START.minusSeconds(5);
        assertTrue(ntpSafe.tryAcquire("k2"));
        backward.now = START.plusSeconds(6);
        assertTrue(ntpSafe.isExhausted("k2"), "k2 window must be anchored to clamped high-water START, not stepped-back START-5s");
        assertFalse(ntpSafe.tryAcquire("k2"), "k2 must still be rate-limited at START+6s");
        assertFalse(ntpSafe.tryAcquire("k3"), "neither k1 nor k2 has expired at START+6s");
        backward.now = START.plusSeconds(10);
        assertFalse(ntpSafe.isExhausted("k1"));
        assertFalse(ntpSafe.isExhausted("k2"));
        assertTrue(ntpSafe.tryAcquire("k3"), "head must expire at clamped high-water + window despite prior backward clock step");

        // Boundary check for maxKeys == 1.
        Hands singleClock = new Hands();
        AttemptLimiter single = new AttemptLimiter(singleClock, 1, Duration.ofSeconds(10), 1);
        assertTrue(single.tryAcquire("only-1"));
        assertTrue(single.isExhausted("only-1"));
        assertFalse(single.tryAcquire("only-2"));
        assertEquals(1, trackedKeys(single));
        singleClock.now = START.plusSeconds(10);
        assertTrue(single.tryAcquire("only-2"));
        assertFalse(single.isExhausted("only-1"));
        assertFalse(single.tryAcquire("only-1"));
        assertTrue(single.isExhausted("only-2"));
        assertEquals(1, trackedKeys(single));

        int saturatedKeys = 20_000;
        AttemptLimiter saturated = new AttemptLimiter(clock, 1, Duration.ofMinutes(5), saturatedKeys);
        for (int i = 0; i < saturatedKeys; i++) {
            assertTrue(saturated.tryAcquire("active-" + i));
        }
        long startNanos = System.nanoTime();
        for (int i = 0; i < saturatedKeys; i++) {
            assertFalse(saturated.tryAcquire("flood-" + i));
        }
        long elapsedMillis = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
        assertTrue(elapsedMillis < 2_000, "saturated flood rejection must be O(1), took " + elapsedMillis + " ms");

        // Mass expiry of all saturated keys must evict in O(1) per call (one head entry per admitted key), not sweep the full table at once.
        clock.now = clock.now.plus(Duration.ofMinutes(6));
        assertTrue(saturated.tryAcquire("after-mass-expiry-0"));
        assertTrue(saturated.isExhausted("after-mass-expiry-0"));
        assertFalse(saturated.tryAcquire("after-mass-expiry-0"));
        assertEquals(saturatedKeys, trackedKeys(saturated),
                "mass expiry must evict at most one expired head per admitted key, not sweep the entire table");

        for (int i = 1; i <= 5; i++) {
            String key = "after-mass-expiry-" + i;
            assertTrue(saturated.tryAcquire(key));
            assertTrue(saturated.isExhausted(key));
            assertFalse(saturated.tryAcquire(key));
            assertEquals(saturatedKeys, trackedKeys(saturated));
        }
        for (String expiredKey : List.of("active-10", "active-100")) {
            assertTrue(saturated.tryAcquire(expiredKey));
            assertTrue(saturated.isExhausted(expiredKey));
            assertFalse(saturated.tryAcquire(expiredKey));
            assertEquals(saturatedKeys, trackedKeys(saturated));
        }

        // Extreme Instant/Duration overflow must leave tracked state untouched (strong exception safety).
        Hands overflowClock = new Hands();
        AttemptLimiter overflowSafe = new AttemptLimiter(overflowClock, 1, Duration.ofDays(3650), 1);
        assertTrue(overflowSafe.tryAcquire("keep"));
        assertEquals(1, trackedKeys(overflowSafe));
        overflowClock.now = Instant.MAX.minusSeconds(1);
        assertThrows(DateTimeException.class, () -> overflowSafe.tryAcquire("keep"));
        assertEquals(1, trackedKeys(overflowSafe), "overflow while resetting an existing key must leave tracked entries untouched");
        assertThrows(DateTimeException.class, () -> overflowSafe.tryAcquire("other"));
        assertEquals(1, trackedKeys(overflowSafe), "overflow while admitting a new key must not evict the existing head");

        assertThrows(NullPointerException.class, () -> LoopbackBinding.check(nullValue(), "in test"));
        assertThrows(NullPointerException.class, () -> LoopbackBinding.check(new org.springframework.mock.env.MockEnvironment(), nullValue()));
    }

    @Test
    void attemptLimiterRejectsInvalidArguments() {
        Hands clock = new Hands();
        assertThrows(NullPointerException.class, () -> new AttemptLimiter(nullValue(), 1, Duration.ofSeconds(1), 1));
        assertThrows(NullPointerException.class, () -> new AttemptLimiter(clock, 1, nullValue(), 1));
        assertThrows(IllegalArgumentException.class, () -> new AttemptLimiter(clock, 0, Duration.ofSeconds(1), 1));
        assertThrows(IllegalArgumentException.class, () -> new AttemptLimiter(clock, 1, Duration.ZERO, 1));
        assertThrows(IllegalArgumentException.class, () -> new AttemptLimiter(clock, 1, Duration.ofSeconds(-1), 1));
        assertThrows(IllegalArgumentException.class, () -> new AttemptLimiter(clock, 1, Duration.ofSeconds(1), 0));

        AttemptLimiter limiter = new AttemptLimiter(clock, 1, Duration.ofSeconds(1), 1);
        assertThrows(NullPointerException.class, () -> limiter.isExhausted(nullValue()));
        assertThrows(NullPointerException.class, () -> limiter.tryAcquire(nullValue()));
    }

    @Test
    void aCspNonceIsEighteenBytesOfTheGivenGeneratorInStandardBase64() {
        assertThrows(NullPointerException.class, () -> new CspNonce(nullValue()));
        SecureRandom counting = new SecureRandom() {
            @Serial
            private static final long serialVersionUID = 1L;
            private int draws;

            @Override
            public void nextBytes(byte[] bytes) {
                Arrays.fill(bytes, (byte) (0xfb + draws++));
            }
        };
        CspNonce nonce = new CspNonce(counting);
        byte[] first = new byte[18];
        Arrays.fill(first, (byte) 0xfb);

        String one = nonce.next();

        assertEquals(Base64.getEncoder().encodeToString(first), one);
        assertEquals(24, one.length());
        assertNotEquals(one, nonce.next(), "a new draw for each page");
    }

    @Test
    void securityHeadersExposeStandardBrowserHeaderNames() {
        assertEquals("Content-Security-Policy", SecurityHeaders.CONTENT_SECURITY_POLICY);
        assertEquals("Referrer-Policy", SecurityHeaders.REFERRER_POLICY);
        assertEquals("Cross-Origin-Opener-Policy", SecurityHeaders.CROSS_ORIGIN_OPENER_POLICY);
        assertEquals("Cross-Origin-Resource-Policy", SecurityHeaders.CROSS_ORIGIN_RESOURCE_POLICY);
    }

    @Test
    void releaseVersionsAreOrderedByTheirNumbers() {
        assertTrue(StableVersion.parse("1.10.0").compareTo(StableVersion.parse("1.9.9")) > 0);
        assertTrue(StableVersion.parse("2.0.0").compareTo(StableVersion.parse("1.99.99")) > 0);
        assertTrue(StableVersion.parse("1.2.3").compareTo(StableVersion.parse("1.2.4")) < 0);
        assertEquals(0, StableVersion.parse("1.2.3").compareTo(StableVersion.parse("1.2.3")));
        assertTrue(StableVersion.parse("99999999999999999999.0.0").compareTo(StableVersion.parse("9.0.0")) > 0);
        assertEquals("99999999999999999999.0.10", StableVersion.parse("99999999999999999999.0.10").toString());
        Matcher parts = Pattern.compile("v(\\d+)-(\\d+)-(\\d+)").matcher("v3-2-1");
        assertTrue(parts.matches());
        assertEquals(StableVersion.parse("3.2.1"), StableVersion.of(parts));

        BigInteger zero = BigInteger.ZERO;
        BigInteger neg = BigInteger.valueOf(-1);
        assertThrows(NullPointerException.class, () -> new StableVersion(nullValue(), zero, zero));
        assertThrows(NullPointerException.class, () -> new StableVersion(zero, nullValue(), zero));
        assertThrows(NullPointerException.class, () -> new StableVersion(zero, zero, nullValue()));
        assertThrows(IllegalArgumentException.class, () -> new StableVersion(neg, zero, zero));
        assertThrows(IllegalArgumentException.class, () -> new StableVersion(zero, neg, zero));
        assertThrows(IllegalArgumentException.class, () -> new StableVersion(zero, zero, neg));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "1", "1.2", "1.2.3.4", "01.2.3", "1.02.3", "1.2.03", "v1.2.3", "1.2.3-rc.1", "1.2.3+build", " 1.2.3", "1.2.3\n", "-1.2.3"})
    void anyOtherTextIsNoReleaseVersion(String text) {
        assertFalse(StableVersion.accepts(text));
        assertTrue(StableVersion.tryParse(text).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> StableVersion.parse(text));
    }

    @Test
    void aSecretTextHasACharacterAndNoControlCharacter() {
        SecretTextValidator validator = new SecretTextValidator();
        ConstraintValidatorContext context = (ConstraintValidatorContext) Proxy.newProxyInstance(
                ConstraintValidatorContext.class.getClassLoader(),
                new Class<?>[] {ConstraintValidatorContext.class},
                (_, _, _) -> {
                    throw new UnsupportedOperationException("validator must not call context");
                });

        assertTrue(validator.isValid(null, context), "an absent value is valid");
        SecretValue plain = SecretValue.of("pass word 한é!");
        assertTrue(validator.isValid(plain, context));
        assertEquals("pass word 한é!", new String(plain.reveal()), "the check does not clear the value itself");
        assertFalse(validator.isValid(SecretValue.fromJson(""), context));
        for (String control : new String[] {"a\nb", "a\tb", "\u0000", "a\u007f", "a\u0085"}) {
            assertFalse(validator.isValid(SecretValue.of(control), context), "U+" + Integer.toHexString(control.charAt(control.length() - 1)));
        }
    }

    @Test
    void accessTokensValidatesArgumentsAndRejectsMissingBlankOrNonStringClaims() {
        ImmutableJWKSet<com.nimbusds.jose.proc.SecurityContext> emptyKeys = new ImmutableJWKSet<>(new JWKSet());
        Clock clock = Clock.fixed(START, ZoneOffset.UTC);

        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(nullValue(), SignatureAlgorithm.ES256, "iss", "aud", clock));
        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(emptyKeys, nullValue(), "iss", "aud", clock));
        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(emptyKeys, SignatureAlgorithm.ES256, nullValue(), "aud", clock));
        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(emptyKeys, SignatureAlgorithm.ES256, "iss", nullValue(), clock));
        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(emptyKeys, SignatureAlgorithm.ES256, "iss", "aud", nullValue()));
        assertThrows(IllegalArgumentException.class, () -> AccessTokens.decoder(emptyKeys, SignatureAlgorithm.ES256, "   ", "aud", clock));
        assertThrows(IllegalArgumentException.class, () -> AccessTokens.decoder(emptyKeys, SignatureAlgorithm.ES256, "iss", "   ", clock));

        assertThrows(NullPointerException.class, () -> AccessTokens.authentication(nullValue()));
        assertThrows(NullPointerException.class, () -> AccessTokens.authentication(nullValue(), (_, _) -> true, (a, b) -> a + b));
        assertThrows(IllegalArgumentException.class, () -> AccessTokens.authentication(" ", (_, _) -> true, (a, b) -> a + b));
        assertThrows(NullPointerException.class, () -> AccessTokens.authentication("ins", nullValue(), (a, b) -> a + b));
        assertThrows(NullPointerException.class, () -> AccessTokens.authentication("ins", (_, _) -> true, nullValue()));

        var authentication = AccessTokens.authentication("ins", (_, _) -> true, (sub, ins) -> sub + ":" + ins);
        Jwt noSubject = Jwt.withTokenValue("t").header("alg", "ES256").claim("ins", "i1").build();
        Jwt blankSubject = Jwt.withTokenValue("t").header("alg", "ES256").subject("   ").claim("ins", "i1").build();
        Jwt noClaim = Jwt.withTokenValue("t").header("alg", "ES256").subject("p1").build();
        Jwt blankClaim = Jwt.withTokenValue("t").header("alg", "ES256").subject("p1").claim("ins", "   ").build();
        Jwt intClaim = Jwt.withTokenValue("t").header("alg", "ES256").subject("p1").claim("ins", 123).build();
        Jwt listClaim = Jwt.withTokenValue("t").header("alg", "ES256").subject("p1").claim("ins", List.of("i1")).build();

        for (Jwt rejected : List.of(noSubject, blankSubject, noClaim, blankClaim, intClaim, listClaim)) {
            assertThrows(BadCredentialsException.class, () -> authentication.convert(rejected));
        }
    }
}
