// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;

/**
 * The databases of PostgreSQL leases, copied from a migrated template ({@code CREATE DATABASE ... TEMPLATE}). Beside the named database {@code <base>}, which only holds the
 * connections that make and drop the others, there are {@code <base>_c<random>} (a lease), {@code <base>_tpl_<fingerprint>} (the template of all migrations),
 * {@code <base>_tpv<N>_<fingerprint>} (up to version N) and {@code <base>_tpr_<random>} (the template of a profile without a fingerprint, of this JVM only).
 *
 * <p>Whose a database is, is judged by locks and never by age: a lease holds an advisory lock on its database's name for as long as it lives, and a template is copied under a
 * shared lock. The sweep drops only what it can lock exclusively at once. Advisory locks belong to one database, here the named one, which every user of these names shares.
 */
@Slf4j
final class PostgresClones implements AutoCloseable {
    private static final int RANDOM_BYTES = 8;
    private static final int INSTANCE_BYTES = 6;
    /** PostgreSQL cuts a longer identifier short without a word. */
    private static final int MAX_IDENTIFIER = 63;
    /** What follows the base name in a database that a sweep may drop. */
    private static final String SWEPT = "_(c[0-9a-f]{16}|tp[lb]_[0-9a-f]{12}|tp[vw]\\d{1,4}_[0-9a-f]{12}|tp[rq]_[0-9a-f]{12}(v\\d{1,4})?)";
    /** Such a name beside any base: a suite with another base sweeps its own. */
    private static final Pattern SWEPT_NAME = Pattern.compile(".*" + SWEPT);
    private static final Pattern KEPT_NAME = Pattern.compile("[A-Za-z0-9_]{1,63}");

    private final TestDatabases databases;
    private final String base;
    private final SecureRandom random = new SecureRandom();
    /** Holds the shared locks of the templates that only this JVM uses. */
    private @Nullable Connection keeper;
    private final String instance = hex(INSTANCE_BYTES);

    PostgresClones(TestDatabases databases, String base) {
        this.databases = databases;
        this.base = base;
    }

    private String hex(int bytes) {
        byte[] value = new byte[bytes];
        random.nextBytes(value);
        return HexFormat.of().formatHex(value);
    }

    /** A connection of the named database, outside every pool, with auto-commit on. */
    private Connection named() throws SQLException {
        return databases.factory().direct(databases.config(databases.settings().url(), 1)).getConnection();
    }

    /** Whether the account may make databases. */
    boolean mayCreate() throws SQLException {
        try (Connection connection = named(); Statement statement = connection.createStatement();
                ResultSet role = statement.executeQuery("SELECT rolcreatedb OR rolsuper FROM pg_roles WHERE rolname = current_user")) {
            return role.next() && role.getBoolean(1);
        }
    }

    /** A lease on a copy of the template up to {@code upTo}, or on an empty database. */
    Lease lease(boolean empty, @Nullable Integer upTo) throws SQLException {
        return leased((connection, name) -> {
            if (empty) {
                createEmpty(connection, name);
            } else {
                copy(connection, name, upTo);
            }
        });
    }

    /** A lease on a copy of the database {@code source}, which nothing is connected to and which stays as it is. */
    Lease copyOf(String source) throws SQLException {
        return leased((connection, name) -> copyFiles(connection, name, source));
    }

    /** A copy of {@code source} that stays: its name is none that a sweep takes. The server refuses a name it has, and that database is not touched. */
    void keepCopy(String source, String name) throws SQLException {
        requireKeptName(name);
        try (Connection connection = named()) {
            copyFiles(connection, name, source);
            try {
                restrictConnect(connection, name);
            } catch (SQLException | RuntimeException failure) {
                // Made just now: it is not left open to every account.
                try {
                    drop(connection, name);
                } catch (SQLException | RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                }
                throw failure;
            }
        }
    }

    /** A name of a database that stays: letters, digits and underscores, and none of the names that a sweep takes. */
    static void requireKeptName(String name) {
        if (!KEPT_NAME.matcher(name).matches() || SWEPT_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("the name of a kept database has letters, digits and underscores, at most " + MAX_IDENTIFIER
                    + ", and is not one the sweep of the test databases drops, not: " + name);
        }
    }

    private interface Making {
        void make(Connection connection, String name) throws SQLException;
    }

