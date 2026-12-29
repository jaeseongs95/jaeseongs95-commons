// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.server;

/** What a token cannot tell by itself: whether the installation is still registered and not revoked, and whether the person may still use the server. Asked on every request. */
@FunctionalInterface
public interface ActivePrincipals {
    boolean isActive(String personId, String installationId);
}
