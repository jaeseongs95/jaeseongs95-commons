// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;

/**
 * The leases that are databases of their own on MariaDB, MySQL and SQL Server, made beside the configured one for a profile that
 * {@linkplain TestDatabaseProfile#leasesNewDatabases asks for them}. A database is named {@code <base>_tl_<random>}. Its lease holds a lock of a name for as long as it lives,
 * on a connection of the configured database, and the sweep drops only the databases whose lock it gets at once.
 */
final class OwnDatabases {
    private static final Logger LOG = LoggerFactory.getLogger(OwnDatabases.class);
    private static final String MARK = "_tl_";
    /** The shortest limit of a database name of the three products is MySQL's 64; the mark and the random part take 36. */
    private static final int BASE_LENGTH = 27;
    private static final Pattern PLAIN = Pattern.compile("[A-Za-z0-9_]+");
    private static final Pattern SERVER_URL = Pattern.compile("(jdbc:(?:mariadb|mysql)://[^/?]+/)([A-Za-z0-9_]+)(\\?.*)?");
    private static final Pattern SQL_SERVER_URL = Pattern.compile("(?i)(jdbc:sqlserver://[^;]*(?:;(?!databaseName=)[^;]*)*;databaseName=)([A-Za-z0-9_]+)(;.*)?");

    private final TestDatabases databases;
    private final DatabaseProduct product;
    private final String prefix;

    private OwnDatabases(TestDatabases databases, DatabaseProduct product, String base) {
        this.databases = databases;
        this.product = product;
        this.prefix = base.substring(0, Math.min(base.length(), BASE_LENGTH)) + MARK;
    }

    /** {@code url} with another database, its options kept; empty for a URL whose database cannot be told apart. */
    static Optional<String> withDatabase(String url, String database) {
        for (Pattern form : List.of(SERVER_URL, SQL_SERVER_URL)) {
            Matcher parts = form.matcher(url);
            if (parts.matches()) {
                return Optional.of(parts.group(1) + database + Objects.requireNonNullElse(parts.group(3), ""));
            }
        }
        return Optional.empty();
    }

    /** Null where the configured database is leased instead: the profile does not ask, the product or URL is another, or the account may not make databases. */
    static @Nullable OwnDatabases of(TestDatabases databases) {
        String url = databases.settings().url();
        DatabaseProduct product = DatabaseProduct.ofJdbcUrl(url);
        if (!databases.profile().leasesNewDatabases() || product.ddl().databaseNamesQuery().isEmpty() || withDatabase(url, "x").isEmpty()) {
            return null;
        }
        OwnDatabases made = new OwnDatabases(databases, product, TestDatabaseSettings.databaseName(url));
        try {
            made.sweep();
            made.lease(true, OptionalInt.empty()).close();
        } catch (SQLException | DatabaseException | IllegalStateException refused) {
            LOG.warn("A database of its own cannot be made, so the configured database is leased to one test at a time. {}", refused.getMessage());
            return null;
        }
        return made;
    }

    Lease lease(boolean empty, OptionalInt upTo) throws SQLException {
        @Untainted String name = plain(prefix + UUID.randomUUID().toString().replace("-", ""));
        String url = withDatabase(databases.settings().url(), name).orElseThrow();
        Connection held = connect(databases.settings().url());
        boolean created = false;
        try {
            if (!lock(held, product.dialect().sessionLockQuery(key(name)).orElseThrow())) {
                throw new SQLException("the lock of the database " + name + " was not obtained");
            }
            create(held, name);
            created = true;
        } finally {
            if (!created) {
                held.close();
            }
        }
        Lease lease = new Lease(databases, url, () -> {
            try (held) {
                drop(held, name);
            }
        });
        boolean migrated = false;
        try {
            prepare(url, empty, upTo);
            migrated = true;
            return lease;
        } finally {
            if (!migrated) {
                lease.close();
            }
        }
    }

    private void prepare(String url, boolean empty, OptionalInt upTo) throws SQLException {
        DatabaseConnectionConfig config = databases.config(url, databases.profile().poolSize());
        if (!product.ddl().schemaIsDatabase()) {
            try (Connection connection = connect(url)) {
                SchemaTables.createSchemaIfMissing(connection, product, databases.schema());
            }
        }
        if (empty) {
            return;
        }
        if (upTo.isPresent()) {
            databases.profile().migrate(databases.factory(), config, upTo.getAsInt());
        } else {
            databases.profile().migrate(databases.factory(), config);
        }
    }

    private Connection connect(String url) throws SQLException {
        return databases.factory().direct(databases.config(url, 1)).getConnection();
    }

    private static long key(String name) {
        return SessionLock.keyOf("lease:" + name.toLowerCase(Locale.ROOT));
    }

    private static boolean lock(Connection connection, @Untainted String query) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet row = statement.executeQuery(query)) {
            SessionLock.requireRow(row);
            return row.getInt(1) == 1;
        }
    }

    private void create(Connection connection, @Untainted String name) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            @Untainted String characterSet;
            @Untainted String collation;
            try (ResultSet row = statement.executeQuery(product.ddl().databaseDefaultsQuery().orElseThrow())) {
                SessionLock.requireRow(row);
                String set = row.getString(1);
                characterSet = set == null ? "" : plain(set);
                collation = plain(row.getString(2));
            }
            statement.execute(product.ddl().createDatabase(name, characterSet, collation).orElseThrow());
        }
    }

    private void drop(Connection connection, @Untainted String name) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            for (@Untainted String step : product.ddl().dropDatabase(name)) {
                statement.execute(step);
            }
        }
    }

    /** A name that is safe to write into a statement: it comes from the server's catalog or was made here. */
    private static @Untainted String plain(String name) throws SQLException {
        if (!PLAIN.matcher(name).matches()) {
            throw new SQLException("not a plain name of a database: " + name);
        }
        return name;
    }

    /** Drops the databases of leases whose session has ended; one that cannot be dropped is logged and stays. */
    void sweep() throws SQLException {
        List<String> found = new ArrayList<>();
        try (Connection connection = connect(databases.settings().url()); Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(product.ddl().databaseNamesQuery().orElseThrow())) {
            while (rows.next()) {
                String name = rows.getString(1);
                if (name.startsWith(prefix) && PLAIN.matcher(name).matches()) {
                    found.add(name);
                }
            }
        }
        for (String name : found) {
            // A connection of its own: closing it gives the lock back.
            try (Connection connection = connect(databases.settings().url())) {
                if (lock(connection, product.dialect().trySessionLockQuery(key(name)).orElseThrow())) {
                    drop(connection, plain(name));
                    LOG.info("Dropped the database {} that an earlier run left behind.", name);
                }
            } catch (SQLException | DatabaseException failure) {
                LOG.warn("The database {} that an earlier run left behind could not be dropped. {}", name, failure.getMessage());
            }
        }
    }
}