    private Lease leased(Making making) throws SQLException {
        String name = base + "_c" + hex(RANDOM_BYTES);
        Connection held = named();
        try {
            // Locked before it exists, so that no sweep ever sees it without an owner. The session ends with the connection, and with it the lock.
            SessionLock.acquire(held, SessionLock.keyOf(name), false);
            making.make(held, name);
            restrictConnect(held, name);
            return new Lease(databases, databases.settings().urlOf(name), () -> {
                try (held) {
                    drop(held, name);
                }
            }).copied(name);
        } catch (SQLException | RuntimeException failure) {
            try (held) {
                drop(held, name);
            } catch (SQLException | RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /** The name of the template up to {@code upTo}. */
    private String templateName(@Nullable Integer upTo) {
        String version = upTo == null ? "l" : "v" + upTo;
        String name = fingerprint(upTo)
                .map(fingerprint -> base + "_tp" + version + "_" + HexFormat.of().formatHex(SessionLock.sha256(fingerprint), 0, 6))
                .orElseGet(() -> base + "_tpr_" + instance + (upTo == null ? "" : "v" + upTo));
        if (name.length() > MAX_IDENTIFIER) {
            throw new IllegalStateException("the name of the template is longer than " + MAX_IDENTIFIER + " characters: " + name);
        }
        return name;
    }

    private Optional<String> fingerprint(@Nullable Integer upTo) {
        return databases.profile().schemaFingerprint(upTo == null ? OptionalInt.empty() : OptionalInt.of(upTo));
    }

    private void copy(Connection connection, String name, @Nullable Integer upTo) throws SQLException {
        String template = templateName(upTo);
        long key = SessionLock.keyOf(template);
        if (fingerprint(upTo).isEmpty()) {
            keep(template, key, upTo);
        }
        while (true) {
            try (SessionLock _ = SessionLock.acquire(connection, key, true)) {
                if (exists(connection, template)) {
                    copyFiles(connection, name, template);
                    return;
                }
            }
            // A sweep of another JVM may have dropped it between two runs: it is built again.
            try (SessionLock _ = SessionLock.acquire(connection, key, false)) {
                if (!exists(connection, template)) {
                    build(connection, template, upTo);
                }
            }
        }
    }

    /** FILE_COPY copies the template's files; the default (WAL_LOG) writes every page to the log. */
    private static void copyFiles(Connection connection, String name, String source) throws SQLException {
        execute(connection, "CREATE DATABASE " + quoted(name) + " TEMPLATE " + quoted(source) + " STRATEGY FILE_COPY");
    }

    /** A template that no later run can use is held by this JVM for as long as it lives, so that no sweep takes it between two leases. */
    private synchronized void keep(String template, long key, @Nullable Integer upTo) throws SQLException {
        Connection connection = keeper;
        if (connection == null) {
            connection = named();
            keeper = connection;
        }
        if (!exists(connection, template)) {
            try (SessionLock _ = SessionLock.acquire(connection, key, false)) {
                build(connection, template, upTo);
                // Of the same session, so it does not wait for the exclusive lock above; it stays when that one is released.
                SessionLock.acquire(connection, key, true);
            }
        }
    }

    /** Builds under another name and renames, so that a template that exists is a complete one. */
    private void build(Connection connection, String template, @Nullable Integer upTo) throws SQLException {
        String building = template.replace("_tpl_", "_tpb_").replace("_tpr_", "_tpq_").replaceFirst("_tpv(\\d+)_", "_tpw$1_");
        drop(connection, building);
        long start = System.nanoTime();
        createEmpty(connection, building);
        DatabaseConnectionConfig config = databases.config(databases.settings().urlOf(building), databases.profile().poolSize());
        databases.migrate(config, upTo);
        execute(connection, "ALTER DATABASE " + quoted(building) + " RENAME TO " + quoted(template));
        LOG.info("built the test database template {} in {} ms", template, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
    }

    /** A database without any table, with the encoding and the locale of the named one. */
    private void createEmpty(Connection connection, String name) throws SQLException {
        int version = connection.getMetaData().getDatabaseMajorVersion();
        String locale = version >= 17 ? "datlocale" : "daticulocale";
        String sql = "SELECT pg_encoding_to_char(encoding), datcollate, datctype, datlocprovider, " + locale + " FROM pg_database WHERE datname = current_database()";
        StringBuilder create = new StringBuilder("CREATE DATABASE ").append(quoted(name)).append(" TEMPLATE template0");
        try (Statement statement = connection.createStatement(); ResultSet row = statement.executeQuery(sql)) {
            SessionLock.requireRow(row);
            create.append(" ENCODING ").append(literal(row.getString(1)));
            if ("b".equals(row.getString(4))) {
                create.append(" LOCALE_PROVIDER builtin BUILTIN_LOCALE ").append(literal(row.getString(5)));
            } else if ("i".equals(row.getString(4))) {
                create.append(" LOCALE_PROVIDER icu ICU_LOCALE ").append(literal(row.getString(5)));
            }
            create.append(" LC_COLLATE ").append(literal(row.getString(2))).append(" LC_CTYPE ").append(literal(row.getString(3)));
        }
        execute(connection, create.toString());
    }

    /** Only the owner and the application account may connect: database permissions are not copied from a template, and a new database lets every account connect. */
    private void restrictConnect(Connection connection, String name) throws SQLException {
        execute(connection, "REVOKE CONNECT, TEMPORARY ON DATABASE " + quoted(name) + " FROM PUBLIC");
        if (databases.settings().applicationUser().isPresent()) {
            String account = databases.settings().applicationUser().get();
            try {
                // The account's name matched the pattern of the settings.
                execute(connection, "GRANT CONNECT ON DATABASE " + quoted(name) + " TO " + quoted(account));
            } catch (SQLException refused) {
                throw new SQLException("the account " + account + " could not be granted the test database " + name + ": " + refused.getMessage(), refused.getSQLState(), refused);
            }
        }
    }

    /**
     * Drops a database after refusing new connections and ending this account's own (each awaited for 10 s): a plain drop stops an autovacuum worker by itself, while
     * {@code WITH (FORCE)} would have to end it, which an account without pg_signal_backend may not. Only when that fails is the drop forced.
     */
    private void drop(Connection connection, String name) throws SQLException {
        if (!exists(connection, name)) {
            return;
        }
        try {
            execute(connection, "ALTER DATABASE " + quoted(name) + " ALLOW_CONNECTIONS false");
            try (PreparedStatement end = connection.prepareStatement(
                    "SELECT bool_and(pg_terminate_backend(pid, 10000)) FROM pg_stat_activity WHERE datname = ? AND usename = current_user AND pid <> pg_backend_pid()")) {
                end.setString(1, name);
                try (ResultSet ended = end.executeQuery()) {
                    if (ended.next() && ended.getObject(1) != null && !ended.getBoolean(1)) {
                        throw new SQLException("A connection to " + name + " did not end within 10 s");
                    }
                }
            }
            execute(connection, "DROP DATABASE IF EXISTS " + quoted(name));
        } catch (SQLException first) {
            try {
                execute(connection, "DROP DATABASE IF EXISTS " + quoted(name) + " WITH (FORCE)");
            } catch (SQLException forced) {
                forced.addSuppressed(first);
                throw forced;
            }
        }
    }

    /**
     * Drops the databases of these names that nobody holds: the copies of a JVM that ended without closing them, unfinished builds, and templates of other fingerprints that no
     * one is copying (a worktree that still wants one builds it again). A database that cannot be dropped is logged and stays; it does not keep the others or a lease back.
     */
    List<String> sweep() throws SQLException {
        try (Connection connection = named()) {
            return sweep(connection);
        }
    }

    /** The sweep over a connection of the named database. The list of the databases is read whole first: where it cannot be read, nothing is dropped. */
    List<String> sweep(Connection connection) throws SQLException {
        Pattern owned = Pattern.compile(Pattern.quote(base) + SWEPT);
        List<String> current = new ArrayList<>();
        current.add(templateName(null));
        List<String> dropped = new ArrayList<>();
        List<String> names = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement("SELECT datname FROM pg_database WHERE datname LIKE ? ESCAPE '!' ORDER BY datname")) {
            query.setString(1, base.replace("_", "!_") + "!_%");
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    names.add(rows.getString(1));
                }
            }
        }
        Pattern versioned = Pattern.compile(Pattern.quote(base) + "_tpv(\\d{1,4})_[0-9a-f]{12}");
        for (String name : names) {
            if (!owned.matcher(name).matches() || current.contains(name)) {
                continue;
            }
            Matcher version = versioned.matcher(name);
            if (version.matches() && isCurrent(name, Integer.parseInt(version.group(1)))) {
                continue;
            }
            // A build is locked by the name it gets.
            long key = SessionLock.keyOf(name.replace("_tpb_", "_tpl_").replace("_tpq_", "_tpr_").replaceFirst("_tpw(\\d+)_", "_tpv$1_"));
            try {
                if (!SessionLock.isAcquiredAtOnce(connection, key)) {
                    continue;
                }
                try (SessionLock _ = new SessionLock(connection, key, false)) {
                    if (exists(connection, name)) {
                        drop(connection, name);
                        dropped.add(name);
                        LOG.info("dropped the test database {}, which nobody held", name);
                    }
                }
            } catch (SQLException failure) {
                LOG.warn("the test database {} could not be dropped and stays", name, failure);
            }
        }
        return dropped;
    }

    /** A version above the newest is a template of other code: the profile is not asked for its fingerprint. */
    private boolean isCurrent(String name, int version) {
        return version >= 1 && version <= databases.profile().newestVersion().orElse(0) && name.equals(templateName(version));
    }

    private static boolean exists(Connection connection, String name) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
            query.setString(1, name);
            try (ResultSet found = query.executeQuery()) {
                return found.next();
            }
        }
    }

    private static void execute(Connection connection, @Untainted String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    /** The names are the ones made here or checked by the settings: letters, digits and underscores. */
    private static @Untainted String quoted(String name) {
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    private static @Untainted String literal(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    @Override
    public synchronized void close() throws SQLException {
        Connection connection = keeper;
        if (connection == null) {
            return;
        }
        keeper = null;
        try (connection) {
            // The templates this JVM alone used: the session's locks are still its own, and no one else copies them.
            for (String name : List.copyOf(randomTemplates(connection))) {
                drop(connection, name);
            }
        }
    }

    private List<String> randomTemplates(Connection connection) throws SQLException {
        List<String> names = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement("SELECT datname FROM pg_database WHERE datname LIKE ? ESCAPE '!'")) {
            query.setString(1, (base + "_tpr_" + instance).replace("_", "!_") + "%");
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    names.add(rows.getString(1));
                }
            }
        }
        return names;
    }
}
