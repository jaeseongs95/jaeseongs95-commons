// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.transaction;

import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Set;

import javax.sql.DataSource;

import lombok.RequiredArgsConstructor;
import org.checkerframework.checker.tainting.qual.Untainted;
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
public final class SqlErrors {
    /** Spring's translator for what has no DataSource yet (a start-up connection): the JDBC exception subclass, then the standard SQL state. */
    private static final SQLExceptionTranslator STANDARD = new SQLExceptionSubclassTranslator();
    /** What Spring's translators call the operation of a failure that has no statement: start-up or unpooled connections. */
    private static final String CONNECTION_TASK = "database connection";
    /** The operation Spring's translator is told a repository's failed statement was. */
    private static final String REPOSITORY_TASK = "database repository";

    private SqlErrors() {
    }

    /**
     * The SQL exception translator of the store: statements, and commit and rollback. The translator
     * Spring would use for the pool is made on the first failure, not before, so a pool that is still being prepared is not asked for its product name.
     *
     * @param dataSource the pool's data source
     * @return an exception translator producing {@link DatabaseException}
     */
    public static SQLExceptionTranslator translator(DataSource dataSource) {
        return new SQLExceptionTranslator() {
            private volatile @Nullable SQLExceptionTranslator spring;

            @Override
            public DataAccessException translate(String task, @Nullable @Untainted String sql, SQLException failure) {
                SQLExceptionTranslator known = spring;
                if (known == null) {
                    known = new SQLErrorCodeSQLExceptionTranslator(dataSource);
                    spring = known;
                }
                SQLExceptionTranslator translator = known;
                DataAccessException translated = productFailure(task, failure).orElseGet(() -> translator.translate(task, sql, failure));
                // A failure Spring cannot class is a failed statement, not a database that is out of reach.
                return map(translated == null ? new UncategorizedSQLException(task, sql, failure) : translated, false);
            }
        };
    }

