// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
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
 * What a server gives Spring Security's JWT resource server to judge its access tokens: the decoder, which accepts a Bearer JWT that the server's own key signed, for this server and not
 * expired, and the converter, which lets in only a token of an installation that is still active. A token reads the records of its own person only.
 *
 * @see <a href="https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html">OAuth 2.0 Resource Server JWT</a>
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AccessTokens {
    /**
     * The decoder of the server's access tokens. The server signed them itself, so its own clock judges the times with no allowance.
     *
     * @param keys      the public keys the server signs with, and those it signed with a short while ago
     * @param serverUrl the public URL of the server, which is both issuer and audience of its tokens
     */
    public static JwtDecoder decoder(JWKSource<SecurityContext> keys, String serverUrl, Clock clock) {
        Objects.requireNonNull(serverUrl, "serverUrl");
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSource(keys).jwsAlgorithm(SignatureAlgorithm.ES256).build();
        JwtTimestampValidator times = new JwtTimestampValidator(Duration.ZERO);
        times.setClock(clock);
        times.setAllowEmptyExpiryClaim(false);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(List.of(times, new JwtIssuerValidator(serverUrl),
                new JwtClaimValidator<List<String>>("aud", audience -> audience.contains(serverUrl)))));
        return decoder;
    }

    /**
     * The authentication of a verified token: its principal is the {@link AuthenticatedPrincipal} that the services read, with no authority. It is asked on every
     * request whether the installation is still active, and refuses when it is not.
     *
     * @param principals        tells whether the installation is still active
     * @param installationClaim the name of the claim of an access token that names the installation; the subject names the person
     */
    public static Converter<Jwt, AbstractAuthenticationToken> authentication(ActivePrincipals principals, String installationClaim) {
        Objects.requireNonNull(installationClaim, "installationClaim");
        return token -> {
            String person = token.getSubject();
            String installation = token.getClaimAsString(installationClaim);
            if (person == null || installation == null || !principals.isActive(person, installation)) {
                throw new BadCredentialsException("The token is not one of an active installation.");
            }
            return UsernamePasswordAuthenticationToken.authenticated(new AuthenticatedPrincipal(person, installation, ViewScope.SELF), null, List.of());
        };
    }
}
