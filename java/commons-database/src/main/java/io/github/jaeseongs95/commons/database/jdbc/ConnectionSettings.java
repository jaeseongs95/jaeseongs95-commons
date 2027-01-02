// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.util.Objects;
import java.util.Properties;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

/**
 * One account of one database, from settings of the caller's own.
 *
 * @param url the JDBC URL
 * @param user the account
 * @param password gives the account's password when a data source is made; the array it gives is cleared after use
 * @param schema the schema of unqualified names, set on every new connection; {@code null} leaves the account's
 * @param extra further properties of the driver; the library's own (those that keep row values out of error messages) win over them
 */
public record ConnectionSettings(String url, String user, Supplier<char[]> password, @Nullable String schema, Properties extra) {
    /** Checks that nothing required is missing and copies the properties. */
    public ConnectionSettings {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(password, "password");
        extra = (Properties) extra.clone();
    }

    /** Names the account and the schema: the URL and the properties may hold a secret. */
    @Override
    public String toString() {
        return "ConnectionSettings[user=" + user + ", schema=" + schema + "]";
    }
}
