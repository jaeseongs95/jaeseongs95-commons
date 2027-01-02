// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.server.oauth2;

import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

/**
 * The client repository that the configurer of Spring Authorization Server requires, for an application that reads and writes its clients itself and replaces the providers that would ask here:
 * it finds no client and stores none.
 *
 * <p>Needs {@code org.springframework.security:spring-security-oauth2-authorization-server}, which this module does not bring.
 */
public final class NoRegisteredClients implements RegisteredClientRepository {
    /** Creates the repository. */
    public NoRegisteredClients() {
    }

    /**
     * Refuses.
     *
     * @throws UnsupportedOperationException always
     */
    @Override
    public void save(RegisteredClient registeredClient) {
        throw new UnsupportedOperationException("This repository stores no client.");
    }

    @Override
    public @Nullable RegisteredClient findById(String id) {
        return null;
    }

    @Override
    public @Nullable RegisteredClient findByClientId(String clientId) {
        return null;
    }
}
