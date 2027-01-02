// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.nio.file.Path;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig.TlsPolicy;

/**
 * Connection settings for a database the application does not start: the user's JDBC URL, the one account, the file that holds its password and the user's JDBC driver, as the
 * user gives them.
 *
 * <p>It does not prepare anything: the user created the database and the one account, which owns the schemas and runs the migrations and the application statements. The TLS
 * rule is enforced by {@link DatabaseConnectionConfig}: a URL that asks for no TLS (no sslmode) is plain text, and plain text is accepted only for an IP-literal loopback
 * host.
 */
public final class RemoteConfigProvider implements DatabaseConfigProvider {
    private final String jdbcUrl;
    private final String ownerUser;
    private final @Nullable Path ownerPasswordRef;
    private final @Nullable Path driverPath;
    private final int poolSize;
    /** How the link is protected as the user chose it; null where the URL tells. */
    private final @Nullable TlsPolicy chosenPolicy;

    private final Set<DatabaseProduct> refused;

    /**
     * The link the user gave: the protection is the one they chose, and {@link DatabaseConnectionConfig} holds the URL to it. With no choice ({@code null}) the URL
     * tells.
     *
     * @param jdbcUrl the user's JDBC URL
     * @param ownerUser the one account of the application
     * @param ownerPasswordRef the file whose first line is that account's password; {@code null} only for an H2 memory database
     * @param driverPath the user's JDBC driver jar or folder of jars; {@code null} only for an H2 memory database
     * @param poolSize the fixed size of the connection pool, at least 1
     * @param chosenPolicy the user's chosen TLS policy, or {@code null} to derive it from {@code jdbcUrl}
     * @param refused the products the application does not take as this database ({@link DatabaseConnectionConfig}); empty to refuse none
     */
    public RemoteConfigProvider(String jdbcUrl, String ownerUser, @Nullable Path ownerPasswordRef, @Nullable Path driverPath, int poolSize, @Nullable TlsPolicy chosenPolicy,
            Set<DatabaseProduct> refused) {
        this.jdbcUrl = jdbcUrl;
        this.ownerUser = ownerUser;
        this.ownerPasswordRef = ownerPasswordRef;
        this.driverPath = driverPath;
        this.poolSize = poolSize;
        this.chosenPolicy = chosenPolicy;
        this.refused = Set.copyOf(refused);
    }

    @Override
    public DatabaseConnectionConfig provide() {
        return DatabaseConnectionConfig.create(jdbcUrl, ownerUser, ownerPasswordRef, driverPath, chosenPolicy, poolSize, refused);
    }
}
