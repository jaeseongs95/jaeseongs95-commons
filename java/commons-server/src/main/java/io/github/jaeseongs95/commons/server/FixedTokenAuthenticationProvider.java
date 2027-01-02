// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.security.MessageDigest;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;

import io.github.jaeseongs95.commons.base.Digests;

/**
 * Accepts the one configured bearer token. Both tokens are hashed first and the digests are compared with {@link MessageDigest#isEqual}, which takes the same time whatever the input is, so neither
 * the content nor the length of the token can be guessed from the response time. The token is never written to a message.
 *
 * <p>Needs {@code org.springframework.security:spring-security-oauth2-resource-server}, which this module does not bring.
 */
public final class FixedTokenAuthenticationProvider implements AuthenticationProvider {
    private final byte[] expected;
    private final String principal;
    private final List<SimpleGrantedAuthority> authorities;

    /**
     * Creates the provider.
     *
     * @param token the configured token, or null when none is configured
     * @param minLength the fewest characters a token may have
     * @param settingName the name of the setting of the token, for the message
     * @param principal the name of the caller that presents the token
     * @param authorities what that caller is granted
     * @throws IllegalArgumentException when the token is missing, blank or shorter than {@code minLength}; the message names the setting and never the value
     * @throws NullPointerException when an argument other than {@code token} is null
     */
    public FixedTokenAuthenticationProvider(@Nullable String token, int minLength, String settingName, String principal, List<String> authorities) {
        Objects.requireNonNull(settingName, "settingName");
        if (token == null || token.isBlank() || token.length() < minLength) {
            throw new IllegalArgumentException(settingName + " must be set to at least " + minLength + " characters");
        }
        this.expected = digest(token);
        this.principal = Objects.requireNonNull(principal, "principal");
        this.authorities = authorities.stream().map(SimpleGrantedAuthority::new).toList();
    }

    /**
     * Authenticates a bearer token.
     *
     * @throws BadCredentialsException when it is not the configured token
     */
    @Override
    public Authentication authenticate(Authentication authentication) {
        BearerTokenAuthenticationToken presented = (BearerTokenAuthenticationToken) authentication;
        if (!MessageDigest.isEqual(expected, digest(presented.getToken()))) {
            throw new BadCredentialsException("The bearer token is not valid.");
        }
        return UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities);
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return BearerTokenAuthenticationToken.class.isAssignableFrom(authentication);
    }

    private static byte[] digest(String token) {
        return Digests.sha256(Digests.textBytes(token));
    }
}
