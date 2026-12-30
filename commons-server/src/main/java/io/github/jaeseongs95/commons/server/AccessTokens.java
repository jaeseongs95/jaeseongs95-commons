// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * What a server gives Spring Security's JWT resource server to judge its access tokens: the decoder, which accepts a Bearer JWT signed with the expected
 * algorithm and key for the expected issuer and audience and not expired, and the converter, which turns a verified JWT into an authenticated principal.
 *
 * @see <a href="https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html">OAuth 2.0 Resource Server JWT</a>
 */
public final class AccessTokens {
    private AccessTokens() {
    }

    /**
     * Builds a decoder for JWT access tokens with distinct issuer and audience values. The server's own clock judges token timestamps with zero skew allowance
     * and requires an {@code exp} claim.
     *
     * @param keys      the public keys that verify token signatures
     * @param algorithm the required JWS signature algorithm
     * @param issuer    the required {@code iss} claim value; must not be blank
     * @param audience  the required {@code aud} claim entry; must not be blank
     * @param clock     the clock used for expiration validation
     * @return a configured {@link JwtDecoder}
     * @throws NullPointerException when any argument is null
     * @throws IllegalArgumentException when {@code issuer} or {@code audience} is blank
     */
    public static JwtDecoder decoder(JWKSource<SecurityContext> keys, SignatureAlgorithm algorithm, String issuer, String audience, Clock clock) {
        Objects.requireNonNull(keys, "keys");
        Objects.requireNonNull(algorithm, "algorithm");
        requireNonBlank(issuer, "issuer");
        requireNonBlank(audience, "audience");
        Objects.requireNonNull(clock, "clock");
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(keys).jwsAlgorithm(algorithm).build();
        JwtTimestampValidator times = new JwtTimestampValidator(Duration.ZERO);
        times.setClock(clock);
        times.setAllowEmptyExpiryClaim(false);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(List.of(
                times,
                new JwtIssuerValidator(issuer),
                new JwtClaimValidator<>("aud", (Object aud) -> aud instanceof List<?> list && list.contains(audience)))));
        return decoder;
    }

    /**
     * Convenience overload of {@link #decoder(JWKSource, SignatureAlgorithm, String, String, Clock)} where the server's public URL is both issuer and audience.
     *
     * @param keys      the public keys that verify token signatures
     * @param algorithm the required JWS signature algorithm
     * @param serverUrl the public URL used as both issuer and audience; must not be blank
     * @param clock     the clock used for expiration validation
     * @return a configured {@link JwtDecoder}
     * @throws NullPointerException when any argument is null
     * @throws IllegalArgumentException when {@code serverUrl} is blank
     */
    public static JwtDecoder decoder(JWKSource<SecurityContext> keys, SignatureAlgorithm algorithm, String serverUrl, Clock clock) {
        return decoder(keys, algorithm, serverUrl, serverUrl, clock);
    }

    /**
     * Builds a JWT authentication converter backed by a caller-supplied principal resolver.
     *
     * @param <P>      the principal type produced for accepted tokens
     * @param resolver resolves a verified {@link Jwt} to a principal, or empty to reject with {@link BadCredentialsException}
     * @return a Spring Security {@link Converter} from {@link Jwt} to {@link AbstractAuthenticationToken}
     * @throws NullPointerException when {@code resolver} is null
     */
    public static <P> Converter<Jwt, AbstractAuthenticationToken> authentication(Function<Jwt, Optional<P>> resolver) {
        Objects.requireNonNull(resolver, "resolver");
        return token -> {
            Objects.requireNonNull(token, "token");
            P principal = resolver.apply(token).orElseThrow(() -> new BadCredentialsException("The token is not accepted."));
            return UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of());
        };
    }

    /**
     * Builds a JWT authentication converter that extracts a non-blank {@code sub} claim and a non-blank string secondary claim {@code claimName},
     * checks {@code active}, and builds the principal via {@code principalFactory}. Rejects missing, blank, or non-string claims with {@link BadCredentialsException}.
     *
     * @param <P>              the principal type produced for accepted tokens
     * @param claimName        the required string claim name paired with {@code sub}; must not be blank
     * @param active           predicate checking whether {@code (subject, claimValue)} is currently active
     * @param principalFactory factory creating the principal from {@code (subject, claimValue)}
     * @return a Spring Security {@link Converter} from {@link Jwt} to {@link AbstractAuthenticationToken}
     * @throws NullPointerException when {@code claimName}, {@code active}, or {@code principalFactory} is null
     * @throws IllegalArgumentException when {@code claimName} is blank
     */
    public static <P> Converter<Jwt, AbstractAuthenticationToken> authentication(
            String claimName,
            BiPredicate<String, String> active,
            BiFunction<String, String, P> principalFactory) {
        requireNonBlank(claimName, "claimName");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(principalFactory, "principalFactory");
        return authentication(token -> {
            Object rawSubject = token.getClaim("sub");
            if (!(rawSubject instanceof String subject) || subject.isBlank()) {
                return Optional.empty();
            }
            Object rawClaim = token.getClaim(claimName);
            if (!(rawClaim instanceof String claimValue) || claimValue.isBlank()) {
                return Optional.empty();
            }
            if (!active.test(subject, claimValue)) {
                return Optional.empty();
            }
            return Optional.of(Objects.requireNonNull(principalFactory.apply(subject, claimValue), "principal"));
        });
    }

    private static void requireNonBlank(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank.");
        }
    }
}
