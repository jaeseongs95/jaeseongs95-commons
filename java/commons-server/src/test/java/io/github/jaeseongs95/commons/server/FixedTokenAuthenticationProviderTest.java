// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.instruction.InvokeInstruction;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class FixedTokenAuthenticationProviderTest {
    private static final String TOKEN = "0123456789abcdef";

    private static FixedTokenAuthenticationProvider provider(@Nullable String token) {
        return new FixedTokenAuthenticationProvider(token, 16, "app.token", "agent", List.of("ROLE_AGENT"));
    }

    // TODO-CASE A missing, blank or short token is refused at start with the setting name and never the value.
    @Test
    void aWeakTokenIsAConfigurationError() {
        for (String token : new String[] {null, " ".repeat(16), "secret-value-15"}) {
            assertThatThrownBy(() -> provider(token)).isInstanceOf(IllegalArgumentException.class).hasMessage("app.token must be set to at least 16 characters");
        }
    }

    // TODO-CASE The configured token authenticates the named caller with its authorities; sixteen characters are enough.
    @Test
    void theRightTokenNamesTheCaller() {
        Authentication caller = Objects.requireNonNull(provider(TOKEN).authenticate(new BearerTokenAuthenticationToken(TOKEN)));

        assertThat(caller.isAuthenticated()).isTrue();
        assertThat(caller.getName()).isEqualTo("agent");
        assertThat(caller.getCredentials()).isNull();
        assertThat(caller.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_AGENT");
    }

    // TODO-CASE Another token is refused, and an unpaired surrogate is not the same as a question mark.
    @Test
    void anotherTokenIsRefused() {
        assertThatThrownBy(() -> provider(TOKEN).authenticate(new BearerTokenAuthenticationToken(TOKEN + "0")))
                .isInstanceOf(BadCredentialsException.class).hasMessage("The bearer token is not valid.");
        assertThatThrownBy(() -> provider(TOKEN + "?").authenticate(new BearerTokenAuthenticationToken(TOKEN + "\ud800")))
                .isInstanceOf(BadCredentialsException.class);
    }

    // TODO-CASE Only bearer tokens are supported.
    @Test
    void onlyBearerTokensAreSupported() {
        assertThat(provider(TOKEN).supports(BearerTokenAuthenticationToken.class)).isTrue();
        assertThat(provider(TOKEN).supports(UsernamePasswordAuthenticationToken.class)).isFalse();
    }

    // TODO-CASE The tokens are compared with MessageDigest.isEqual, which takes the same time whatever the input is.
    @Test
    void theComparisonTakesConstantTime() throws IOException {
        byte[] code;
        try (InputStream in = Objects.requireNonNull(FixedTokenAuthenticationProvider.class.getResourceAsStream("FixedTokenAuthenticationProvider.class"))) {
            code = in.readAllBytes();
        }

        assertThat(ClassFile.of().parse(code).methods()).filteredOn(method -> method.methodName().equalsString("authenticate"))
                .anySatisfy(method -> assertThat(method.code().orElseThrow().elementList()).anyMatch(element -> element instanceof InvokeInstruction call
                        && call.owner().asInternalName().equals("java/security/MessageDigest") && call.name().equalsString("isEqual")));
    }
}
