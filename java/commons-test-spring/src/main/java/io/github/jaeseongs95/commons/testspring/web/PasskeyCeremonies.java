// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.testspring.web;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.test.SoftwarePasskey;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The browser side of the passkey ceremonies against the endpoints of Spring Security's WebAuthn support, as the script of a passkey page plays them: the bodies of the registration and of the
 * sign-in, and the two whole ceremonies with a {@link SoftwarePasskey}.
 */
public final class PasskeyCeremonies {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Where a passkey is registered.
     *
     * @param enrolmentPage the page whose CSRF token the registration sends
     * @param options where the options of a registration are asked for
     * @param registration where the new credential is posted
     */
    public record Paths(String enrolmentPage, String options, String registration) {

        /**
         * The endpoints that Spring Security serves by default.
         *
         * @param enrolmentPage the page of the application that registers a passkey
         * @return the paths
         */
        public static Paths springDefaults(String enrolmentPage) {
            return new Paths(enrolmentPage, "/webauthn/register/options", "/webauthn/register");
        }
    }

    private final Paths paths;
    private final String rpId;
    private final String origin;

    /**
     * The ceremonies of one relying party.
     *
     * @param paths where a passkey is registered; the sign-in paths are those of the browser
     * @param rpId relying party id
     * @param origin the origin that the browser names
     */
    public PasskeyCeremonies(Paths paths, String rpId, String origin) {
        this.paths = Objects.requireNonNull(paths, "paths");
        this.rpId = Objects.requireNonNull(rpId, "rpId");
        this.origin = Objects.requireNonNull(origin, "origin");
    }

    /**
     * The body a script posts to sign in.
     *
     * @param assertion what the passkey answered
     * @return the JSON
     */
    public static String loginBody(SoftwarePasskey.Assertion assertion) {
        ObjectNode body = JSON.createObjectNode().put("id", assertion.credentialId()).put("rawId", assertion.credentialId());
        body.putObject("response").put("authenticatorData", assertion.authenticatorData()).put("clientDataJSON", assertion.clientDataJson())
                .put("signature", assertion.signature());
        body.put("credType", "public-key").putObject("clientExtensionResults");
        return JSON.writeValueAsString(body);
    }

    /**
     * The body a script posts to register a credential.
     *
     * @param registration what the passkey answered
     * @param label the name the owner gives the passkey
     * @return the JSON
     */
    public static String registrationBody(SoftwarePasskey.Registration registration, String label) {
        ObjectNode body = JSON.createObjectNode();
        ObjectNode publicKey = body.putObject("publicKey");
        ObjectNode credential = publicKey.putObject("credential").put("id", registration.credentialId()).put("rawId", registration.credentialId());
        credential.putObject("response").put("attestationObject", registration.attestationObject()).put("clientDataJSON", registration.clientDataJson())
                .putArray("transports");
        credential.put("type", "public-key").putObject("clientExtensionResults");
        publicKey.put("label", label);
        return JSON.writeValueAsString(body);
    }

    /**
     * Registers a passkey in a browser that may enrol one: the options, then the credential; both must succeed.
     *
     * @param enrolling the browser
     * @param passkey the authenticator
     * @param label name of the passkey
     * @throws Exception if the application throws
     */
    public void register(MvcBrowser enrolling, SoftwarePasskey passkey, String label) throws Exception {
        String csrf = enrolling.csrfOf(paths.enrolmentPage());
        String challenge = challenge(enrolling, paths.options(), csrf);
        JsonNode answer = answer(enrolling, paths.registration(), csrf, registrationBody(passkey.registration(challenge, rpId, origin), label));
        assertTrue(answer.path("success").booleanValue(false), () -> "the registration did not succeed: " + answer);
    }

    /**
     * Signs a browser in with a passkey; it must succeed.
     *
     * @param browser the browser, not signed in
     * @param passkey a registered authenticator
     * @return the same browser, signed in
     * @throws Exception if the application throws
     */
    public MvcBrowser signIn(MvcBrowser browser, SoftwarePasskey passkey) throws Exception {
        String csrf = browser.csrfOf(browser.paths().page());
        String challenge = challenge(browser, browser.paths().passkeyOptions(), csrf);
        JsonNode answer = answer(browser, browser.paths().passkeySignIn(), csrf, loginBody(passkey.assertion(challenge, rpId, origin)));
        assertTrue(answer.path("authenticated").booleanValue(false), () -> "the passkey did not sign in: " + answer);
        return browser;
    }

    private static String challenge(MvcBrowser browser, String path, String csrf) throws Exception {
        return answer(browser, path, csrf, null).path("challenge").asString();
    }

    private static JsonNode answer(MvcBrowser browser, String path, String csrf, @Nullable String body) throws Exception {
        return JSON.readTree(browser.perform(browser.json(path, csrf, body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
}
