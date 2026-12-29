// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.Optional;

import javax.sql.DataSource;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.support.SQLErrorCodeSQLExceptionTranslator;
import org.springframework.jdbc.support.SQLExceptionSubclassTranslator;
import org.springframework.jdbc.support.SQLExceptionTranslator;

import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseException.Effect;

/**
 * Spring's data access exception to the {@link DatabaseFailure} reason, in this one place. Spring's own translator reads the database's
 * answer (its error codes, chosen by the database product the DataSource reports, then the SQL state, then the JDBC exception subclass) and gives
 * a {@link DataAccessException} of one kind: a duplicate key, a lock that was not free, a deadlock victim, a query that ran out of time. This class
 * only turns that kind into the reason the callers of the store know. The server's own message is not copied into the exception message: it can
 * carry values from the statement.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SqlErrors {
    /** Spring's translator for what has no DataSource yet (a start-up connection): the JDBC exception subclass, then the standard SQL state. */
    private static final SQLExceptionTranslator STANDARD = new SQLExceptionSubclassTranslator();
    /** What Spring's translators call the operation of a failure that has no statement: the start-up and migration connections. */
    private static final String CONNECTION_TASK = "store connection";
    /** The operation Spring's translator is told a repository's failed statement was. */
    private static final String REPOSITORY_TASK = "store repository";

    /**
     * The SQL exception translator of the store: statements, and commit and rollback. The translator
     * Spring would use for the pool is made on the first failure, not before, so a pool that is still being prepared is not asked for its product name.
     */
    public static SQLExceptionTranslator translator(DataSource dataSource) {
        return new SQLExceptionTranslator() {
            private volatile SQLExceptionTranslator spring;

            @Override
            public DataAccessException translate(@NonNull String task, @Nullable @Untainted String sql, @NonNull SQLException failure) {
                SQLExceptionTranslator known = spring;
                if (known == null) {
                    known = new SQLErrorCodeSQLExceptionTranslator(dataSource);
                    spring = known;
                }
                SQLExceptionTranslator translator = known;
                DataAccessException translated = valueTooLarge(task, sql, failure).orElseGet(() -> translator.translate(task, sql, failure));
                // A failure Spring cannot class is a failed statement, not a database that is out of reach.
                return map(translated == null ? new UncategorizedSQLException(task, sql, failure) : translated, false);
            }
        };
    }

    /**
     * What a failure of a repository call is, so that it is what the {@code storeJdbc} JdbcClient throws for the same failure. A repository runs on a template with Spring's default
     * translator, which reads the database's answer differently from the store's; the {@link SQLException} behind the failure (also under Spring Data's own wrapper of an aggregate
     * write) is therefore translated again by {@code translator}, the store's. A failure with no SQL statement behind it passes as it is, as it does from the JdbcClient: a
     * {@link DatabaseException}, a connection Spring could not get ({@link CannotGetJdbcConnectionException}), a missing parent, a result of the wrong size.
     */
    public static DataAccessException ofRepository(DataAccessException failure, SQLExceptionTranslator translator) {
        if (failure instanceof DatabaseException || failure instanceof CannotGetJdbcConnectionException) {
            return failure;
        }
        for (Throwable cause = failure.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                DataAccessException translated = translator.translate(REPOSITORY_TASK, null, sql);
                return translated == null ? failure : translated;
            }
        }
        return failure;
    }

    /**
     * The reasons a data access exception can map to, each with its fixed message. The constant is the {@link DatabaseFailure}
     * the {@link DatabaseException} carries (the same name). The classes are Spring's, most specific first.
     */
    @RequiredArgsConstructor
    enum Reason {
        STORE_BUSY("A lock was not free."),
        STORE_CONFLICT("The statement conflicted with another transaction (a serialization failure or a deadlock victim)."),
        STORE_UNIQUE_VIOLATION("A unique key already exists."),
        STORE_TIMEOUT("The statement or the transaction ran past its time limit."),
        STORE_RESOURCE_EXHAUSTED("The database has no room or memory left."),
        INVALID_INPUT("A value the database cannot store."),
        STORE_RESULT_UNKNOWN("The connection was lost while committing; the result is unknown."),
        STORE_UNREACHABLE("The database cannot be reached."),
        STORE_FAILURE("The database statement failed.");

        private final String message;

        DatabaseFailure code() {
            return DatabaseFailure.valueOf(name());
        }

        /** The reason of a failure Spring already classified. */
        static Reason of(DataAccessException failure) {
            return switch (failure) {
                case DuplicateKeyException _ -> STORE_UNIQUE_VIOLATION;
                case DataIntegrityViolationException _ -> INVALID_INPUT;
                case CannotAcquireLockException _ -> STORE_BUSY;
                // The connection is no longer good and must be replaced (java.sql.SQLRecoverableException, Oracle's lost connection), or failed for now
                // (java.sql.SQLTransientConnectionException): the database is out of reach either way.
                case RecoverableDataAccessException _ -> STORE_UNREACHABLE;
                case TransientDataAccessResourceException _ -> STORE_UNREACHABLE;
                case ConcurrencyFailureException _ -> STORE_CONFLICT; // a deadlock victim, a serialization failure: Spring's classes for them are deprecated, this is their parent
                case QueryTimeoutException _ -> STORE_TIMEOUT;
                case DataAccessResourceFailureException resource -> resource(resource);
                default -> STORE_FAILURE;
            };
        }

        /** A resource failure of Spring's is a connection that is gone or a database that is full; Spring has one class for both, so the SQL state it carries tells them apart. */
        private static Reason resource(DataAccessResourceFailureException failure) {
            if (failure.getCause() instanceof SQLException sql && sql.getSQLState() != null) {
                String state = sql.getSQLState();
                if ("53100".equals(state) || "53200".equals(state)) {
                    return STORE_RESOURCE_EXHAUSTED;
                }
                if ("57014".equals(state)) {
                    return STORE_TIMEOUT;
                }
            }
            return STORE_UNREACHABLE;
        }
    }

    /** What a failure of COMMIT itself is: a connection lost there leaves the result unknown, every other reason stays. */
    public static DatabaseException ofCommit(DatabaseException failure) {
        if (failure.code() != DatabaseFailure.STORE_UNREACHABLE) {
            return failure;
        }
        return new DatabaseException(DatabaseFailure.STORE_RESULT_UNKNOWN, failure.sqlState(), Effect.UNKNOWN, Reason.STORE_RESULT_UNKNOWN.message, failure.getCause());
    }

    /** @param commitStarted true when the failure came while COMMIT was in flight, so a lost connection leaves the result unknown */
    public static DatabaseException map(DataAccessException failure, boolean commitStarted) {
        if (failure instanceof DatabaseException already) { // a DatabaseException is a DataAccessException too: it already has its reason
            return already;
        }
        Reason found = Reason.of(failure);
        Reason reason = found == Reason.STORE_UNREACHABLE && commitStarted ? Reason.STORE_RESULT_UNKNOWN : found;
        Effect effect = reason == Reason.STORE_RESULT_UNKNOWN ? Effect.UNKNOWN : Effect.NONE;
        String state = failure.getCause() instanceof SQLException sql ? sql.getSQLState() : null;
        return new DatabaseException(reason.code(), state, effect, reason.message, failure);
    }

    /** A SQL failure from a connection that is not the pool's (the start-up connection, the migration connection). */
    public static DatabaseException map(SQLException failure, boolean commitStarted) {
        DataAccessException translated = valueTooLarge(CONNECTION_TASK, null, failure).orElseGet(() -> STANDARD.translate(CONNECTION_TASK, null, failure));
        return map(translated == null ? new UncategorizedSQLException(CONNECTION_TASK, null, failure) : translated, commitStarted);
    }

    /**
     * Oracle's refusal of a value longer than its column (ORA-12899, SQL state 72000), which neither Spring's error codes for Oracle nor the SQL state classes name: the value
     * cannot be stored, as a too long value is on the other products (SQL state 22001).
     */
    private static Optional<DataAccessException> valueTooLarge(String task, @Nullable String sql, SQLException failure) {
        if ("72000".equals(failure.getSQLState()) && failure.getErrorCode() == ORACLE_VALUE_TOO_LARGE) {
            return Optional.of(new DataIntegrityViolationException(task + ": " + failure.getMessage(), failure));
        }
        return Optional.empty();
    }

    /** ORA-12899: value too large for column (https://docs.oracle.com/en/error-help/db/ora-12899/). */
    private static final int ORACLE_VALUE_TOO_LARGE = 12899;

    /** A pool that cannot lend a connection: exhausted when no connection failure stands behind it, unreachable when one does. */
    public static DatabaseException map(SQLTransientConnectionException failure, int waiting) {
        if (failure.getCause() != null || failure.getNextException() != null) {
            return new DatabaseException(DatabaseFailure.STORE_UNREACHABLE, null, Effect.NONE, Reason.STORE_UNREACHABLE.message, failure);
        }
        return new DatabaseException(DatabaseFailure.STORE_POOL_EXHAUSTED, null, Effect.NONE,
                "No connection was free in time (threadsAwaitingConnection=" + waiting + ").", failure);
    }
}
