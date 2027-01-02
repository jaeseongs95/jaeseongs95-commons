// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.NullMarked;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.jaeseongs95.commons.database.transaction.DatabaseTransactionManager;

/**
 * The statements of a test on the database of the product code. The product code gets connections that commit nothing by themselves, as in the product; a statement of a test takes
 * part in the transaction that the test has opened, and without one it is committed at once.
 *
 * @param client the client whose statements these are, for a helper that takes one
 * @param transactions the transactions of {@link #inTransaction}
 */
public record TestSql(JdbcClient client, TransactionOperations transactions) {
    /**
     * The statements on {@code dataSource}.
     *
     * @param dataSource the data source of the product code
     * @return the statements
     */
    public static TestSql on(DataSource dataSource) {
        return new TestSql(client(dataSource), new TransactionTemplate(new DatabaseTransactionManager(dataSource)));
    }

    /**
     * A client whose statements are committed at once outside a transaction.
     *
     * @param dataSource the data source of the product code
     * @return the client
     */
    public static JdbcClient client(DataSource dataSource) {
        return JdbcClient.create(new Committing(dataSource));
    }

    /**
     * The same as a {@link JdbcTemplate}.
     *
     * @param dataSource the data source of the product code
     * @return the template
     */
    public static JdbcTemplate template(DataSource dataSource) {
        return new JdbcTemplate(new Committing(dataSource));
    }

    /**
     * A connection that commits each statement (outside a transaction), for preparation that takes a connection.
     *
     * @param dataSource the data source of the product code
     * @return the connection; close it
     * @throws SQLException if the connection cannot be opened
     */
    public static Connection connect(DataSource dataSource) throws SQLException {
        return new Committing(dataSource).getConnection();
    }

    /**
     * A statement.
     *
     * @param sql fixed SQL
     * @return the statement
     */
    public JdbcClient.StatementSpec sql(@Untainted String sql) {
        return client.sql(sql);
    }

    /**
     * Runs work that opens no transaction itself (the repositories of a product) in one.
     *
     * @param work what to run
     */
    public void inTransaction(Runnable work) {
        transactions.executeWithoutResult(_ -> work.run());
    }

    /**
     * The same for work with a result.
     *
     * @param <T> type of the result
     * @param work what to run
     * @return the result
     */
    public <T> T inTransaction(Supplier<T> work) {
        return Objects.requireNonNull(transactions.execute(_ -> work.get()));
    }

    /** The connection of the transaction of the thread, else one that commits each statement. */
    @NullMarked
    private static final class Committing extends DelegatingDataSource {
        private final DataSource product;

        private Committing(DataSource product) {
            super(new TransactionAwareDataSourceProxy(product));
            this.product = product;
        }

        @Override
        public Connection getConnection() throws SQLException {
            Connection connection = super.getConnection();
            if (!TransactionSynchronizationManager.hasResource(product)) {
                connection.setAutoCommit(true);
            }
            return connection;
        }
    }
}
