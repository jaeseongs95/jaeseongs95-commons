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
    private final Path ownerPasswordRef;
    private final Path driverPath;
    private final int poolSize;
    /** How the link is protected as the user chose it; null where the URL tells. */
    private final @Nullable TlsPolicy chosenPolicy;

    private final Set<DatabaseProduct> refused;

    /**
     * The link the user gave: the protection is the one they chose, and {@link DatabaseConnectionConfig} holds the URL to it. With no choice ({@code null}) the URL
     * tells.
     *
     * @param refused the products the application does not take as this database ({@link DatabaseConnectionConfig}); empty to refuse none
     */
    public RemoteConfigProvider(String jdbcUrl, String ownerUser, Path ownerPasswordRef, Path driverPath, int poolSize, @Nullable TlsPolicy chosenPolicy,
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
        TlsPolicy policy = chosenPolicy != null ? chosenPolicy : DatabaseConnectionConfig.asksForTls(jdbcUrl) ? TlsPolicy.VERIFY_FULL : TlsPolicy.LOOPBACK_PLAINTEXT;
        return new DatabaseConnectionConfig(jdbcUrl, ownerUser, ownerPasswordRef, driverPath, policy, poolSize, refused);
    }
}
