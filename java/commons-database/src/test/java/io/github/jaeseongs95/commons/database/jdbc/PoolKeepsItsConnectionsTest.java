// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.transaction.annotation.Isolation;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import com.zaxxer.hikari.HikariDataSource;

import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.database.DatabaseProduct;

/**
 * The pool is handed out with as many connections open as it lends and keeps them ({@link DataSourceFactory#pool}), so that a borrower's wait of one second is only ever a wait for a connection another
 * call gives back, and never the opening of a new one. Opening a connection is the server starting a backend and the login, which a busy machine makes take longer than that second
 * (the pool's first connection was taken out of the first borrow for that reason); a pool that kept one connection and opened the others on demand, one after the other on its one
 * adder thread, answered a burst after a quiet time "no connection" ({@code STORE_POOL_EXHAUSTED}) whenever the one it kept was busy.
 *
 * <p>Here opening takes longer than a borrower's wait, and the burst is the shape of concurrent starts: one call holds a connection (the start whose guarded transaction is open) while
 * five others each borrow one for a short read (the reads the other starts make before their turn). Nothing is timed to make them meet: the holder keeps its connection until every
 * other borrow has been answered.
 */
@DatabaseTest
@VeridgerKind("INT")
class PoolKeepsItsConnectionsTest {
    private static final Duration BORROW_WAIT = Duration.ofSeconds(1);
    private static final Duration FIRST_CONNECTION = Duration.ofSeconds(10);
    private static final int SIZE = 4;
    private static final int SHORT_BORROWERS = 5;
    /** Longer than a borrower's wait of 1 s ({@code connectionTimeout}). */
    private static final Duration OPENING = Duration.ofMillis(1_200);
    /** Connections of the lease's pool, each handed out {@link #OPENING} after it was asked for: the account's connection count does not grow. */
    private static DataSource slowToOpen(DataSource owner) {
        return new DelegatingDataSource(owner) {
            @Override
            @NullMarked
            public Connection getConnection() throws SQLException {
                try {
                    Thread.sleep(OPENING);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new SQLException("interrupted while a connection was opened", interrupted);
                }
                return super.getConnection();
            }
        };
    }

    @Test
    @VeridgerCase("CF-TC-INT-0115")
    void aBurstAfterAQuietTimeIsLentConnectionsTheShortWaitOfABorrowerCannotOpen(DatabaseLease lease) throws Exception {
        try (HikariDataSource pool = DataSourceFactory.pool("kept-open", slowToOpen(lease.owner()), SIZE, Isolation.READ_COMMITTED, BORROW_WAIT, FIRST_CONNECTION.toMillis(), lease.product() == DatabaseProduct.ORACLE, DataSourceFactory.PoolOptions.defaults())) {
            // Nothing is waited for: the burst comes as soon as the pool is handed out.
            int kept = pool.getHikariPoolMXBean().getTotalConnections();
            List<String> answers = burst(pool);
            assertEquals(List.of("ok", "ok", "ok", "ok", "ok"), answers,
                    "every short borrow beside the held connection is answered (the pool held " + kept + " of its " + SIZE + " connections when it was handed out)");
            assertEquals(SIZE, kept, "the pool is handed out with as many connections open as it lends");
        }
    }

    /** One connection held while five others are borrowed for one question to the server each, at once; the answers of the five, "ok" or the failure of the borrow. */
    private static List<String> burst(HikariDataSource pool) throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(SHORT_BORROWERS)) {
            try (Connection held = pool.getConnection()) {
                assertTrue(held.isValid(5));
                CountDownLatch go = new CountDownLatch(1);
                List<Future<String>> borrows = new ArrayList<>();
                for (int index = 0; index < SHORT_BORROWERS; index++) {
                    borrows.add(threads.submit(() -> {
                        go.await();
                        // isValid asks the server without SQL text: a SELECT without FROM is not written the same way on every product.
                        try (Connection connection = pool.getConnection()) {
                            return connection.isValid(5) ? "ok" : "the lent connection does not answer";
                        } catch (SQLException failure) {
                            return failure.getMessage();
                        }
                    }));
                }
                go.countDown();
                List<String> answers = new ArrayList<>();
                for (Future<String> borrow : borrows) {
                    answers.add(borrow.get(60, TimeUnit.SECONDS));
                }
                return answers;
            } finally {
                threads.shutdownNow();
            }
        }
    }
}
