// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jwt.Jwt;

import io.github.jaeseongs95.commons.base.SecretValue;
import jakarta.validation.ConstraintValidatorContext;

/** The refusals of the entrance's small parts: what a text, a key of an attempt or a token must be. */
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
        AttemptLimiter limiter = new AttemptLimiter(clock, 2, Duration.ofMinutes(1));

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
        AttemptLimiter limiter = new AttemptLimiter(clock, 2, Duration.ofMinutes(1));
        for (int key = 0; key < 10_000; key++) {
            assertTrue(limiter.tryAcquire("key-" + key));
        }

        assertFalse(limiter.tryAcquire("one-too-many"));
        assertTrue(limiter.tryAcquire("key-0"), "a key that has a window keeps it");

        clock.now = START.plus(Duration.ofMinutes(1));
        assertTrue(limiter.tryAcquire("one-too-many"), "ended windows make room");
    }

    @Test
    void aCspNonceIsEighteenBytesOfTheGivenGeneratorInStandardBase64() {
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
    void aPrincipalNamesItsPersonItsInstallationAndItsScope() {
        for (String blank : new String[] {null, "", " "}) {
            assertThrows(IllegalArgumentException.class, () -> new AuthenticatedPrincipal(blank, "i1", ViewScope.SELF));
            assertThrows(IllegalArgumentException.class, () -> new AuthenticatedPrincipal("p1", blank, ViewScope.SELF));
        }
        assertThrows(NullPointerException.class, () -> new AuthenticatedPrincipal("p1", "i1", null));
    }

    @Test
    void aTokenThatNamesNoPersonOrNoInstallationNamesNoPrincipal() {
        var authentication = AccessTokens.authentication((_, _) -> true, "ins");
        Jwt noPerson = Jwt.withTokenValue("t").header("alg", "ES256").claim("ins", "i1").build();
        Jwt noInstallation = Jwt.withTokenValue("t").header("alg", "ES256").subject("p1").build();

        assertThrows(BadCredentialsException.class, () -> authentication.convert(noPerson));
        assertThrows(BadCredentialsException.class, () -> authentication.convert(noInstallation));
    }
}
