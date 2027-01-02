// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.oauth2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class NoRegisteredClientsTest {
    // TODO-CASE The empty client repository finds no client and refuses to store one.
    @Test
    void findsNothingAndStoresNothing() {
        NoRegisteredClients clients = new NoRegisteredClients();
        RegisteredClient client = RegisteredClient.withId("id").clientId("client").authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).build();

        assertThatThrownBy(() -> clients.save(client)).isInstanceOf(UnsupportedOperationException.class);
        assertThat(clients.findById("id")).isNull();
        assertThat(clients.findByClientId("client")).isNull();
    }
}
