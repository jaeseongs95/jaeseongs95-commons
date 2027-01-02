// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static io.github.jaeseongs95.commons.server.Nulls.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Serial;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.MutableClock;

/** What the server security building blocks accept and refuse. */
@VeridgerKind("UNIT")
class EntranceTest {
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

    private static final String SERVER = "https://server.example.test";
    private static final String INSTALLATION_CLAIM = "ins";

    private record TestPrincipal(String subject, String installation) {
    }

    private static Jwt token(Consumer<JwtClaimsSet.Builder> change, ECKey key) {
        return token(change, key, SignatureAlgorithm.ES256);
    }

    private static Jwt token(Consumer<JwtClaimsSet.Builder> change, ECKey key, SignatureAlgorithm algorithm) {
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder().issuer(SERVER).audience(List.of(SERVER)).subject("p1").claim(INSTALLATION_CLAIM, "i1")
                .issuedAt(START).expiresAt(START.plusSeconds(60));
        change.accept(claims);
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)))
                .encode(JwtEncoderParameters.from(JwsHeader.with(algorithm).keyId(key.getKeyID()).build(), claims.build()));
    }

    private static ECKey signingKey() throws Exception {
        return new ECKeyGenerator(Curve.P_256).keyID("k").generate();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0583")
    void onlyATokenOfThisServerThatHasNotExpiredIsDecoded() throws Exception {
        ECKey key = signingKey();
        JwtDecoder decoder = AccessTokens.decoder(new ImmutableJWKSet<>(new JWKSet(key.toPublicJWK())), SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), SERVER, Clock.fixed(START, ZoneOffset.UTC));

        assertEquals("p1", decoder.decode(token(_ -> {
        }, key).getTokenValue()).getSubject());
        for (Jwt refused : new Jwt[] {
                token(claims -> claims.issuer("https://other.example.test"), key),
                token(claims -> claims.audience(List.of("https://other.example.test")), key),
                token(claims -> claims.claims(all -> all.remove("aud")), key),
                token(claims -> claims.issuedAt(START.minusSeconds(120)).expiresAt(START.minusSeconds(1)), key),
                token(claims -> claims.claims(all -> all.remove("exp")), key),
                token(_ -> {
                }, signingKey())}) {
            assertThrows(BadJwtException.class, () -> decoder.decode(refused.getTokenValue()));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0584")
    void supportsDistinctIssuerAudienceAndNonEs256Algorithm() throws Exception {
        ECKey es384Key = new ECKeyGenerator(Curve.P_384).keyID("k384").generate();
        String issuer = "https://issuer.example.test";
        String audience = "https://api.example.test";
        JwtDecoder decoder = AccessTokens.decoder(
                new ImmutableJWKSet<>(new JWKSet(es384Key.toPublicJWK())),
                SignatureAlgorithm.ES384,
                JwtTypeValidator.jwt(),
                issuer,
                audience,
                Clock.fixed(START, ZoneOffset.UTC));

        Jwt valid = token(claims -> claims.issuer(issuer).audience(List.of(audience)), es384Key, SignatureAlgorithm.ES384);
        assertEquals("p1", decoder.decode(valid.getTokenValue()).getSubject());

        Jwt wrongAudience = token(claims -> claims.issuer(issuer).audience(List.of(issuer)), es384Key, SignatureAlgorithm.ES384);
        assertThrows(BadJwtException.class, () -> decoder.decode(wrongAudience.getTokenValue()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0126")
    void onlyATokenOfTheExpectedTypeIsDecoded() throws Exception {
        ECKey key = signingKey();
        ImmutableJWKSet<com.nimbusds.jose.proc.SecurityContext> publicKeys = new ImmutableJWKSet<>(new JWKSet(key.toPublicJWK()));
        Clock clock = Clock.fixed(START, ZoneOffset.UTC);
        String idToken = tokenOfType("id+jwt", key);

        assertThrows(BadJwtException.class, () -> AccessTokens.decoder(publicKeys, SignatureAlgorithm.ES256, new JwtTypeValidator("at+jwt"), SERVER, clock).decode(idToken));
        assertThrows(BadJwtException.class, () -> AccessTokens.decoder(publicKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), SERVER, clock).decode(idToken));
        assertEquals("p1", AccessTokens.decoder(publicKeys, SignatureAlgorithm.ES256, new JwtTypeValidator("at+jwt"), SERVER, clock).decode(tokenOfType("at+jwt", key)).getSubject());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0127")
    void aTokenWithoutClaimsIsABadToken() throws Exception {
        ECKey key = signingKey();
        SignedJWT empty = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(key.getKeyID()).build(), new JWTClaimsSet.Builder().build());
        empty.sign(new ECDSASigner(key));
        JwtDecoder decoder = AccessTokens.decoder(new ImmutableJWKSet<>(new JWKSet(key.toPublicJWK())), SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), SERVER,
                Clock.fixed(START, ZoneOffset.UTC));

        assertThrows(BadJwtException.class, () -> decoder.decode(empty.serialize()));
    }

    private static String tokenOfType(String type, ECKey key) {
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(SERVER).audience(List.of(SERVER)).subject("p1").issuedAt(START).expiresAt(START.plusSeconds(60)).build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)))
                .encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.ES256).keyId(key.getKeyID()).type(type).build(), claims)).getTokenValue();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0585")
    void onlyATokenOfAnActivePrincipalIsAuthenticated() throws Exception {
        Jwt token = token(_ -> {
        }, signingKey());

        Object principal = AccessTokens.authentication(
                INSTALLATION_CLAIM,
                (person, installation) -> person.equals("p1") && installation.equals("i1"),
                TestPrincipal::new).convert(token).getPrincipal();

        assertEquals(new TestPrincipal("p1", "i1"), principal);
        assertThrows(AuthenticationException.class, () -> AccessTokens.authentication(INSTALLATION_CLAIM, (_, _) -> false, TestPrincipal::new).convert(token));

        Object resolved = AccessTokens.authentication(jwt -> Optional.of(jwt.getSubject() + ":" + jwt.getClaimAsString(INSTALLATION_CLAIM)))
                .convert(token).getPrincipal();
        assertEquals("p1:i1", resolved);
        assertThrows(AuthenticationException.class, () -> AccessTokens.authentication(_ -> Optional.empty()).convert(token));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0586")
    void accessTokensSupportClockSkewAndAuthoritiesResolver() throws Exception {
        ECKey key = signingKey();
        String issuer = "https://issuer.example.test";
        String audience = "https://api.example.test";
        ImmutableJWKSet<com.nimbusds.jose.proc.SecurityContext> publicKeys = new ImmutableJWKSet<>(new JWKSet(key.toPublicJWK()));
        Clock clock = Clock.fixed(START, ZoneOffset.UTC);

        assertThrows(NullPointerException.class, () -> AccessTokens.decoder(publicKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), issuer, audience, clock, nullValue()));
        assertThrows(IllegalArgumentException.class, () -> AccessTokens.decoder(publicKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), issuer, audience, clock, Duration.ofMillis(-1)));
        assertThrows(IllegalArgumentException.class, () -> AccessTokens.decoder(publicKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), SERVER, clock, Duration.ofMillis(-1)));

        Jwt justExpired = token(claims -> claims.issuer(issuer).audience(List.of(audience)).issuedAt(START.minusSeconds(120)).expiresAt(START.minusSeconds(5)), key);
        Jwt tooOld = token(claims -> claims.issuer(issuer).audience(List.of(audience)).issuedAt(START.minusSeconds(120)).expiresAt(START.minusSeconds(15)), key);

        JwtDecoder strict = AccessTokens.decoder(publicKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), issuer, audience, clock);
        assertThrows(BadJwtException.class, () -> strict.decode(justExpired.getTokenValue()));

        JwtDecoder skewed = AccessTokens.decoder(publicKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), issuer, audience, clock, Duration.ofSeconds(10));
        assertEquals("p1", skewed.decode(justExpired.getTokenValue()).getSubject());
        assertThrows(BadJwtException.class, () -> skewed.decode(tooOld.getTokenValue()));

        Jwt serverJustExpired = token(claims -> claims.issuedAt(START.minusSeconds(120)).expiresAt(START.minusSeconds(5)), key);
        JwtDecoder serverSkewed = AccessTokens.decoder(publicKeys, SignatureAlgorithm.ES256, JwtTypeValidator.jwt(), SERVER, clock, Duration.ofSeconds(10));
        assertEquals("p1", serverSkewed.decode(serverJustExpired.getTokenValue()).getSubject());

        assertThrows(NullPointerException.class, () -> AccessTokens.authentication(jwt -> Optional.ofNullable(jwt.getSubject()), nullValue()));
        assertThrows(NullPointerException.class, () -> AccessTokens.authentication(INSTALLATION_CLAIM, (_, _) -> true, TestPrincipal::new, nullValue()));

        Authentication auth = AccessTokens.authentication(
                INSTALLATION_CLAIM,
                (person, installation) -> person.equals("p1") && installation.equals("i1"),
                TestPrincipal::new,
                jwt -> List.of(new SimpleGrantedAuthority("ROLE_" + jwt.getClaimAsString(INSTALLATION_CLAIM)))).convert(
                token(_ -> {
                }, key));
        assertEquals(new TestPrincipal("p1", "i1"), auth.getPrincipal());
        assertEquals(List.of("ROLE_i1"), auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());

        Authentication resolved = AccessTokens.authentication(
                jwt -> Optional.ofNullable(jwt.getSubject()),
                _ -> List.of(new SimpleGrantedAuthority("SCOPE_read"))).convert(token(_ -> {
        }, key));
        assertEquals("p1", resolved.getPrincipal());
        assertEquals(List.of("SCOPE_read"), resolved.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
        assertThrows(NullPointerException.class, () -> AccessTokens.authentication(jwt -> Optional.ofNullable(jwt.getSubject()), _ -> nullValue()).convert(token(_ -> {
        }, key)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0587")
    void aChallengeEndsAndBelongsToItsPurpose() {
        MutableClock time = new MutableClock(START);
        Challenges now = new Challenges(time, Duration.ofMinutes(2));
        String challenge = now.issue("token");

        assertTrue(now.consume(challenge, "token", _ -> true).isPresent());
        assertFalse(now.consume(challenge, "enroll", _ -> true).isPresent());
        assertFalse(new Challenges(Clock.fixed(START, ZoneOffset.UTC), Duration.ofMinutes(2)).consume(challenge, "token", _ -> true).isPresent(), "a key of another process");
        assertThrows(IllegalArgumentException.class, () -> new Challenges(Clock.fixed(START, ZoneOffset.UTC), Duration.ZERO));
        time.advance(Duration.ofMinutes(2));
        assertFalse(now.consume(challenge, "token", _ -> true).isPresent(), "an ended challenge");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0588")
    void challengesUsesInjectedSecureRandom() {
        Clock clock = Clock.fixed(START, ZoneOffset.UTC);
        assertThrows(NullPointerException.class, () -> new Challenges(clock, Duration.ofMinutes(1), nullValue()));

        class DeterministicRandom extends SecureRandom {
            @Serial
            private static final long serialVersionUID = 1L;
            private byte next = 1;

            @Override
            public void nextBytes(byte[] bytes) {
                Arrays.fill(bytes, next++);
            }
        }
        Challenges first = new Challenges(clock, Duration.ofMinutes(2), new DeterministicRandom());
        Challenges second = new Challenges(clock, Duration.ofMinutes(2), new DeterministicRandom());
        String c1 = first.issue("purpose");
        String c2 = second.issue("purpose");
        assertEquals(c1, c2);
        assertTrue(second.consume(c1, "purpose", _ -> true).isPresent());
        assertFalse(first.consume(c1, "other", _ -> true).isPresent());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0589")
    void attemptsBeyondTheWindowAreRefused() {
        AttemptLimiter limiter = new AttemptLimiter(() -> 0L, 2, Duration.ofMinutes(1), 100);

        assertTrue(limiter.tryAcquire("a"));
        assertTrue(limiter.tryAcquire("a"));
        assertFalse(limiter.tryAcquire("a"));
        assertTrue(limiter.tryAcquire("b"));
    }
}
