// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

import java.util.Objects;

/**
 * The principal of an authenticated request.
 *
 * @param personId       the server's id of the person
 * @param installationId the server's id of the installation the request came from
 * @param viewScope      whose records the request may read
 */
public record AuthenticatedPrincipal(String personId, String installationId, ViewScope viewScope) {
    public AuthenticatedPrincipal {
        requireText(personId, "personId");
        requireText(installationId, "installationId");
        Objects.requireNonNull(viewScope, "viewScope");
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
