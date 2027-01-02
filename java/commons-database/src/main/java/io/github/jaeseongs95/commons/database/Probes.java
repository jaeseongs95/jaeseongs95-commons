// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.datasource.DataSourceUtils;

import io.github.jaeseongs95.commons.database.transaction.SqlErrors;

/** One start-up question on one connection of a data source: a connection in the caller's transaction is left as it is, any other is rolled back after the answer. */
public final class Probes {
    /**
     * The question.
     *
     * @param <T> the type of the answer
     */
    @FunctionalInterface
    public interface Question<T> {
        /**
         * Asks the database.
         *
         * @param connection the connection to ask on
         * @return the answer
         * @throws SQLException when the database fails
         */
        T ask(Connection connection) throws SQLException;
    }

    private Probes() {
    }

    /**
     * Asks one question.
     *
     * @param dataSource the database to ask
     * @param question the question
     * @param <T> the type of the answer
     * @return the answer
     * @throws DatabaseException the reason the question threw, or a mapped store failure
     */
    public static <T> T ask(DataSource dataSource, Question<T> question) {
        Connection connection;
        try {
            connection = DataSourceUtils.getConnection(dataSource);
        } catch (DataAccessException unreachable) {
            throw SqlErrors.map(unreachable, false);
        }
        try {
            boolean own = !DataSourceUtils.isConnectionTransactional(connection, dataSource);
            Throwable failure = null;
            try {
                return question.ask(connection);
            } catch (SQLException | RuntimeException refused) {
                failure = refused;
                throw refused;
            } finally {
                if (own) {
                    rollback(connection, failure);
                }
            }
        } catch (SQLException failure) {
            throw SqlErrors.map(failure, false);
        } catch (DatabaseException refused) {
            // Before DataAccessException, which DatabaseException extends: the reason a judgment threw is not wrapped again.
            throw refused;
        } catch (DataAccessException failure) {
            throw SqlErrors.map(failure, false);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    /** A rollback that fails too (the connection is gone) is added to the failure, which stays the reason. */
    private static void rollback(Connection connection, @Nullable Throwable failure) throws SQLException {
        try {
            if (!connection.getAutoCommit()) {
                connection.rollback();
            }
        } catch (SQLException rollbackFailed) {
            if (failure == null) {
                throw rollbackFailed;
            }
            failure.addSuppressed(rollbackFailed);
        }
    }
}
