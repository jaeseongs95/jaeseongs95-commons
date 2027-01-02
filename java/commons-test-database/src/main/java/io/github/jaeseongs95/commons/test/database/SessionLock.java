// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * A PostgreSQL advisory lock of the session of {@code connection}, which the test JVMs that share the server see; the server frees it when the session ends
 * (<a href="https://www.postgresql.org/docs/current/explicit-locking.html#ADVISORY-LOCKS">Advisory Locks</a>). Held in try-with-resources, so a release that fails is added to the
 * failure of the work and never takes its place.
 */
record SessionLock(Connection connection, long key, boolean shared) implements AutoCloseable {
    /** The key of a name: the first eight bytes of its SHA-256. */
    static long keyOf(String name) {
        byte[] hash = sha256("commons-test-database:" + name);
        long key = 0;
        for (int i = 0; i < Long.BYTES; i++) {
            key = (key << 8) | (hash[i] & 0xFF);
        }
        return key;
    }

    static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("the JDK has no SHA-256", missing);
        }
    }

    /** Waits for the lock and holds it. */
    static SessionLock acquire(Connection connection, long key, boolean shared) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(shared ? "SELECT pg_advisory_lock_shared(?)" : "SELECT pg_advisory_lock(?)")) {
            statement.setLong(1, key);
            statement.execute();
        }
        return new SessionLock(connection, key, shared);
    }

    /** Whether the exclusive lock was free; the session then holds it. */
    static boolean isAcquiredAtOnce(Connection connection, long key) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
            statement.setLong(1, key);
            try (ResultSet row = statement.executeQuery()) {
                requireRow(row);
                return row.getBoolean(1);
            }
        }
    }

    /** Moves to the first row of a query that always has one. */
    static void requireRow(ResultSet row) throws SQLException {
        if (!row.next()) {
            throw new SQLException("the query returned no row");
        }
    }

    @Override
    public void close() throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(shared ? "SELECT pg_advisory_unlock_shared(?)" : "SELECT pg_advisory_unlock(?)")) {
            statement.setLong(1, key);
            statement.execute();
        }
    }
}
