// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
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
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * What a server gives Spring Security's JWT resource server to judge its access tokens: the decoder, which accepts a Bearer JWT of the expected type, signed with the expected
 * algorithm and key for the expected issuer and audience and not expired, and the converter, which turns a verified JWT into an authenticated principal.
 *
 * <p>The type is an argument of every decoder: without it a JWT signed with the same key for another use (an ID token, for one) would pass as an access token. An access token of
 * <a href="https://www.rfc-editor.org/rfc/rfc9068#section-2.1">RFC 9068</a> has {@code typ} {@code at+jwt} ({@code new JwtTypeValidator("at+jwt", "application/at+jwt")});
 * {@code JwtTypeValidator.jwt()} accepts {@code JWT} and no type.
 *
 * <p>Needs {@code org.springframework.security:spring-security-oauth2-jose}, which this module does not bring.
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
     * @param types     judges the {@code typ} header
     * @param issuer    the required {@code iss} claim value; must not be blank
     * @param audience  the required {@code aud} claim entry; must not be blank
     * @param clock     the clock used for expiration validation
     * @return a configured {@link JwtDecoder}
     * @throws NullPointerException when any argument is null
     * @throws IllegalArgumentException when {@code issuer} or {@code audience} is blank
     */
    public static JwtDecoder decoder(JWKSource<SecurityContext> keys, SignatureAlgorithm algorithm, JwtTypeValidator types, String issuer, String audience, Clock clock) {
        return decoder(keys, algorithm, types, issuer, audience, clock, Duration.ZERO);
    }

    /**
     * Builds a decoder for JWT access tokens with distinct issuer and audience values and a configurable clock skew tolerance.
     * The server's own clock judges token timestamps and requires an {@code exp} claim.
     *
     * @param keys      the public keys that verify token signatures
     * @param algorithm the required JWS signature algorithm
     * @param types     judges the {@code typ} header
     * @param issuer    the required {@code iss} claim value; must not be blank
     * @param audience  the required {@code aud} claim entry; must not be blank
     * @param clock     the clock used for expiration validation
     * @param clockSkew non-negative clock skew tolerance applied to timestamp validation
     * @return a configured {@link JwtDecoder}
     * @throws NullPointerException when any argument is null
     * @throws IllegalArgumentException when {@code issuer} or {@code audience} is blank, or when {@code clockSkew} is negative
     */
    public static JwtDecoder decoder(JWKSource<SecurityContext> keys, SignatureAlgorithm algorithm, JwtTypeValidator types, String issuer, String audience, Clock clock,
            Duration clockSkew) {
        Objects.requireNonNull(keys, "keys");
        Objects.requireNonNull(algorithm, "algorithm");
        Objects.requireNonNull(types, "types");
        requireNonBlank(issuer, "issuer");
        requireNonBlank(audience, "audience");
        Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(clockSkew, "clockSkew");
        if (clockSkew.isNegative()) {
            throw new IllegalArgumentException("clockSkew must not be negative: " + clockSkew);
        }
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(keys).jwsAlgorithm(algorithm).build();
        JwtTimestampValidator times = new JwtTimestampValidator(clockSkew);
        times.setClock(clock);
        times.setAllowEmptyExpiryClaim(false);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(List.of(
                types,
                times,
                new JwtIssuerValidator(issuer),
                new JwtClaimValidator<>("aud", (Object aud) -> aud instanceof List<?> list && list.contains(audience)))));
        return decoder;
    }

    /**
     * Convenience overload of {@link #decoder(JWKSource, SignatureAlgorithm, JwtTypeValidator, String, String, Clock)} where the server's public URL is both issuer and audience.
     *
     * @param keys      the public keys that verify token signatures
     * @param algorithm the required JWS signature algorithm
     * @param types     judges the {@code typ} header
     * @param serverUrl the public URL used as both issuer and audience; must not be blank
     * @param clock     the clock used for expiration validation
     * @return a configured {@link JwtDecoder}
     * @throws NullPointerException when any argument is null
     * @throws IllegalArgumentException when {@code serverUrl} is blank
     */
    public static JwtDecoder decoder(JWKSource<SecurityContext> keys, SignatureAlgorithm algorithm, JwtTypeValidator types, String serverUrl, Clock clock) {
        return decoder(keys, algorithm, types, serverUrl, serverUrl, clock, Duration.ZERO);
    }

    /**
     * Convenience overload of {@link #decoder(JWKSource, SignatureAlgorithm, JwtTypeValidator, String, String, Clock, Duration)} where the server's public URL is both issuer and audience.
     *
     * @param keys      the public keys that verify token signatures
     * @param algorithm the required JWS signature algorithm
     * @param types     judges the {@code typ} header
     * @param serverUrl the public URL used as both issuer and audience; must not be blank
     * @param clock     the clock used for expiration validation
     * @param clockSkew non-negative clock skew tolerance applied to timestamp validation
     * @return a configured {@link JwtDecoder}
     * @throws NullPointerException when any argument is null
     * @throws IllegalArgumentException when {@code serverUrl} is blank, or when {@code clockSkew} is negative
     */
    public static JwtDecoder decoder(JWKSource<SecurityContext> keys, SignatureAlgorithm algorithm, JwtTypeValidator types, String serverUrl, Clock clock, Duration clockSkew) {
        return decoder(keys, algorithm, types, serverUrl, serverUrl, clock, clockSkew);
    }

    /**
     * Builds a JWT authentication converter backed by a caller-supplied principal resolver with no granted authorities.
     *
     * @param <P>      the principal type produced for accepted tokens
     * @param resolver resolves a verified {@link Jwt} to a principal, or empty to reject with {@link BadCredentialsException}
     * @return a Spring Security {@link Converter} from {@link Jwt} to {@link AbstractAuthenticationToken}
     * @throws NullPointerException when {@code resolver} is null
     */
    public static <P> Converter<Jwt, AbstractAuthenticationToken> authentication(Function<Jwt, Optional<P>> resolver) {
        return authentication(resolver, _ -> List.of());
    }

    /**
     * Builds a JWT authentication converter backed by caller-supplied principal and granted-authority resolvers.
     *
     * @param <P>                 the principal type produced for accepted tokens
     * @param resolver            resolves a verified {@link Jwt} to a principal, or empty to reject with {@link BadCredentialsException}
     * @param authoritiesResolver extracts granted authorities from an accepted {@link Jwt}
     * @return a Spring Security {@link Converter} from {@link Jwt} to {@link AbstractAuthenticationToken}
     * @throws NullPointerException when {@code resolver} or {@code authoritiesResolver} is null
     */
    public static <P> Converter<Jwt, AbstractAuthenticationToken> authentication(
            Function<Jwt, Optional<P>> resolver,
            Function<Jwt, Collection<? extends GrantedAuthority>> authoritiesResolver) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(authoritiesResolver, "authoritiesResolver");
        return token -> {
            Objects.requireNonNull(token, "token");
            P principal = resolver.apply(token).orElseThrow(() -> new BadCredentialsException("The token is not accepted."));
            Collection<? extends GrantedAuthority> authorities = Objects.requireNonNull(authoritiesResolver.apply(token), "authorities");
            return UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
        };
    }

    /**
     * Builds a JWT authentication converter that extracts a non-blank {@code sub} claim and a non-blank string secondary claim {@code claimName},
     * checks {@code active}, and builds the principal via {@code principalFactory} with no granted authorities.
     * Rejects missing, blank, or non-string claims with {@link BadCredentialsException}.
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
        return authentication(claimName, active, principalFactory, _ -> List.of());
    }

    /**
     * Builds a JWT authentication converter that extracts a non-blank {@code sub} claim and a non-blank string secondary claim {@code claimName},
     * checks {@code active}, builds the principal via {@code principalFactory}, and extracts granted authorities via {@code authoritiesResolver}.
     * Rejects missing, blank, or non-string claims with {@link BadCredentialsException}.
     *
     * @param <P>                 the principal type produced for accepted tokens
     * @param claimName           the required string claim name paired with {@code sub}; must not be blank
     * @param active              predicate checking whether {@code (subject, claimValue)} is currently active
     * @param principalFactory    factory creating the principal from {@code (subject, claimValue)}
     * @param authoritiesResolver extracts granted authorities from an accepted {@link Jwt}
     * @return a Spring Security {@link Converter} from {@link Jwt} to {@link AbstractAuthenticationToken}
     * @throws NullPointerException when {@code claimName}, {@code active}, {@code principalFactory}, or {@code authoritiesResolver} is null
     * @throws IllegalArgumentException when {@code claimName} is blank
     */
    public static <P> Converter<Jwt, AbstractAuthenticationToken> authentication(
            String claimName,
            BiPredicate<String, String> active,
            BiFunction<String, String, P> principalFactory,
            Function<Jwt, Collection<? extends GrantedAuthority>> authoritiesResolver) {
        requireNonBlank(claimName, "claimName");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(principalFactory, "principalFactory");
        Objects.requireNonNull(authoritiesResolver, "authoritiesResolver");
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
        }, authoritiesResolver);
    }

    private static void requireNonBlank(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank.");
        }
    }
}
