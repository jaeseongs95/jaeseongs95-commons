// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.Serial;
import java.sql.SQLTimeoutException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.TransactionTimedOutException;

/**
 * A database failure with a fixed reason: what the {@code SQLExceptionTranslator} of a store produces, so a store method lets Spring's exception path carry it. The message
 * never carries SQL text, parameter values or the server's own message. A caller never turns one of these into an empty result or an allow.
 */
public final class DatabaseException extends DataAccessException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** NONE: nothing was written (rolled back or never started). UNKNOWN: the commit may or may not have happened. */
    public enum Effect {
        /** Nothing was written (rolled back or never started). */
        NONE,
        /** The commit was in flight and its outcome is unknown. */
        UNKNOWN
    }

    /** The fixed database failure reason code. */
    private final DatabaseFailure code;
    /** The SQLSTATE reported by the database server, or {@code null}. */
    private final @Nullable String sqlState;
    /** Whether the failed operation had no effect or an unknown commit outcome. */
    private final Effect effect;
    /** What a {@code STORE_PREPARING} answer carries (phase, startedAt, retryAfterMs); empty otherwise. */
    private transient Map<String, Object> details;

    /**
     * Creates a database exception with empty details.
     *
     * @param code the fixed failure reason
     * @param sqlState the SQLSTATE reported by the server, or {@code null}
     * @param effect whether the operation may have taken effect
     * @param message a safe message without SQL text or parameter values
     * @param cause the underlying cause, or {@code null}
     */
    public DatabaseException(DatabaseFailure code, @Nullable String sqlState, Effect effect, String message, @Nullable Throwable cause) {
        this(code, sqlState, effect, message, cause, Map.of());
    }

    /**
     * Creates a database exception with optional structured details.
     *
     * @param code the fixed failure reason
     * @param sqlState the SQLSTATE reported by the server, or {@code null}
     * @param effect whether the operation may have taken effect
     * @param message a safe message without SQL text or parameter values
     * @param cause the underlying cause, or {@code null}
     * @param details immutable details associated with the failure
     */
    public DatabaseException(DatabaseFailure code, @Nullable String sqlState, Effect effect, String message, @Nullable Throwable cause, Map<String, Object> details) {
        super(code + ": " + message, cause);
        this.code = code;
        this.sqlState = sqlState;
        this.effect = effect;
        this.details = Map.copyOf(details);
    }

    /**
     * Creates a database exception with no SQLSTATE, {@link Effect#NONE}, and no cause.
     *
     * @param code the fixed failure reason
     * @param message a safe message without SQL text or parameter values
     */
    public DatabaseException(DatabaseFailure code, String message) {
        this(code, null, Effect.NONE, message, null);
    }

    /**
     * Creates a database exception with no SQLSTATE and {@link Effect#NONE}.
     *
     * @param code the fixed failure reason
     * @param message a safe message without SQL text or parameter values
     * @param cause the underlying cause, or {@code null}
     */
    public DatabaseException(DatabaseFailure code, String message, @Nullable Throwable cause) {
        this(code, null, Effect.NONE, message, cause);
    }

    /**
     * Deserializes this exception and resets transient {@code details} to an empty map.
     *
     * @param in the object input stream
     * @throws IOException if an I/O error occurs
     * @throws ClassNotFoundException if the class of a serialized object cannot be found
     */
    @Serial
    private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
        in.defaultReadObject();
        details = Map.of();
    }

    /**
     * The fixed reason, for example STORE_UNIQUE_VIOLATION, STORE_BUSY, MIGRATION_CHANGED.
     *
     * @return the failure reason code
     */
    public DatabaseFailure code() {
        return code;
    }

    /**
     * The SQLSTATE of the database's answer when the failure came from the server, else null.
     *
     * @return the SQLSTATE, or {@code null}
     */
    public @Nullable String sqlState() {
        return sqlState;
    }

    /**
     * Whether the operation's effect is known to be absent or unknown.
     *
     * @return the effect
     */
    public Effect effect() {
        return effect;
    }

    /**
     * Structured details attached to this failure (empty when deserialized or when none were provided).
     *
     * @return an immutable map of details
     */
    public Map<String, Object> details() {
        return details;
    }

    /**
     * The database reason a failure stands for, found along its chain of causes (Spring Data JDBC, the translators and the services wrap what they meet): its own code for a
     * {@code DatabaseException}, and {@link DatabaseFailure#STORE_TIMEOUT} for a statement or a transaction that ran past its time: Spring's {@code TransactionTimedOutException}
     * (raised before a statement starts, and no {@code DataAccessException}, so a translator never sees it), Spring's {@code QueryTimeoutException} and JDBC's
     * {@code SQLTimeoutException} (what a running statement becomes when Spring applies the remaining transaction time as the JDBC query timeout and the driver sends a
     * cancel request on expiry). A lost connection and a failure of the statement are no timeout. Empty for {@code null} or any other failure; a product that wraps a timeout in an exception
     * of its own looks for that one itself.
     *
     * @param failure the exception to inspect, or {@code null}
     * @return the database failure reason, if any
     */
    public static Optional<DatabaseFailure> reasonOf(@Nullable Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        // The whole chain is looked at; a chain that leads back into itself ends where it repeats.
        for (Throwable at = failure; at != null && seen.add(at); at = at.getCause()) {
            if (at instanceof DatabaseException database) {
                return Optional.of(database.code());
            }
            if (at instanceof TransactionTimedOutException || at instanceof QueryTimeoutException || at instanceof SQLTimeoutException) {
                return Optional.of(DatabaseFailure.STORE_TIMEOUT);
            }
        }
        return Optional.empty();
    }
}
