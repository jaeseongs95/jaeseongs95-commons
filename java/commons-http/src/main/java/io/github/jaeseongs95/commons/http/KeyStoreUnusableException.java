// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.http;

import java.io.Serial;

/** A key store or trust store that {@link CallerNetwork} cannot use. The message names the property only: neither the password nor what the store threw. */
public final class KeyStoreUnusableException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** The property of the store. */
    private final String property;

    KeyStoreUnusableException(String property, Exception cause) {
        super("the store of " + property + " cannot be used", cause);
        this.property = property;
    }

    /**
     * The system property that names the store.
     *
     * @return {@code javax.net.ssl.trustStore} or {@code javax.net.ssl.keyStore}
     */
    public String property() {
        return property;
    }
}
