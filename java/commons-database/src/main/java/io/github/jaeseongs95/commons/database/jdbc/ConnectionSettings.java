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
 * @param password gives the account's password when a data source is made; the array it gives is cleared after use. When it gives {@code null} the driver is given no password
 *     (trust authentication, a password file of the driver's own)
 * @param schema the schema of unqualified names, set on every new connection; {@code null} leaves the account's
 * @param extra further properties of the driver, those of its default chain included; the library's own (those that keep row values out of error messages) win over them
 */
public record ConnectionSettings(String url, String user, Supplier<char @Nullable []> password, @Nullable String schema, Properties extra) {
    /** Checks that nothing required is missing and copies the properties. */
    public ConnectionSettings {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(password, "password");
        extra = flattened(extra);
    }

    /** Names the account and the schema: the URL and the properties may hold a secret. */
    @Override
    public String toString() {
        return "ConnectionSettings[user=" + user + ", schema=" + schema + "]";
    }

    /** A driver reads a Properties as a map, which does not see the default chain; so the names of the chain become entries of their own. */
    private static Properties flattened(Properties source) {
        Properties flat = new Properties();
        flat.putAll(source);
        for (String name : source.stringPropertyNames()) {
            if (!flat.containsKey(name)) {
                flat.setProperty(name, Objects.requireNonNull(source.getProperty(name), name));
            }
        }
        return flat;
    }
}