    /**
     * What a failure of a repository call is, so that it matches what a {@code JdbcClient} built with {@link #translator(DataSource)} throws for the same failure. A repository runs on a template with Spring's default
     * translator, which reads the database's answer differently from the store's; the {@link SQLException} behind the failure (also under Spring Data's own wrapper of an aggregate
     * write) is therefore translated again by {@code translator}, the store's. A failure with no SQL statement behind it passes as it is, as it does from the JdbcClient: a
     * {@link DatabaseException}, a connection Spring could not get ({@link CannotGetJdbcConnectionException}), a missing parent, a result of the wrong size.
     *
     * @param failure the repository failure
     * @param translator the store's exception translator
     * @return the translated exception, or {@code failure} unchanged if no {@link SQLException} cause is found
     */
    public static DataAccessException ofRepository(DataAccessException failure, SQLExceptionTranslator translator) {
        if (failure instanceof DatabaseException || failure instanceof CannotGetJdbcConnectionException) {
            return failure;
        }
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        seen.add(failure);
        for (Throwable cause = failure.getCause(); cause != null && seen.add(cause); cause = cause.getCause()) {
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
        STORE_RESULT_UNKNOWN("The commit failed without saying whether it took effect; the result is unknown."),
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

    /**
     * What a failure of COMMIT itself is. A connection lost there, a time limit that ran out there and a failure that cannot be classed do not say whether the database had
     * already committed, so the result is unknown. Every other reason (a conflict, a unique key, a full disk) says that nothing was written, and stays.
     *
     * @param failure the exception thrown during commit
     * @return a {@link DatabaseFailure#STORE_RESULT_UNKNOWN} exception when the outcome is not known, otherwise {@code failure}
     */
    public static DatabaseException ofCommit(DatabaseException failure) {
        DatabaseFailure code = failure.code();
        if (code != DatabaseFailure.STORE_UNREACHABLE && code != DatabaseFailure.STORE_TIMEOUT && code != DatabaseFailure.STORE_FAILURE) {
            return failure;
        }
        return new DatabaseException(DatabaseFailure.STORE_RESULT_UNKNOWN, failure.sqlState(), Effect.UNKNOWN, Reason.STORE_RESULT_UNKNOWN.message, failure.getCause());
    }

    /**
     * Maps a Spring {@link DataAccessException} to a {@link DatabaseException}.
     *
     * @param failure the Spring data access failure
     * @param commitStarted true when the failure came while COMMIT was in flight, so a lost connection leaves the result unknown
     * @return the mapped {@link DatabaseException}
     */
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

    /**
     * A SQL failure from a connection that is not the pool's (the start-up connection, the migration connection).
     *
     * @param failure the SQL exception
     * @param commitStarted true when the failure came while COMMIT was in flight
     * @return the mapped {@link DatabaseException}
     */
    public static DatabaseException map(SQLException failure, boolean commitStarted) {
        DataAccessException translated = productFailure(CONNECTION_TASK, failure).orElseGet(() -> STANDARD.translate(CONNECTION_TASK, null, failure));
        return map(translated == null ? new UncategorizedSQLException(CONNECTION_TASK, null, failure) : translated, commitStarted);
    }

    /**
     * Product-specific failures that neither Spring's default error-code table nor the standard SQL state classes recognize. Data integrity violations:
     * Oracle's ORA-12899 (value too large for column, SQL state 72000) and MySQL 8.0.16+'s ER_CHECK_CONSTRAINT_VIOLATED (error 3819, SQL state HY000). A conflict with another
     * transaction: ER_CHECKREAD (error 1020, SQL state HY000), which MariaDB gives when {@code innodb_snapshot_isolation} is on and a row changed after the transaction's
     * snapshot.
     */
    private static Optional<DataAccessException> productFailure(String task, SQLException failure) {
        if ("72000".equals(failure.getSQLState()) && failure.getErrorCode() == ORACLE_VALUE_TOO_LARGE
                || "HY000".equals(failure.getSQLState()) && failure.getErrorCode() == MYSQL_CHECK_VIOLATION) {
            return Optional.of(new DataIntegrityViolationException(task + ": " + failure.getMessage(), failure));
        }
        if ("HY000".equals(failure.getSQLState()) && failure.getErrorCode() == RECORD_CHANGED_SINCE_READ) {
            return Optional.of(new ConcurrencyFailureException(task + ": " + failure.getMessage(), failure));
        }
        return Optional.empty();
    }

    /** ER_CHECKREAD (<a href="https://mariadb.com/kb/en/innodb-system-variables/#innodb_snapshot_isolation">innodb_snapshot_isolation</a>). */
    private static final int RECORD_CHANGED_SINCE_READ = 1020;

    /** ORA-12899: value too large for column (<a href="https://docs.oracle.com/en/error-help/db/ora-12899/">ORA-12899</a>). */
    private static final int ORACLE_VALUE_TOO_LARGE = 12899;
    /** MySQL ER_CHECK_CONSTRAINT_VIOLATED (error 3819, SQL state HY000). */
    private static final int MYSQL_CHECK_VIOLATION = 3819;

    /**
     * A pool that cannot lend a connection: exhausted only when a known pool reports awaiting count ({@code waiting >= 0}), no underlying cause or chained exception
     * exists, and no driver SQLState is carried; otherwise unreachable.
     *
     * @param failure the transient connection exception from the pool or driver
     * @param waiting the number of threads waiting for a connection, or {@code -1} if unknown (for example a non-Hikari data source)
     * @return the mapped {@link DatabaseException}
     */
    public static DatabaseException map(SQLTransientConnectionException failure, int waiting) {
        String sqlState = failure.getSQLState();
        if (waiting < 0 || failure.getCause() != null || failure.getNextException() != null || (sqlState != null && !sqlState.isBlank())) {
            return new DatabaseException(DatabaseFailure.STORE_UNREACHABLE, sqlState, Effect.NONE, Reason.STORE_UNREACHABLE.message, failure);
        }
        return new DatabaseException(DatabaseFailure.STORE_POOL_EXHAUSTED, null, Effect.NONE,
                "No connection was free in time (threadsAwaitingConnection=" + waiting + ").", failure);
    }
}
