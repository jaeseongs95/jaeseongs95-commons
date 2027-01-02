// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.database.syntax.SqlDialect;

@VeridgerKind("UNIT")
class ConnectedDialectTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0684")
    void theDialectOfAnH2DatabaseIsH2sAndTheSameObjectEveryTime() {
        try (HikariDataSource pool = poolOfOne()) {
            ConnectedDialect database = new ConnectedDialect(pool);
            assertEquals(DatabaseProduct.H2, database.product());
            assertSame(database.dialect(), database.dialect());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0685")
    void takesAPartOfATimeInTheDialectOfTheConnectedDatabase() {
        try (HikariDataSource pool = poolOfOne()) {
            assertEquals("EXTRACT(HOUR FROM at)", new ConnectedDialect(pool).timeField(SqlDialect.TimeField.HOUR, "at"));
        }
    }

    /** A matching product is accepted; a mismatch identifies both the configured and actual products. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0686")
    void checksTheConnectedProduct() {
        DatabaseProduct.requireSame("jdbc:postgresql://localhost/db", "PostgreSQL");
        var mismatch = assertThrows(DatabaseException.class, () -> DatabaseProduct.requireSame("jdbc:postgresql://localhost/db", "H2"));
        assertEquals(DatabaseFailure.DATABASE_PRODUCT_MISMATCH, mismatch.code());
        assertTrue(mismatch.getMessage().contains("POSTGRESQL"));
        assertTrue(mismatch.getMessage().contains("H2"));
    }

    /** The product does not change while the server runs: it is asked of the first connection, and a statement is built without one from then on. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0687")
    void theProductIsAskedOnceAndKnownFromThenOn() {
        HikariDataSource pool = poolOfOne();
        ConnectedDialect builder = new ConnectedDialect(pool);
        try (pool) {
            assertEquals("FETCH FIRST ? ROWS ONLY", builder.rowLimit("?"));
        }
        assertEquals("FETCH FIRST ? ROWS ONLY", builder.rowLimit("?"), "with no connection to be had");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0688")
    void transactionHoldingOnlyConnectionCanResolveWhileAnotherThreadWaits() throws Exception {
        try (HikariDataSource pool = poolOfOne(); var executor = Executors.newSingleThreadExecutor()) {
            ObservedDataSource source = new ObservedDataSource(pool);
            ConnectedDialect builder = new ConnectedDialect(source);
            var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
            Future<String> waiting = resolveInsideTransaction(tx, executor, source, builder);
            assertEquals("FETCH FIRST ? ROWS ONLY", waiting.get(10, TimeUnit.SECONDS));
            int asked = source.metadataCalls.get();
            assertEquals("FETCH FIRST ? ROWS ONLY", builder.rowLimit("?"));
            assertEquals(asked, source.metadataCalls.get(), "the product is known by now, so the database is not asked again");
        }
    }

    private static Future<String> resolveInsideTransaction(
            TransactionTemplate tx,
            ExecutorService executor,
            ObservedDataSource source,
            ConnectedDialect builder) {
        var waitingRef = new AtomicReference<@Nullable Future<String>>();
        tx.executeWithoutResult(_ -> {
            var waiting = executor.submit(() -> builder.rowLimit("?"));
            waitingRef.set(waiting);
            try {
                assertTrue(source.secondAcquisition.await(5, TimeUnit.SECONDS));
                assertEquals("FETCH FIRST ? ROWS ONLY", builder.rowLimit("?"));
                assertFalse(waiting.isDone());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        });
        return Objects.requireNonNull(waitingRef.get());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0689")
    void aProductWithNoSqlIsRefused() {
        try (HikariDataSource pool = poolOfOne()) {
            ObservedDataSource source = new ObservedDataSource(pool);
            source.productName = "Unsupported product";
            ConnectedDialect builder = new ConnectedDialect(source);
            assertEquals(DatabaseFailure.UNSUPPORTED_DATABASE_PRODUCT, assertThrows(DatabaseException.class, () -> builder.rowLimit("?")).code());
        }
    }

    /** A connection that was lost while the product was asked is no answer: the next statement asks again. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0690")
    void aFailedLookAtTheProductIsNotRemembered() {
        try (HikariDataSource pool = poolOfOne()) {
            ObservedDataSource source = new ObservedDataSource(pool);
            source.metadataFailure = new SQLException("connection lost", "08006");
            ConnectedDialect builder = new ConnectedDialect(source);
            assertEquals(DatabaseFailure.STORE_UNREACHABLE, assertThrows(DatabaseException.class, () -> builder.rowLimit("?")).code());
            source.metadataFailure = null;
            assertEquals("FETCH FIRST ? ROWS ONLY", builder.rowLimit("?"));
        }
    }

    private static HikariDataSource poolOfOne() {
        HikariDataSource pool = new HikariDataSource();
        pool.setJdbcUrl("jdbc:h2:mem:connected_dialect_" + java.util.UUID.randomUUID());
        pool.setUsername("sa");
        pool.setMaximumPoolSize(1);
        return pool;
    }

    /** Real H2, whose look at the product can be counted, given another name or made to fail. */
    private static final class ObservedDataSource extends DelegatingDataSource {
        private @Nullable String productName;
        private @Nullable SQLException metadataFailure;
        private final AtomicInteger acquisitions = new AtomicInteger();
        private final AtomicInteger metadataCalls = new AtomicInteger();
        private final CountDownLatch secondAcquisition = new CountDownLatch(1);

        ObservedDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws SQLException {
            if (acquisitions.incrementAndGet() == 2) {
                secondAcquisition.countDown();
            }
            Connection connection = super.getConnection();
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, args) -> {
                try {
                    Object result = method.invoke(connection, args);
                    if (method.getName().equals("getMetaData")) {
                        metadataCalls.incrementAndGet();
                        if (metadataFailure != null) {
                            throw metadataFailure;
                        }
                        if (productName != null) {
                            DatabaseMetaData metadata = (DatabaseMetaData) result;
                            return Proxy.newProxyInstance(DatabaseMetaData.class.getClassLoader(), new Class<?>[] {DatabaseMetaData.class},
                                    (_, m, a) -> {
                                        if (m.getName().equals("getDatabaseProductName")) return productName;
                                        try { return m.invoke(metadata, a); } catch (InvocationTargetException e) { throw e.getCause(); }
                                    });
                        }
                    }
                    return result;
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
        }
    }
}
