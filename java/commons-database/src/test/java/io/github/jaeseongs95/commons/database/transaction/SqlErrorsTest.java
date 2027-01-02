// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.sql.SQLException;
import java.sql.SQLRecoverableException;
import java.sql.SQLTransientConnectionException;

import javax.sql.DataSource;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.support.SQLExceptionTranslator;
import org.springframework.transaction.TransactionTimedOutException;

import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * Spring's data access exception to the reason. The store no longer reads SQLSTATE itself: Spring's translator names the kind of failure and
 * {@link SqlErrors} turns the kind into the reason. The cases are every kind the mapping names, the two resource failures told apart by the SQL
 * state they carry. They are also a lost connection with and without COMMIT in flight, an exception that already is a {@link DatabaseException}, and the path of a
 * raw {@link SQLException} (the start-up and migration connections, which have no DataSource to ask for vendor error codes).
 */
@VeridgerKind("UNIT")
class SqlErrorsTest {
    private static DatabaseFailure code(DataAccessException failure, boolean commitStarted) {
        return SqlErrors.map(failure, commitStarted).code();
    }

    private static DataAccessResourceFailureException resourceFailure(@Nullable String sqlState) {
        return new DataAccessResourceFailureException("x", new SQLException("x", sqlState));
    }

    /** S1: each kind of Spring exception gives the reason the callers of the store know. */
    @Test
    void eachSpringExceptionKindGivesItsReason() {
        assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, code(new DuplicateKeyException("x"), false));
        assertEquals(DatabaseFailure.STORE_BUSY, code(new CannotAcquireLockException("x"), false));
        assertEquals(DatabaseFailure.STORE_CONFLICT, code(new ConcurrencyFailureException("x"), false));
        assertEquals(DatabaseFailure.STORE_CONFLICT, code(new PessimisticLockingFailureException("x"), false));
        assertEquals(DatabaseFailure.STORE_TIMEOUT, code(new QueryTimeoutException("x"), false));
        assertEquals(DatabaseFailure.INVALID_INPUT, code(new DataIntegrityViolationException("x"), false));
        assertEquals(DatabaseFailure.STORE_FAILURE, code(new InvalidDataAccessApiUsageException("x"), false));
    }

    /**
     * a transaction that ran past its time is raised by Spring itself (it is no {@code DataAccessException}, so the translator never sees it) and is the store's
     * {@code STORE_TIMEOUT} for whoever answers the caller; a failure that is no store failure has no reason.
     */
    @Test
    void aTransactionThatRanPastItsTimeIsStoreTimeoutAndAnotherFailureHasNoReason() {
        assertEquals(java.util.Optional.of(DatabaseFailure.STORE_TIMEOUT), DatabaseException.reasonOf(new TransactionTimedOutException("Transaction timed out")));
        assertEquals(java.util.Optional.of(DatabaseFailure.STORE_BUSY), DatabaseException.reasonOf(SqlErrors.map(new CannotAcquireLockException("x"), false)));
        assertEquals(java.util.Optional.empty(), DatabaseException.reasonOf(new IllegalStateException("x")));
        assertEquals(java.util.Optional.empty(), DatabaseException.reasonOf(null));
    }

    /**
     * the reason is found wherever the failure was wrapped on its way out of a service (Spring Data JDBC, the translators); a lost connection and a failure of the statement are no timeout.
     */
    @Test
    void aTimeoutIsFoundInTheCauseChain() {
        DatabaseFailure timeout = DatabaseFailure.STORE_TIMEOUT;
        assertEquals(java.util.Optional.of(timeout), DatabaseException.reasonOf(new QueryTimeoutException("cancelled", new SQLException("canceled", "57014"))));
        assertEquals(java.util.Optional.of(timeout), DatabaseException.reasonOf(new IllegalStateException("outer", new RuntimeException("middle", new TransactionTimedOutException("deadline")))));
        assertEquals(java.util.Optional.of(timeout), DatabaseException.reasonOf(new org.springframework.jdbc.UncategorizedSQLException("insert", "INSERT", new java.sql.SQLTimeoutException("timed out"))));
        assertEquals(java.util.Optional.of(timeout), DatabaseException.reasonOf(new RuntimeException("wrapped", SqlErrors.map(new SQLException("canceling statement", "57014"), false))));
        assertEquals(java.util.Optional.empty(), DatabaseException.reasonOf(new RuntimeException("wrapped", new SQLException("canceling statement", "57014"))));
        assertEquals(java.util.Optional.empty(), DatabaseException.reasonOf(new RuntimeException("lost", new SQLException("connection closed", "08006"))));
        // a cycle of causes ends
        RuntimeException first = new RuntimeException("a");
        RuntimeException second = new RuntimeException("b", first);
        first.initCause(second);
        assertEquals(java.util.Optional.empty(), DatabaseException.reasonOf(first));
    }

    /** S1: Spring has one class for a gone connection and a full database; the SQL state its cause carries tells them apart. */
    @Test
    void aResourceFailureIsToldApartBySqlState() {
        assertEquals(DatabaseFailure.STORE_RESOURCE_EXHAUSTED, code(resourceFailure("53100"), false));
        assertEquals(DatabaseFailure.STORE_RESOURCE_EXHAUSTED, code(resourceFailure("53200"), false));
        assertEquals(DatabaseFailure.STORE_TIMEOUT, code(resourceFailure("57014"), false));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, code(resourceFailure("57P01"), false));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, code(resourceFailure("53300"), false));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, code(resourceFailure(null), false));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, code(new DataAccessResourceFailureException("no cause"), false));
    }

    /** S2: a lost connection is unreachable, or an unknown result when COMMIT was in flight. */
    @ParameterizedTest
    @ValueSource(strings = {"57P01", "57P02", "57P03", "53300", "08006", "08001"})
    void aLostConnectionIsUnreachableUnlessCommitWasInFlight(String state) {
        DatabaseException notCommitting = SqlErrors.map(resourceFailure(state), false);
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, notCommitting.code(), state);
        assertEquals(DatabaseException.Effect.NONE, notCommitting.effect(), state);
        DatabaseException committing = SqlErrors.map(resourceFailure(state), true);
        assertEquals(DatabaseFailure.STORE_RESULT_UNKNOWN, committing.code(), state);
        assertEquals(DatabaseException.Effect.UNKNOWN, committing.effect(), state);
        assertEquals(state, committing.sqlState(), state);
    }

    /** S2: COMMIT in flight changes only a lost connection; a failure that says what happened keeps its reason and its effect. */
    @Test
    void commitInFlightDoesNotChangeAFailureThatIsNotALostConnection() {
        assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, code(new DuplicateKeyException("x"), true));
        assertEquals(DatabaseFailure.STORE_CONFLICT, code(new ConcurrencyFailureException("x"), true));
        assertEquals(DatabaseFailure.STORE_RESOURCE_EXHAUSTED, code(resourceFailure("53100"), true));
        assertEquals(DatabaseException.Effect.NONE, SqlErrors.map(new DuplicateKeyException("x"), true).effect());
    }

    /** S3: a kind the mapping does not know is a plain failure; an exception that already is a DatabaseException is returned as it is. */
    @Test
    void anUnknownKindIsAPlainFailureAndAStoreExceptionStaysAsItIs() {
        DatabaseException unknown = SqlErrors.map(new InvalidDataAccessApiUsageException("x"), true);
        assertEquals(DatabaseFailure.STORE_FAILURE, unknown.code());
        assertEquals(DatabaseException.Effect.NONE, unknown.effect());
        DatabaseException already = new DatabaseException(DatabaseFailure.STORE_PREPARING, "starting");
        assertSame(already, SqlErrors.map(already, true));
        assertSame(already, SqlErrors.map(already, false));
    }

    /** The message is the reason's fixed text: the server's own message can carry values from the statement and is not copied. */
    @Test
    void theServersMessageIsNotCopiedIntoTheReason() {
        DatabaseException mapped = SqlErrors.map(new DuplicateKeyException("x", new SQLException("Key (secret)=(value) already exists.", "23505")), false);
        assertEquals("STORE_UNIQUE_VIOLATION: A unique key already exists.", mapped.getMessage());
        assertEquals("23505", mapped.sqlState());
    }

    /**
     * A raw SQLException of a connection that is not the pool's goes through Spring's standard translator (the JDBC exception subclass, then the SQL
     * state class), with no vendor error code table: so a unique violation is told by 23505 only if Spring's SQL state translator knows it. The
     * values here are what Spring 7's SQLExceptionSubclassTranslator gives, checked against the library. A serialization failure (40001) is left out
     * on purpose: this path gives it a different Spring kind than the DataSource path does.
     */
    @Test
    void aRawSqlExceptionIsMappedThroughSpringsStandardTranslator() {
        assertEquals(DatabaseFailure.STORE_UNIQUE_VIOLATION, SqlErrors.map(new SQLException("x", "23505"), false).code());
        assertEquals(DatabaseFailure.INVALID_INPUT, SqlErrors.map(new SQLException("x", "22021"), false).code());
        assertEquals(DatabaseFailure.STORE_CONFLICT, SqlErrors.map(new SQLException("x", "40P01"), false).code());
        assertEquals(DatabaseFailure.STORE_TIMEOUT, SqlErrors.map(new SQLException("x", "57014"), false).code());
        assertEquals(DatabaseFailure.STORE_RESOURCE_EXHAUSTED, SqlErrors.map(new SQLException("x", "53100"), false).code());
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, SqlErrors.map(new SQLException("x", "57P01"), false).code());
        assertEquals(DatabaseFailure.STORE_RESULT_UNKNOWN, SqlErrors.map(new SQLException("x", "57P01"), true).code());
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, SqlErrors.map(new SQLException("x", "08006"), false).code());
        assertEquals(DatabaseFailure.STORE_RESULT_UNKNOWN, SqlErrors.map(new SQLException("x", "08006"), true).code());
    }

    /** A raw SQLException Spring cannot classify (no SQL state, or a state class it does not know) is a plain failure. */
    @Test
    void aRawSqlExceptionSpringCannotClassifyIsAPlainFailure() {
        assertEquals(DatabaseFailure.STORE_FAILURE, SqlErrors.map(new SQLException("x", "42P01"), false).code());
        assertEquals(DatabaseFailure.STORE_FAILURE, SqlErrors.map(new SQLException("x", "42P01"), true).code());
        assertEquals(DatabaseFailure.STORE_FAILURE, SqlErrors.map(new SQLException("x", "55P03"), false).code());
        assertEquals(DatabaseFailure.STORE_FAILURE, SqlErrors.map(new SQLException("x", (String) null), false).code());
        assertEquals(DatabaseException.Effect.NONE, SqlErrors.map(new SQLException("x", "42P01"), true).effect());
        assertEquals(DatabaseException.Effect.UNKNOWN, SqlErrors.map(new SQLException("x", "57P01"), true).effect());
    }

    @Test
    void ofCommitTurnsAFailureThatDoesNotSayWhetherItCommittedIntoResultUnknown() {
        DatabaseException unreachable = new DatabaseException(DatabaseFailure.STORE_UNREACHABLE, "08006", DatabaseException.Effect.NONE, "lost", new SQLException("lost", "08006"));
        DatabaseException committed = SqlErrors.ofCommit(unreachable);
        assertEquals(DatabaseFailure.STORE_RESULT_UNKNOWN, committed.code());
        assertEquals(DatabaseException.Effect.UNKNOWN, committed.effect());
        assertEquals("08006", committed.sqlState());

        DatabaseException conflict = new DatabaseException(DatabaseFailure.STORE_CONFLICT, "40001", DatabaseException.Effect.NONE, "conflict", null);
        assertSame(conflict, SqlErrors.ofCommit(conflict));

        for (DatabaseException silent : List.of(SqlErrors.map(new SQLException("statement timeout", "57014"), false), SqlErrors.map(new SQLException("x", "42P01"), false))) {
            DatabaseException unknown = SqlErrors.ofCommit(silent);
            assertEquals(DatabaseFailure.STORE_RESULT_UNKNOWN, unknown.code(), silent.code().name());
            assertEquals(DatabaseException.Effect.UNKNOWN, unknown.effect());
            assertEquals(silent.sqlState(), unknown.sqlState());
        }
    }

    @Test
    void transientPoolFailureMapsToExhaustedOrUnreachable() {
        DatabaseException exhausted = SqlErrors.map(new SQLTransientConnectionException("pool timeout"), 3);
        assertEquals(DatabaseFailure.STORE_POOL_EXHAUSTED, exhausted.code());
        assertEquals(DatabaseException.Effect.NONE, exhausted.effect());

        DatabaseException withCause = SqlErrors.map(new SQLTransientConnectionException("lost", new SQLException("broken", "08006")), 0);
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, withCause.code());

        SQLTransientConnectionException withNext = new SQLTransientConnectionException("lost");
        withNext.setNextException(new SQLException("broken", "08006"));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, SqlErrors.map(withNext, 0).code());

        DatabaseException unknownPool = SqlErrors.map(new SQLTransientConnectionException("refused", "08001"), -1);
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, unknownPool.code());
        assertEquals("08001", unknownPool.sqlState());

        DatabaseException unknownPoolNoState = SqlErrors.map(new SQLTransientConnectionException("refused"), -1);
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, unknownPoolNoState.code());

        DatabaseException knownPoolWithState = SqlErrors.map(new SQLTransientConnectionException("refused", "08001"), 0);
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, knownPoolWithState.code());
        assertEquals("08001", knownPoolWithState.sqlState());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0018")
    void oracleValueTooLargeAndRecoverableExceptionsAndTranslatorUnclassifiedMapCorrectly() {
        SQLException ora12899 = new SQLException("ORA-12899", "72000", 12899);
        assertEquals(DatabaseFailure.INVALID_INPUT, SqlErrors.map(ora12899, false).code());
        assertEquals(DatabaseFailure.STORE_CONFLICT, SqlErrors.map(new SQLException("Record has changed since last read", "HY000", 1020), false).code());
        SQLException mysql3819 = new SQLException("Check constraint violated", "HY000", 3819);
        assertEquals(DatabaseFailure.INVALID_INPUT, SqlErrors.map(mysql3819, false).code());

        assertEquals(DatabaseFailure.STORE_UNREACHABLE, code(new RecoverableDataAccessException("lost"), false));
        assertEquals(DatabaseFailure.STORE_RESULT_UNKNOWN, code(new RecoverableDataAccessException("lost"), true));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, code(new TransientDataAccessResourceException("lost"), false));
        assertEquals(DatabaseFailure.STORE_UNREACHABLE, SqlErrors.map(new SQLRecoverableException("lost"), false).code());
        assertEquals(DatabaseFailure.STORE_RESULT_UNKNOWN, SqlErrors.map(new SQLRecoverableException("lost"), true).code());

        SQLExceptionTranslator translator = SqlErrors.translator(Mockito.mock(DataSource.class));
        DataAccessException translatedOra = translator.translate("insert", "INSERT INTO t VALUES (?)", ora12899);
        assertEquals(DatabaseFailure.INVALID_INPUT, assertInstanceOf(DatabaseException.class, translatedOra).code());

        DataAccessException unclassified = translator.translate("query", "SELECT 1", new SQLException("unknown", "99999", 99999));
        assertEquals(DatabaseFailure.STORE_FAILURE, assertInstanceOf(DatabaseException.class, unclassified).code());
    }
}
