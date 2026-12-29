// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.sql.SQLException;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.support.SQLExceptionTranslator;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;

/** {@link SqlErrors#ofRepository}: the SQL failure behind a repository's exception is translated anew, and a failure without one passes as it is. */
class RepositoryFailureTest {
    private final SQLExceptionTranslator translator = (_, _, failure) -> new DuplicateKeyException("translated", failure);

    @Test
    void theSqlFailureIsFoundUnderItsWrappers() {
        SQLException sql = new SQLException("no", "23505");
        DataAccessException repository = new DataAccessResourceFailureException("wrapped", new IllegalStateException(sql));

        DataAccessException translated = SqlErrors.ofRepository(repository, translator);

        assertEquals(DuplicateKeyException.class, translated.getClass());
        assertSame(sql, translated.getCause());
    }

    @Test
    void aFailureWithNoStatementBehindItIsNotChanged() {
        DataAccessException store = new DatabaseException(DatabaseFailure.STORE_PREPARING, "not yet");
        DataAccessException connection = new CannotGetJdbcConnectionException("none", new SQLException("no"));
        DataAccessException size = new IncorrectResultSizeDataAccessException(1);

        assertSame(store, SqlErrors.ofRepository(store, translator));
        assertSame(connection, SqlErrors.ofRepository(connection, translator));
        assertSame(size, SqlErrors.ofRepository(size, translator));
        DataAccessException unknown = new DataAccessResourceFailureException("wrapped", new SQLException("no"));
        assertSame(unknown, SqlErrors.ofRepository(unknown, (_, _, _) -> null), "a translator that knows nothing leaves the failure");
    }

    @Test
    void aCyclicCauseChainTerminatesWithoutOverflow() {
        RuntimeException first = new RuntimeException("a");
        RuntimeException second = new RuntimeException("b", first);
        first.initCause(second);
        DataAccessException failure = new DataAccessResourceFailureException("cyclic", first);

        assertSame(failure, SqlErrors.ofRepository(failure, translator));
    }
}
