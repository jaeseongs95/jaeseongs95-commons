// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.util.Objects;
import java.util.Set;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseProduct;

/**
 * What is asked of a JDBC URL that did not come through a {@link DatabaseConnectionConfig}, which checks its own. A caller that connects from settings of its own names the
 * check, also when it is none: nothing is skipped by being left out. The check reads the URL, not the extra properties of the connection.
 */
@FunctionalInterface
public interface UrlCheck {
    /**
     * Refuses a URL.
     *
     * @param url the JDBC URL
     * @throws DatabaseException when the URL is refused
     */
    void check(String url);

    /**
     * The rules of {@link DatabaseConnectionConfig}: the product, the form of the URL and the options it may carry, no password in it, and TLS by {@code policy}.
     *
     * @param policy whether plaintext is allowed on a loopback address
     * @param refused the products the application does not take
     * @return the check
     */
    static UrlCheck of(DatabaseConnectionConfig.TlsPolicy policy, Set<DatabaseProduct> refused) {
        Objects.requireNonNull(policy, "policy");
        Set<DatabaseProduct> products = Set.copyOf(refused);
        return url -> DatabaseConnectionConfig.checkUrl(url, policy, products);
    }

    /**
     * No check: for a URL that is not the user's input (an embedded database of the application's own).
     *
     * @return the check that takes every URL
     */
    static UrlCheck none() {
        return _ -> {
        };
    }
}
