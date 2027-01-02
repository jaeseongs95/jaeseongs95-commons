// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
@Isolated("changes the default locale of the JVM")
class VerifiedEmailUserServiceTest {
    private static final String ISSUER_A = "https://issuer-a.example";
    private static final String ISSUER_B = "https://issuer-b.example";
    private static final String OWNER = "Owner@Example.Test";
    private static final String UNVERIFIED = "app_email_unverified";
    private static final String REFUSED = "app_not_listed";
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    private static VerifiedEmailUserService service(Set<VerifiedEmailUserService.Account> accounts) {
        return new VerifiedEmailUserService(accounts, List.of(new SimpleGrantedAuthority("ROLE_OWNER")), UNVERIFIED, REFUSED);
    }

    private static VerifiedEmailUserService owner(String email) {
        return service(Set.of(new VerifiedEmailUserService.Account(" " + ISSUER_A + " ", " " + email + " ")));
    }

    private static OidcUserRequest request(String issuer, String subject, Consumer<OidcIdToken.Builder> tweak) {
        ClientRegistration registration = ClientRegistration.withRegistrationId("mock").clientId("client")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri("https://app.example/login/oauth2/code/mock")
                .authorizationUri(issuer + "/authorize").tokenUri(issuer + "/token").build();
        OAuth2AccessToken access = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "access-token", NOW, NOW.plusSeconds(60));
        OidcIdToken.Builder id = OidcIdToken.withTokenValue("id-token").issuer(issuer).subject(subject).issuedAt(NOW).expiresAt(NOW.plusSeconds(60))
                .claim("email_verified", true);
        tweak.accept(id);
        return new OidcUserRequest(registration, access, id.build());
    }

    private static void assertRefused(VerifiedEmailUserService service, OidcUserRequest request, String code) {
        assertThatThrownBy(() -> service.loadUser(request)).isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                refused -> assertThat(refused.getError().getErrorCode()).isEqualTo(code));
    }

    // TODO-CASE A verified listed e-mail signs in at its own issuer in any letter case and gets the given authorities.
    @Test
    void aListedAddressSignsInAtItsIssuer() {
        OidcUser user = owner(OWNER).loadUser(request(ISSUER_A, "any-subject", id -> id.claim("email", "OWNER@example.TEST")));

        assertThat(user.getSubject()).isEqualTo("any-subject");
        assertThat(user.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_OWNER");
    }

    // TODO-CASE The same address of another issuer, or another address, is refused with the code for an unlisted account.
    @Test
    void anotherIssuerOrAddressIsRefused() {
        assertRefused(owner(OWNER), request(ISSUER_B, "any", id -> id.claim("email", OWNER)), REFUSED);
        assertRefused(owner(OWNER), request(ISSUER_A, "subject-1", id -> id.claim("email", "other@example.test")), REFUSED);
    }

    // TODO-CASE A token without an e-mail address or with an unverified one is refused with the code for an unverified address.
    @Test
    void anUnverifiedAddressIsRefused() {
        assertRefused(owner(OWNER), request(ISSUER_A, "subject-1", _ -> {
        }), UNVERIFIED);
        assertRefused(owner(OWNER), request(ISSUER_A, "s", id -> id.claim("email", OWNER).claim("email_verified", false)), UNVERIFIED);
    }

    // TODO-CASE With no account nobody signs in, and an account or a code may not be blank.
    @Test
    void anEmptyListLetsNobodyIn() {
        assertRefused(service(Set.of()), request(ISSUER_A, "s", id -> id.claim("email", OWNER)), REFUSED);
        assertThatThrownBy(() -> new VerifiedEmailUserService.Account(" ", OWNER)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VerifiedEmailUserService.Account(ISSUER_A, " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VerifiedEmailUserService(Set.of(), List.of(), " ", REFUSED)).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE The address comparison does not depend on the default locale of the JVM (Turkish I).
    @Test
    void theComparisonDoesNotDependOnTheLocale() {
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            VerifiedEmailUserService service = owner("ILKER@Example.Test");

            assertThat(service.loadUser(request(ISSUER_A, "s", id -> id.claim("email", "ilker@example.test")))).isNotNull();
            assertThat(service.loadUser(request(ISSUER_A, "s", id -> id.claim("email", "ILKER@EXAMPLE.TEST")))).isNotNull();
        } finally {
            Locale.setDefault(before);
        }
    }
}
