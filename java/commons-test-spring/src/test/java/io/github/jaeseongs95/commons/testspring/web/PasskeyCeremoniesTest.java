// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.SoftwarePasskey;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The ceremonies post what the script of a passkey page posts. */
@VeridgerKind("UNIT")
class PasskeyCeremoniesTest {
    private static final PasskeyCeremonies CEREMONIES = new PasskeyCeremonies(PasskeyCeremonies.Paths.springDefaults("/enrol"), "example.test", "https://example.test");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String clientData(JsonNode response) {
        return new String(Base64.getUrlDecoder().decode(response.path("clientDataJSON").asString()), StandardCharsets.UTF_8);
    }

    private static MvcBrowser browser(SignInSite site) {
        return new MvcBrowser(MockMvcBuilders.standaloneSetup(site).build(), LoginPaths.springDefaults("/probe"), Documents.FIELDS);
    }

    // TODO-CASE Registration and sign-in post the credential of the passkey over the challenge, origin and label of the ceremony.
    @Test
    void bothCeremoniesPostTheAnswerOfThePasskey() throws Exception {
        SignInSite site = new SignInSite(true);
        SoftwarePasskey passkey = new SoftwarePasskey();
        MvcBrowser browser = browser(site);

        CEREMONIES.register(browser, passkey, "the \"first\" one");
        assertSame(browser, CEREMONIES.signIn(browser, passkey));

        JsonNode registered = JSON.readTree(site.posted.getFirst()).path("publicKey");
        assertEquals("the \"first\" one", registered.path("label").asString());
        assertEquals(passkey.credentialId(), registered.path("credential").path("rawId").asString());
        assertEquals(SoftwarePasskey.clientData("webauthn.create", "c2FsdA", "https://example.test"), clientData(registered.path("credential").path("response")));
        JsonNode signedIn = JSON.readTree(site.posted.get(1));
        assertEquals(passkey.credentialId(), signedIn.path("id").asString());
        assertEquals(SoftwarePasskey.clientData("webauthn.get", "c2FsdA", "https://example.test"), clientData(signedIn.path("response")));
    }

    // TODO-CASE A ceremony that the application refuses fails the test.
    @Test
    void aRefusedCeremonyFails() {
        MvcBrowser browser = browser(new SignInSite(false));

        assertThrows(AssertionError.class, () -> CEREMONIES.signIn(browser, new SoftwarePasskey()));
        assertThrows(AssertionError.class, () -> CEREMONIES.register(browser, new SoftwarePasskey(), "none"));
    }
}
