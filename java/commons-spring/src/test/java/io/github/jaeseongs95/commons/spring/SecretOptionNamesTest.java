// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyNameException;
import org.veridger.adapter.junit5.VeridgerKind;

/** An option of a command line is compared with the names of secrets as Spring Boot compares property names. */
@VeridgerKind("UNIT")
class SecretOptionNamesTest {
    private static final String REGISTRATION = "spring.security.oauth2.client.registration";
    private static final SecretOptionNames SECRETS = new SecretOptionNames(
            Set.of("app.jdbc.password", "app.mcp.token", "app.admin.token", "app.admin.agent-token"),
            Map.of("token", "token", "ci-token", "ci-token", "app.ci.token", "APP_CI_TOKEN"), REGISTRATION, "client-secret");

    // TODO-CASE each secret is found in every spelling that Spring Boot binds to it and is reported by its declared name
    @ParameterizedTest
    @CsvSource({
        "app.jdbc.password, app.jdbc.password",
        "app.mcp.token, app.mcp.token",
        "app.admin.token, app.admin.token",
        "app.admin.agent-token, app.admin.agent-token",
        "token, token",
        "ci-token, ci-token",
        "app.ci.token, APP_CI_TOKEN",
        "APP.JDBC.PASSWORD, app.jdbc.password",
        "app.mcp.Token, app.mcp.token",
        "app.admin.agentToken, app.admin.agent-token",
        "app.admin.agent_token, app.admin.agent-token",
        "app.admin.AGENT-TOKEN, app.admin.agent-token",
        "spring.security.oauth2.client.registration.google.client-secret, spring.security.oauth2.client.registration.<id>.client-secret",
        "spring.security.oauth2.client.registration.my-idp.clientSecret, spring.security.oauth2.client.registration.<id>.client-secret",
        "spring.security.oauth2.client.registration[google].client-secret, spring.security.oauth2.client.registration.<id>.client-secret",
        "Spring.Security.OAuth2.Client.Registration.Second.CLIENT_SECRET, spring.security.oauth2.client.registration.<id>.client-secret",
        "spring.security.oauth2.client.registration.a.b.client-secret, spring.security.oauth2.client.registration.<id>.client-secret",
        "spring.application.json, spring.application.json",
        "Spring.Application.JSON, spring.application.json"})
    void aSecretIsFoundInEverySpelling(String option, String name) {
        assertEquals(Optional.of(name), SECRETS.refused(option));
    }

    // TODO-CASE a path, a URL, a user name, a client id, a name that only looks like a secret and the empty name are not found
    @ParameterizedTest
    @ValueSource(strings = {"app.secrets.home", "app.secrets.instance", "app.secrets.directory", "app.jdbc.url", "app.jdbc.username", "app.jdbc.pool-size",
        "app.mcp.allowed-hosts", "app.mcp.tokens", "app.mcp.token.x", "app.jdbc.passwords", "app.admin.driver-directory", "app.admin.agent", "app.import.source.username",
        "spring.security.oauth2.client.registration.google.client-id", "spring.security.oauth2.client.registration.client-secret",
        "spring.security.oauth2.client.registration", "spring.security.oauth2.client.provider.google.issuer-uri",
        "spring.security.oauth2.client.registration.google.scope", "spring.application", "spring.application.name", "spring.config.import", "debug", "trace", "x", ""})
    void otherOptionsAreNotFound(String option) {
        assertEquals(Optional.empty(), SECRETS.refused(option));
    }

    // TODO-CASE the names are copied and a name that is no property name is refused when the set is made
    @Test
    void theNamesAreCopiedAndChecked() {
        Set<String> named = new HashSet<>(Set.of("app.token"));
        Map<String, String> cliOnly = new HashMap<>(Map.of("token", "token"));
        SecretOptionNames secrets = new SecretOptionNames(named, cliOnly, REGISTRATION, "client-secret");
        named.clear();
        cliOnly.clear();

        assertEquals(Optional.of("app.token"), secrets.refused("app.token"));
        assertEquals(Optional.of("token"), secrets.refused("token"));
        assertThrows(InvalidConfigurationPropertyNameException.class, () -> new SecretOptionNames(Set.of("App.Token"), Map.of(), REGISTRATION, "client-secret"));
        assertThrows(InvalidConfigurationPropertyNameException.class, () -> new SecretOptionNames(Set.of(), Map.of(), REGISTRATION, "Client_Secret"));
    }
}
