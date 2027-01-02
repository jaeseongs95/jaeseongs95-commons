// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.oauth2;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Lets in only the OpenID Connect users of a list of accounts: an e-mail address that the provider says it verified, at one issuer. An address means something only inside the issuer that verified
 * it, so it counts for its own issuer and no other. Spring Security has validated the ID token when this is called; the user info endpoint is not asked. Addresses are compared without surrounding
 * white space and in lower case ({@link Locale#ROOT}).
 *
 * <p>Needs {@code org.springframework.security:spring-security-oauth2-client}, which this module does not bring.
 */
public final class VerifiedEmailUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {
    /**
     * An account that may sign in.
     *
     * @param issuer the issuer as its ID tokens name it
     * @param email the e-mail address at that issuer
     */
    public record Account(String issuer, String email) {
        /**
         * Normalizes both values.
         *
         * @throws IllegalArgumentException when one is blank
         * @throws NullPointerException when one is null
         */
        public Account {
            issuer = issuer.strip();
            email = email.strip().toLowerCase(Locale.ROOT);
            if (issuer.isEmpty() || email.isEmpty()) {
                throw new IllegalArgumentException("an account needs an issuer and an e-mail address");
            }
        }
    }

    private final Set<Account> accounts;
    private final List<GrantedAuthority> authorities;
    private final String unverifiedCode;
    private final String refusedCode;

    /**
     * Creates the service.
     *
     * @param accounts who may sign in; empty lets nobody in
     * @param authorities what a signed-in user is granted
     * @param unverifiedCode the OAuth error code for a token without a verified e-mail address
     * @param refusedCode the OAuth error code for a verified address that is not on the list
     * @throws IllegalArgumentException when a code is blank
     * @throws NullPointerException when an argument is null
     */
    public VerifiedEmailUserService(Set<Account> accounts, List<GrantedAuthority> authorities, String unverifiedCode, String refusedCode) {
        this.accounts = Set.copyOf(accounts);
        this.authorities = List.copyOf(authorities);
        this.unverifiedCode = requireCode(unverifiedCode, "unverifiedCode");
        this.refusedCode = requireCode(refusedCode, "refusedCode");
    }

    private static String requireCode(String code, String name) {
        if (Objects.requireNonNull(code, name).isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank.");
        }
        return code;
    }

    /**
     * The user of the ID token.
     *
     * @throws OAuth2AuthenticationException with one of the two codes when the user may not sign in
     */
    @Override
    public OidcUser loadUser(OidcUserRequest request) {
        OidcIdToken token = request.getIdToken();
        String email = token.getEmail();
        if (!Boolean.TRUE.equals(token.getEmailVerified()) || email == null || email.isBlank()) {
            throw new OAuth2AuthenticationException(new OAuth2Error(unverifiedCode));
        }
        // No account has a blank issuer, so a token without one is on no list.
        if (!accounts.contains(new Account(String.valueOf(token.getIssuer()), email))) {
            throw new OAuth2AuthenticationException(new OAuth2Error(refusedCode));
        }
        return new DefaultOidcUser(authorities, token);
    }
}
