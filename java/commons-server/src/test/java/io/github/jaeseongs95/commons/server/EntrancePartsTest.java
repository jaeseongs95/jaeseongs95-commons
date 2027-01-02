// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Serial;
import java.lang.reflect.Proxy;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.test.MutableClock;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;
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
    @VeridgerCase("CF-TC-SEC-0123")
    void aChallengeCarriesTheHashOfItsNonceAndItsEndInWholeSeconds() throws NoSuchAlgorithmException {
        Hands clock = new Hands();
        Challenges challenges = new Challenges(clock, Duration.ofMinutes(2));

        String text = challenges.issue("token");
        Challenges.Challenge challenge = challenges.consume(text, "token", _ -> true).orElseThrow();

        byte[] nonce = Arrays.copyOf(Base64.getUrlDecoder().decode(text), 16);
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(nonce)), challenge.nonceHash());
        assertEquals(Instant.parse("2026-01-01T00:02:00Z"), challenge.expiresAt());
        assertNotEquals(text, challenges.issue("token"), "each challenge has a nonce of its own");

        clock.now = Instant.parse("2026-01-01T00:01:59.999Z");
        assertTrue(challenges.consume(text, "token", _ -> true).isPresent());
        clock.now = challenge.expiresAt();
        assertTrue(challenges.consume(text, "token", _ -> true).isEmpty(), "the end itself is past the challenge");
    }

    /** A null where the signature forbids it: the one slot of a copy that is longer than its empty source. */
    @SafeVarargs
    private static <T> T nullValue(T... none) {
        return Arrays.copyOf(none, 1)[0];
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0124")
    void challengesRejectsNullAndNegativeArguments() {
        Hands clock = new Hands();
        assertThrows(NullPointerException.class, () -> new Challenges(nullValue(), Duration.ofSeconds(1)));
        assertThrows(NullPointerException.class, () -> new Challenges(clock, nullValue()));
        assertThrows(IllegalArgumentException.class, () -> new Challenges(clock, Duration.ofMillis(-1)));
        assertThrows(IllegalArgumentException.class, () -> new Challenges(clock, Duration.ofMillis(999)), "a life that whole seconds cannot keep");

        Challenges challenges = new Challenges(clock, Duration.ofMinutes(1));
        assertThrows(NullPointerException.class, () -> challenges.issue(nullValue()));
        assertThrows(NullPointerException.class, () -> challenges.consume(nullValue(), "purpose", _ -> true));
        assertThrows(NullPointerException.class, () -> challenges.consume("abc", nullValue(), _ -> true));
    }

    // TODO-CASE A challenge is used once: the record of first uses is asked only for a valid one, and one already recorded is refused.
    @Test
    void aChallengeIsConsumedOnce() {
        Challenges challenges = new Challenges(new Hands(), Duration.ofMinutes(2));
        String text = challenges.issue("token");
        Set<String> used = new HashSet<>();
        List<String> asked = new ArrayList<>();
        Predicate<Challenges.Challenge> firstUse = challenge -> {
            asked.add(challenge.nonceHash());
            return used.add(challenge.nonceHash());
        };

        assertTrue(challenges.consume(text, "enroll", firstUse).isEmpty());
        assertTrue(asked.isEmpty(), "what is not valid is not spent");
        assertTrue(challenges.consume(text, "token", firstUse).isPresent());
        assertTrue(challenges.consume(text, "token", firstUse).isEmpty());
        assertEquals(2, asked.size());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0125")
    void aTextThatIsNotAnUnchangedChallengeIsNone() {
        Challenges challenges = new Challenges(new Hands(), Duration.ofMinutes(2));
        String text = challenges.issue("token");
        byte[] sealed = Base64.getUrlDecoder().decode(text);
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();

        assertTrue(challenges.consume("not base64 !*", "token", _ -> true).isEmpty());
        assertTrue(challenges.consume("", "token", _ -> true).isEmpty());
        assertTrue(challenges.consume(encoder.encodeToString(Arrays.copyOf(sealed, sealed.length - 1)), "token", _ -> true).isEmpty());
        assertTrue(challenges.consume(encoder.encodeToString(Arrays.copyOf(sealed, sealed.length + 1)), "token", _ -> true).isEmpty());
        byte[] later = sealed.clone();
        later[23]++; // the last byte of the end time: a caller that gives itself more time
        assertTrue(challenges.consume(encoder.encodeToString(later), "token", _ -> true).isEmpty());

        // The same bytes in another text: padding, and other spare bits in the last character (56 bytes are 75 characters, the last one with two spare bits).
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        String spare = text.substring(0, text.length() - 1) + alphabet.charAt(alphabet.indexOf(text.charAt(text.length() - 1)) ^ 1);
        assertTrue(challenges.consume(text + "=", "token", _ -> true).isEmpty());
        assertTrue(challenges.consume(spare, "token", _ -> true).isEmpty());
        assertTrue(challenges.consume("A".repeat(100_000), "token", _ -> true).isEmpty());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0126")
    void aWindowOfAttemptsEndsAndTellingWhetherItIsUsedUpDoesNotCount() {
        MutableClock time = new MutableClock(START);
        AttemptLimiter limiter = new AttemptLimiter(time.ticker(), 2, Duration.ofMinutes(1), 100);

        assertFalse(limiter.isExhausted("a"));
        assertTrue(limiter.tryAcquire("a"));
        assertFalse(limiter.isExhausted("a"));
        assertFalse(limiter.isExhausted("a"));
        assertTrue(limiter.tryAcquire("a"));
        assertTrue(limiter.isExhausted("a"));
        assertFalse(limiter.tryAcquire("a"));

        time.advance(Duration.ofMinutes(1));
        assertFalse(limiter.isExhausted("a"));
        assertTrue(limiter.tryAcquire("a"));
        assertTrue(limiter.tryAcquire("a"));
        assertFalse(limiter.tryAcquire("a"), "the new window allows the same number again");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0127")
    void aFullLimiterRefusesANewKeyUntilAWindowEndsAndStillCountsTheKeysItHas() {
        MutableClock time = new MutableClock(START);
        int maxKeys = 5;
        AttemptLimiter limiter = new AttemptLimiter(time.ticker(), 2, Duration.ofMinutes(1), maxKeys);
        for (int key = 0; key < maxKeys; key++) {
            assertTrue(limiter.tryAcquire("key-" + key));
        }

        assertFalse(limiter.tryAcquire("one-too-many"));
        assertTrue(limiter.tryAcquire("key-0"), "a key that has a window keeps it");

        time.advance(Duration.ofMinutes(1));
        assertTrue(limiter.tryAcquire("one-too-many"), "ended windows make room");
        for (int key = 1; key < maxKeys; key++) {
            assertTrue(limiter.tryAcquire("new-" + key));
        }
        assertFalse(limiter.tryAcquire("one-too-many-again"), "the bound holds again once the table is refilled");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0017")
    void saturatedLimiterEvictsInInsertionOrderAndRejectsUnknownKeyFloodInConstantTime() {
        MutableClock time = new MutableClock(START);
        AttemptLimiter ordered = new AttemptLimiter(time.ticker(), 2, Duration.ofSeconds(10), 2);
        assertTrue(ordered.tryAcquire("first"));
        time.advance(Duration.ofSeconds(5));
        assertTrue(ordered.tryAcquire("second"));
        // "first" expires at +10s and resets at +11s (new end +21s); "second" (end +15s) must now be at the head.
        time.advance(Duration.ofSeconds(6));
        assertTrue(ordered.tryAcquire("first"));
        assertFalse(ordered.tryAcquire("third"));
        time.advance(Duration.ofSeconds(5));
        assertTrue(ordered.tryAcquire("third"), "second expired at +15s and must be evicted at the head");
        assertFalse(ordered.isExhausted("first"));

        // A step of the system time changes nothing: the windows run on the monotonic time, also at a moment within them.
        MutableClock stepped = new MutableClock(START);
        AttemptLimiter ntpSafe = new AttemptLimiter(stepped.ticker(), 1, Duration.ofSeconds(10), 2);
        assertTrue(ntpSafe.tryAcquire("k1"));
        stepped.jumpWallClock(Duration.ofSeconds(-5));
        assertTrue(ntpSafe.tryAcquire("k2"));
        stepped.advance(Duration.ofSeconds(6));
        stepped.jumpWallClock(Duration.ofHours(1));
        assertTrue(ntpSafe.isExhausted("k2"));
        assertFalse(ntpSafe.tryAcquire("k2"), "k2 must still be rate-limited after 6s");
        assertFalse(ntpSafe.tryAcquire("k3"), "neither k1 nor k2 has expired after 6s");
        stepped.advance(Duration.ofSeconds(4));
        assertFalse(ntpSafe.isExhausted("k1"));
        assertFalse(ntpSafe.isExhausted("k2"));
        assertTrue(ntpSafe.tryAcquire("k3"), "the head expires a window after it began, whatever the system time did");

        // Boundary check for maxKeys == 1.
        MutableClock singleTime = new MutableClock(START);
        AttemptLimiter single = new AttemptLimiter(singleTime.ticker(), 1, Duration.ofSeconds(10), 1);
        assertTrue(single.tryAcquire("only-1"));
        assertTrue(single.isExhausted("only-1"));
        assertFalse(single.tryAcquire("only-2"));
        singleTime.advance(Duration.ofSeconds(10));
        assertTrue(single.tryAcquire("only-2"));
        assertFalse(single.isExhausted("only-1"));
        assertFalse(single.tryAcquire("only-1"));
        assertTrue(single.isExhausted("only-2"));

        int saturatedKeys = 20_000;
        MutableClock full = new MutableClock(START);
        AttemptLimiter saturated = new AttemptLimiter(full.ticker(), 1, Duration.ofMinutes(5), saturatedKeys);
        for (int i = 0; i < saturatedKeys; i++) {
            assertTrue(saturated.tryAcquire("active-" + i));
        }
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            for (int i = 0; i < saturatedKeys; i++) {
                assertFalse(saturated.tryAcquire("flood-" + i));
            }
        }, "saturated flood rejection must be O(1)");

        // Mass expiry of all saturated keys: each new key evicts one expired head, and the bound holds again once the table is refilled.
        full.advance(Duration.ofMinutes(6));
        for (int i = 0; i <= 5; i++) {
            String key = "after-mass-expiry-" + i;
            assertTrue(saturated.tryAcquire(key));
            assertTrue(saturated.isExhausted(key));
            assertFalse(saturated.tryAcquire(key));
        }
        for (String expiredKey : List.of("active-10", "active-100")) {
            assertTrue(saturated.tryAcquire(expiredKey));
            assertTrue(saturated.isExhausted(expiredKey));
            assertFalse(saturated.tryAcquire(expiredKey));
        }

        assertThrows(NullPointerException.class, () -> LoopbackBinding.check(nullValue(), "in test"));
        assertThrows(NullPointerException.class, () -> LoopbackBinding.check(new org.springframework.mock.env.MockEnvironment(), nullValue()));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0128")
    void attemptLimiterRejectsInvalidArguments() {
        LongSupplier clock = () -> 0L;
        assertThrows(NullPointerException.class, () -> new AttemptLimiter(nullValue(), 1, Duration.ofSeconds(1), 1));
        assertThrows(NullPointerException.class, () -> new AttemptLimiter(clock, 1, nullValue(), 1));
        assertThrows(IllegalArgumentException.class, () -> new AttemptLimiter(clock, 0, Duration.ofSeconds(1), 1));
        assertThrows(IllegalArgumentException.class, () -> new AttemptLimiter(clock, 1, Duration.ZERO, 1));
        assertThrows(IllegalArgumentException.class, () -> new AttemptLimiter(clock, 1, Duration.ofSeconds(-1), 1));
        assertThrows(IllegalArgumentException.class, () -> new AttemptLimiter(clock, 1, Duration.ofSeconds(1), 0));
        assertThrows(IllegalArgumentException.class, () -> new AttemptLimiter(clock, 1, Duration.ofSeconds(Long.MAX_VALUE), 1), "a window too long to count in nanoseconds");

        AttemptLimiter limiter = new AttemptLimiter(clock, 1, Duration.ofSeconds(1), 1);
        assertThrows(NullPointerException.class, () -> limiter.isExhausted(nullValue()));
        assertThrows(NullPointerException.class, () -> limiter.tryAcquire(nullValue()));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0129")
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
    @VeridgerCase("CF-TC-SEC-0130")
    void securityHeadersExposeStandardBrowserHeaderNames() {
        assertEquals("Content-Security-Policy", SecurityHeaders.CONTENT_SECURITY_POLICY);
        assertEquals("Referrer-Policy", SecurityHeaders.REFERRER_POLICY);
        assertEquals("Cross-Origin-Opener-Policy", SecurityHeaders.CROSS_ORIGIN_OPENER_POLICY);
        assertEquals("Cross-Origin-Resource-Policy", SecurityHeaders.CROSS_ORIGIN_RESOURCE_POLICY);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0131")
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
    @VeridgerCase("CF-TC-SEC-0132")
    void accessTokensValidatesArgumentsAndRejectsMissingBlankOrNonStringClaims() {
        ImmutableJWKSet<com.nimbusds.jose.proc.SecurityContext> emptyKeys = new ImmutableJWKSet<>(new JWKSet());
        Clock clock = Clock.fixed(START, ZoneOffset.UTC);

        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(nullValue(), SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), "iss", "aud", clock));
        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(emptyKeys, nullValue(), JwtTypeValidator.jwt(), "iss", "aud", clock));
        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(emptyKeys, SignatureAlgorithm.ES256, nullValue(), "iss", "aud", clock));
        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(emptyKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), nullValue(), "aud", clock));
        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(emptyKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), "iss", nullValue(), clock));
        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(emptyKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), "iss", "aud", nullValue()));
        assertThrows(IllegalArgumentException.class, () -> AccessTokens.decoder(emptyKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), "   ", "aud", clock));
        assertThrows(IllegalArgumentException.class, () -> AccessTokens.decoder(emptyKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), "iss", "   ", clock));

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
