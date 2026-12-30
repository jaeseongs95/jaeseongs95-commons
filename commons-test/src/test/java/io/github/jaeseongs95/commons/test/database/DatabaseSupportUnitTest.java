// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.junit.jupiter.api.Test;

import io.github.jaeseongs95.commons.crypto.SealedValue;
import io.github.jaeseongs95.commons.crypto.SecretName;
import io.github.jaeseongs95.commons.crypto.SecretSealException;
import io.github.jaeseongs95.commons.crypto.SecretSealFailure;
import io.github.jaeseongs95.commons.test.VeridgerCase;
import io.github.jaeseongs95.commons.test.VeridgerKind;

/** Unit tests for database test helpers that need no live database server. */
@VeridgerKind("UNIT")
class DatabaseSupportUnitTest {

    @Test
    void reversedContentPreservesNullAndReversesNonNullText() {
        ReversedContent codec = new ReversedContent();
        assertNull(codec.encode(null));
        assertNull(codec.decode(null));
        assertEquals("cba", codec.encode("abc"));
        assertEquals("abc", codec.decode("cba"));
    }

    @Test
    void testSealerRoundTripsAndEnforcesFormatIvLengthAndAadValidation() {
        TestSealer writer = new TestSealer();
        TestSealer reader = new TestSealer();
        SecretName name = new SecretName("db-secret");
        Map<String, String> aad = Map.of("tenant", "alpha", "column", "token");
        byte[] plaintext = "sensitive-value".getBytes(StandardCharsets.UTF_8);

        SealedValue sealed = writer.seal(name, plaintext, aad);
        assertArrayEquals(plaintext, reader.open(sealed, name, aad));

        SecretSealException wrongAad = assertThrows(SecretSealException.class, () -> reader.open(sealed, name, Map.of("tenant", "beta")));
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, wrongAad.failure());

        String[] parts = sealed.text().split("\\.", -1);
        SecretSealException wrongPrefix = assertThrows(SecretSealException.class, () -> reader.open(new SealedValue("v1." + parts[1] + "." + parts[2]), name, aad));
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, wrongPrefix.failure());

        SecretSealException badIv = assertThrows(SecretSealException.class, () -> reader.open(new SealedValue("t1.AAAA." + parts[2]), name, aad));
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, badIv.failure());

        SecretSealException badParts = assertThrows(SecretSealException.class, () -> reader.open(new SealedValue("t1.onlytwo"), name, aad));
        assertEquals(SecretSealFailure.SECRET_UNREADABLE, badParts.failure());

        Map<String, String> nulKey = Map.of("bad\u0000key", "v");
        Map<String, String> nulValue = Map.of("k", "bad\u0000val");
        Map<String, String> nullKey = new HashMap<>();
        nullKey.put(null, "v");
        Map<String, String> nullValue = new HashMap<>();
        nullValue.put("k", null);

        for (Map<String, String> invalid : List.of(nulKey, nulValue, nullKey, nullValue)) {
            assertThrows(IllegalArgumentException.class, () -> writer.seal(name, plaintext, invalid));
            assertThrows(IllegalArgumentException.class, () -> reader.open(sealed, name, invalid));
        }
    }

    @Test
    void scarcePoolRejectsNegativeFreeAndSuppressesCleanupFailures() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> {
            try (ScarcePool _ = ScarcePool.leaving(-1)) {
                org.junit.jupiter.api.Assertions.fail("expected IllegalArgumentException");
            }
        });

        SQLException closeBoom = new SQLException("close failed");
        RuntimeException borrowBoom = new RuntimeException("borrow failed");
        AtomicBoolean firstClosed = new AtomicBoolean();
        AtomicInteger borrows = new AtomicInteger();

        Connection first = fakeConnection(() -> {
            firstClosed.set(true);
            throw closeBoom;
        }, () -> { }, _ -> { });

        DataSource failingSource = fakeDataSource(() -> {
            if (borrows.incrementAndGet() == 1) {
                return first;
            }
            throw borrowBoom;
        });

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> {
            try (ScarcePool _ = ScarcePool.leaving(failingSource, 3, 1)) {
                org.junit.jupiter.api.Assertions.fail("expected borrow failure");
            }
        });
        assertSame(borrowBoom, thrown);
        assertTrue(firstClosed.get());
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(closeBoom, thrown.getSuppressed()[0]);

        AtomicInteger closedCount = new AtomicInteger();
        DataSource healthySource = fakeDataSource(() -> fakeConnection(closedCount::incrementAndGet, () -> { }, _ -> { }));
        try (ScarcePool scarce = ScarcePool.leaving(healthySource, 3, 1)) {
            assertSame(healthySource, scarce.dataSource());
            assertEquals(0, closedCount.get());
        }
        assertEquals(2, closedCount.get());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0023")
    void overlapReleaseGateRestoresAutoCommitAndChainsSuppressedErrors() throws Exception {
        List<String> calls = new ArrayList<>();
        Connection healthy = fakeConnection(() -> { }, () -> calls.add("rollback"), value -> calls.add("autoCommit=" + value));
        Overlap.releaseGate(healthy, null);
        assertEquals(List.of("rollback", "autoCommit=true"), calls);

        SQLException rollbackError = new SQLException("rollback failed");
        SQLException autoCommitError = new SQLException("autoCommit failed");
        AtomicBoolean autoCommitCalled = new AtomicBoolean();
        try (Connection failingRollback = fakeConnection(() -> { }, () -> {
            throw rollbackError;
        }, _ -> autoCommitCalled.set(true))) {
            SQLException thrown = assertThrows(SQLException.class, () -> Overlap.releaseGate(failingRollback, null));
            assertSame(rollbackError, thrown);
            assertTrue(autoCommitCalled.get(), "setAutoCommit(true) must still run after rollback failure");
        }

        IllegalStateException primary = new IllegalStateException("primary failure");
        Connection bothFailing = fakeConnection(() -> { }, () -> {
            throw rollbackError;
        }, _ -> {
            throw autoCommitError;
        });
        Overlap.releaseGate(bothFailing, primary);
        assertEquals(2, primary.getSuppressed().length);
        assertSame(rollbackError, primary.getSuppressed()[0]);
        assertSame(autoCommitError, primary.getSuppressed()[1]);
    }

    @Test
    void overlapRunFirstRestoresInterruptFlagAndAnsweredChecksFailure() {
        AtomicBoolean holds = new AtomicBoolean();
        CountDownLatch firstEnded = new CountDownLatch(1);
        CountDownLatch mayCommit = new CountDownLatch(1);
        try {
            IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> Overlap.runFirst(() -> {
                throw new InterruptedException("interrupted first");
            }, holds, firstEnded, mayCommit));
            assertTrue(Thread.interrupted(), "interrupt flag must be restored when InterruptedException is caught");
            assertInstanceOf(InterruptedException.class, thrown.getCause());
            assertFalse(holds.get());
            assertEquals(0L, firstEnded.getCount());
        } finally {
            assertFalse(Thread.interrupted());
        }

        Overlap<String, String> ok = new Overlap<>("a", "b", null);
        assertEquals("b", ok.answered());
        Overlap<String, String> failed = new Overlap<>("a", null, new IllegalStateException("second failed"));
        assertThrows(AssertionError.class, failed::answered);
    }

    @Test
    void renewConnectionsClosesOpenedConnectionsInFinallyAndChainsSuppressedErrors() {
        SQLException closeBoom = new SQLException("close failed");
        RuntimeException borrowBoom = new RuntimeException("borrow failed");
        AtomicBoolean closed = new AtomicBoolean();
        AtomicInteger borrows = new AtomicInteger();

        Connection first = fakeConnection(() -> {
            closed.set(true);
            throw closeBoom;
        }, () -> { }, _ -> { });

        HikariPoolMXBean mxBean = (HikariPoolMXBean) Proxy.newProxyInstance(HikariPoolMXBean.class.getClassLoader(), new Class<?>[] {HikariPoolMXBean.class}, (proxy, method, args) -> switch (method.getName()) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> "StubHikariPoolMXBean";
            case "softEvictConnections" -> null;
            default -> 0;
        });

        try (HikariDataSource pool = new HikariDataSource() {
            @Override
            public HikariPoolMXBean getHikariPoolMXBean() {
                return mxBean;
            }

            @Override
            public int getMaximumPoolSize() {
                return 2;
            }

            @Override
            public Connection getConnection() {
                if (borrows.incrementAndGet() == 1) {
                    return first;
                }
                throw borrowBoom;
            }

            @Override
            public void close() {
                // nothing to close in the fake subclass
            }
        }) {
            RuntimeException thrown = assertThrows(RuntimeException.class, () -> TestDatabase.renewConnections(pool));
            assertSame(borrowBoom, thrown);
            assertTrue(closed.get(), "opened connection must be closed in finally");
            assertEquals(1, thrown.getSuppressed().length);
            assertSame(closeBoom, thrown.getSuppressed()[0]);
        }
    }

    @Test
    void collectQualifiedTablesValidatesPostgresIdentifiersViaPlain() throws Exception {
        Statement statement = (Statement) Proxy.newProxyInstance(Statement.class.getClassLoader(), new Class<?>[] {Statement.class}, (_, method, args) -> {
            if ("isSimpleIdentifier".equals(method.getName())) {
                String id = (String) args[0];
                return id.matches("[a-z][a-z0-9_]*");
            }
            throw new UnsupportedOperationException(method.getName());
        });

        List<String> valid = new ArrayList<>();
        TestDatabase.collectQualifiedTables(statement, fakeRows(List.<String[]>of(new String[] {"app", "notes"})), valid, schema -> !schema.equals("app"));
        assertEquals(List.of("app.notes"), valid);

        assertThrows(IllegalStateException.class, () -> TestDatabase.collectQualifiedTables(
                statement, fakeRows(List.<String[]>of(new String[] {"app", "notes; DROP TABLE x"})), new ArrayList<>(), schema -> !schema.equals("app")));

        assertThrows(IllegalStateException.class, () -> TestDatabase.collectQualifiedTables(
                statement, fakeRows(List.<String[]>of(new String[] {"public", "notes"})), new ArrayList<>(), schema -> !schema.equals("app")));
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws SQLException;
    }

    @FunctionalInterface
    private interface SqlBooleanConsumer {
        void accept(boolean value) throws SQLException;
    }

    @FunctionalInterface
    private interface ConnectionSupplier {
        Connection get();
    }

    private static Connection fakeConnection(SqlAction onClose, SqlAction onRollback, SqlBooleanConsumer onSetAutoCommit) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> switch (method.getName()) {
            case "close" -> {
                onClose.run();
                yield null;
            }
            case "rollback" -> {
                onRollback.run();
                yield null;
            }
            case "setAutoCommit" -> {
                onSetAutoCommit.accept((Boolean) args[0]);
                yield null;
            }
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }

    private static DataSource fakeDataSource(ConnectionSupplier supplier) {
        return (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(), new Class<?>[] {DataSource.class}, (_, method, _) -> {
            if ("getConnection".equals(method.getName())) {
                return supplier.get();
            }
            throw new UnsupportedOperationException(method.getName());
        });
    }

    private static ResultSet fakeRows(List<String[]> data) {
        AtomicInteger index = new AtomicInteger(-1);
        return (ResultSet) Proxy.newProxyInstance(ResultSet.class.getClassLoader(), new Class<?>[] {ResultSet.class}, (_, method, args) -> switch (method.getName()) {
            case "next" -> index.incrementAndGet() < data.size();
            case "getString" -> data.get(index.get())[((Integer) args[0]) - 1];
            case "close" -> null;
            default -> throw new UnsupportedOperationException(method.getName());
        });
    }
}
