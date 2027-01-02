// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import javax.sql.DataSource;

import lombok.extern.slf4j.Slf4j;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * Applies numbered scripts and keeps every attempt in a history table. Each attempt is one transaction of the caller's transaction manager: the attempt's row is inserted first
 * (as {@code FAILED}), then the {@link AttemptBody} runs the statements, and the row is turned to {@code SUCCEEDED} before the commit. A failed statement rolls all of it back and
 * the failed attempt is recorded in a transaction of its own. A commit whose answer is lost counts as a success only when a new transaction reads the success.
 *
 * <p>On a database whose DDL commits at once the statements are committed one by one, each with the count of the finished ones, and a later attempt goes on after the last
 * finished one. The transaction manager has to be a {@link DataSourceTransactionManager} there, so that one connection is kept from one statement to the next. The locks and the
 * reads of a body end with the first DDL statement.
 *
 * <p>Because a DDL commit releases every lock of the transaction, on such a database a run also locks the one row of {@code <table>_lock} in a transaction of a second connection
 * of the data source, from before it reads the history until it ends: a second runner waits there, then reads what the first one did. The data source has to give two
 * connections at the same time. How long a runner waits is the database's setting; a wait that ends without the row is {@link MigrationCode#CONCURRENT_RUNNER}.
 *
 * <p>The runner commits no connection itself, and {@link #migrate} and {@link #prepare} refuse to run inside a transaction of the caller. Runners that start at the same moment
 * apply each script once: where DDL is part of the transaction the key of the history table makes the second one wait and then read what the first one did, elsewhere the run
 * lock does.
 */
@Slf4j
public final class HistoryMigrator {
    private final DataSource dataSource;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;
    private final MigrationOptions options;
    private final JdbcClient jdbc;

    /**
     * Creates the runner.
     *
     * @param dataSource the database, with an account that may create tables
     * @param transactionManager the transaction manager of that data source
     * @param clock the application's clock, which stamps the history rows
     * @param options what the caller decides
     * @throws NullPointerException if an argument is {@code null}
     */
    public HistoryMigrator(DataSource dataSource, PlatformTransactionManager transactionManager, Clock clock, MigrationOptions options) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.options = Objects.requireNonNull(options, "options");
        this.jdbc = JdbcClient.create(dataSource);
    }

    /**
     * Makes the schema, the history table and, on a database whose DDL commits at once, the progress table and the lock table with its row when they are not there.
     *
     * @param target the history table
     * @throws IllegalStateException inside a transaction
     * @throws MigrationException if they cannot be made ({@link MigrationCode#FAILED})
     */
    public void prepare(MigrationTarget target) {
        Objects.requireNonNull(target, "target");
        requireNoTransaction();
        prepare(target, dialect());
    }

    /**
     * What the history table says. Nothing is written; a transaction of the caller is joined.
     *
     * @param target the history table
     * @return the history, empty when the table is not there
     * @throws MigrationException if the history cannot be read ({@link MigrationCode#FAILED})
     */
    public Optional<MigrationHistory> readHistory(MigrationTarget target) {
        Objects.requireNonNull(target, "target");
        SqlTarget dialect = dialect();
        try {
            Connection connection = DataSourceUtils.getConnection(dataSource);
            try {
                if (!new SchemaMetadata(connection, target.schema(), dialect.ddl()).hasTable(target.table())) {
                    return Optional.empty();
                }
            } finally {
                DataSourceUtils.releaseConnection(connection, dataSource);
            }
            return Optional.of(new HistoryTable(target).read(jdbc));
        } catch (SQLException | DataAccessException failure) {
            throw unreadable(target, failure);
        }
    }

    /**
     * Checks that every script is applied as it is, without writing anything.
     *
     * @param target the history table
     * @param scripts all scripts
     * @return the history
     * @throws MigrationException when the database is not up to date ({@link MigrationHistory#requireUpToDate})
     */
    public MigrationHistory verify(MigrationTarget target, List<MigrationScript> scripts) {
        Objects.requireNonNull(scripts, "scripts");
        MigrationHistory history = readHistory(target).orElseGet(() -> new MigrationHistory(target.location(), List.of()));
        history.requireUpToDate(scripts, options.acceptedDigests());
        return history;
    }

    /**
     * Applies the pending scripts in number order.
     *
     * @param target the history table
     * @param scripts all scripts
     * @return the scripts this call applied
     * @throws IllegalStateException inside a transaction
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     */
    public List<MigrationScript> migrate(MigrationTarget target, List<MigrationScript> scripts) {
        return migrate(target, scripts, (_, script) -> script.run());
    }

    /**
     * Applies the pending scripts in number order, each in the caller's body.
     *
     * @param target the history table
     * @param scripts all scripts
     * @param body what happens in the transaction of each attempt
     * @return the scripts this call applied
     * @throws IllegalStateException inside a transaction, or on a database whose DDL commits at once when the data source gives no second connection or the transaction manager
     *     is not a {@link DataSourceTransactionManager}
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     */
    public List<MigrationScript> migrate(MigrationTarget target, List<MigrationScript> scripts, AttemptBody body) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(scripts, "scripts");
        Objects.requireNonNull(body, "body");
        requireNoTransaction();
        SqlTarget dialect = dialect();
        boolean stepwise = dialect.ddl().ddlCommitsImmediately();
        if (stepwise && !(transactionManager instanceof DataSourceTransactionManager)) {
            throw new IllegalStateException("A database whose DDL commits at once needs a DataSourceTransactionManager, which keeps one connection from statement to statement.");
        }
        prepare(target, dialect);
        @Nullable Connection pinned = stepwise ? pin() : null;
        try {
            @Nullable RunLock lock = stepwise ? RunLock.take(dataSource, target) : null;
            try {
                return new Run(target, List.copyOf(scripts), body, dialect, stepwise).apply();
            } finally {
                if (lock != null) {
                    lock.release();
                }
            }
        } finally {
            if (pinned != null) {
                TransactionSynchronizationManager.unbindResource(dataSource);
                DataSourceUtils.releaseConnection(pinned, dataSource);
            }
        }
    }

    /** Keeps one connection for the transactions of a run, unless the thread has one already. */
    private @Nullable Connection pin() {
        if (TransactionSynchronizationManager.hasResource(dataSource)) {
            return null;
        }
        Connection connection = DataSourceUtils.getConnection(dataSource);
        TransactionSynchronizationManager.bindResource(dataSource, new ConnectionHolder(connection));
        return connection;
    }

    private static void requireNoTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("A migration makes its own transactions and cannot run inside one.");
        }
    }

    private SqlTarget dialect() {
        SqlTarget target = options.target();
        if (target == null) {
            try {
                Connection connection = DataSourceUtils.getConnection(dataSource);
                try {
                    target = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName());
                } finally {
                    DataSourceUtils.releaseConnection(connection, dataSource);
                }
            } catch (SQLException | DataAccessException failure) {
                throw new MigrationException(MigrationCode.FAILED, "The database product could not be read; nothing was applied.", failure);
            }
        }
        return options.columnTypes().applyTo(target);
    }

    // ------------------------------------------------------------------------------------------------------------ tables

    @FunctionalInterface
    private interface Work<T> {
        T apply(Connection connection) throws SQLException;
    }

    private <T> T inTransaction(Work<T> work) throws SQLException {
        AttemptTransaction transaction = AttemptTransaction.begin(transactionManager, dataSource, "migration history");
        T result;
        try {
            result = work.apply(transaction.connection());
        } catch (Throwable failure) {
            transaction.rollbackAfter(failure);
            throw failure;
        }
        transaction.commit();
        return result;
    }

    private void prepare(MigrationTarget target, SqlTarget dialect) {
        DdlSyntax ddl = dialect.ddl();
        ScriptTranslator translator = new ScriptTranslator(dialect);
        HistoryTable table = new HistoryTable(target);
        try {
            Optional<@Untainted String> createSchema = ddl.createSchema(target.schema());
            Work<Boolean> schemaExists = connection -> new SchemaMetadata(connection, target.schema(), ddl).exists();
            if (createSchema.isEmpty()) {
                requireSchema(target, ddl);
            } else if (!inTransaction(schemaExists)) {
                create(createSchema.get(), schemaExists);
            }
            createTable(target, ddl, target.table(),
                    table.createHistory(translator, dialect.columnTypes().timestampType(), options.timePrecision()));
            if (ddl.ddlCommitsImmediately()) {
                createTable(target, ddl, target.progressName(), table.createProgress(translator));
                createTable(target, ddl, target.lockName(), table.createLock(translator));
                seedLock(table);
            }
        } catch (SQLException | DataAccessException | TransactionException failure) {
            throw new MigrationException(MigrationCode.FAILED, "The migration history could not be prepared (" + target.location() + "); nothing was applied.", failure);
        }
    }

    private void seedLock(HistoryTable table) throws SQLException {
        try {
            inTransaction(_ -> {
                table.seedLock(jdbc);
                return true;
            });
        } catch (DuplicateKeyException present) {
            LOG.debug("The runner that came first made the row of the run lock.", present);
        }
    }

    private void createTable(MigrationTarget target, DdlSyntax ddl, String name, @Untainted String statement) throws SQLException {
        Work<Boolean> exists = connection -> new SchemaMetadata(connection, target.schema(), ddl).hasTable(name);
        if (!inTransaction(exists)) {
            create(statement, exists);
        }
    }

    /** A product that makes no schema by a statement: the administrator made it before the first start, or the run stops with nothing done. */
    private void requireSchema(MigrationTarget target, DdlSyntax ddl) throws SQLException {
        inTransaction(connection -> {
            try (Statement statement = connection.createStatement(); ResultSet found = statement.executeQuery(ddl.schemaExistsQuery(target.schema()))) {
                if (!found.next()) {
                    throw new MigrationException(MigrationCode.FAILED, "The schema '" + target.schema() + "' does not exist and this database makes no schema by a statement: "
                            + "an administrator has to create the schema (or dedicated account/schema as required by this database), then start again. Nothing was applied.");
                }
                return true;
            }
        });
    }

    /** Runs one DDL statement. A runner that started at the same moment may have made the object first, which fails this statement: then the object is there, and that is what was wanted. */
    private void create(@Untainted String ddl, Work<Boolean> exists) throws SQLException {
        try {
            inTransaction(connection -> {
                try (Statement statement = connection.createStatement()) {
                    return statement.execute(ddl);
                }
            });
        } catch (SQLException failure) {
            boolean alreadyExists;
            try {
                alreadyExists = inTransaction(exists);
            } catch (SQLException checkFailed) {
                failure.addSuppressed(checkFailed);
                throw failure;
            }
            if (!alreadyExists) {
                throw failure;
            }
            LOG.debug("The runner that came first made the object; this statement is not needed: {}", ddl, failure);
        }
    }

    private static MigrationException unreadable(MigrationTarget target, Exception failure) {
        return new MigrationException(MigrationCode.FAILED, "The migration history could not be read (" + target.location() + "); nothing was applied.", failure);
    }

    /**
     * After a commit that failed, a connection that the thread keeps (or a data source of one connection) may still hold the uncommitted statements: a read on it would see them,
     * and the next commit would take them with it. They are rolled back first. A fresh connection has none.
     */
    private void discardUncommitted(Throwable failure) {
        try {
            Connection connection = DataSourceUtils.getConnection(dataSource);
            try {
                if (!connection.getAutoCommit()) {
                    connection.rollback();
                }
            } finally {
                DataSourceUtils.releaseConnection(connection, dataSource);
            }
        } catch (SQLException | DataAccessException unreachable) {
            failure.addSuppressed(unreachable);
        }
    }

    // ------------------------------------------------------------------------------------------------------------ one run

    /** The history and the statement counts, read in one transaction. */
    private record State(MigrationHistory history, List<HistoryTable.Unfinished> unfinished) {
    }

    private final class Run {
        private final MigrationTarget target;
        private final List<MigrationScript> scripts;
        private final AttemptBody body;
        private final SqlTarget dialect;
        private final boolean stepwise;
        private final HistoryTable table;
        private final ScriptTranslator translator;

        Run(MigrationTarget target, List<MigrationScript> scripts, AttemptBody body, SqlTarget dialect, boolean stepwise) {
            this.target = target;
            this.scripts = scripts;
            this.body = body;
            this.dialect = dialect;
            this.stepwise = stepwise;
            this.table = new HistoryTable(target);
            this.translator = new ScriptTranslator(dialect);
        }

        List<MigrationScript> apply() {
            State state = read();
            state.history().requireApplicable(scripts, options.acceptedDigests());
            List<MigrationScript> pending = state.history().pending(scripts, options.acceptedDigests());
            requireSameStatements(pending, state.unfinished());
            // Every pending script is spelled before the first one runs: a script that cannot be spelled stops the run while nothing of it is applied.
            Map<Long, @Untainted String> texts = new HashMap<>();
            for (MigrationScript script : pending) {
                texts.put(script.version(), text(script));
            }
            List<MigrationScript> applied = new ArrayList<>();
            for (MigrationScript script : pending) {
                State now = read();
                now.history().requireApplicable(scripts, options.acceptedDigests());
                if (!now.history().applied(script, options.acceptedDigests())
                        && attempt(script, Objects.requireNonNull(texts.get(script.version())), now.history().nextAttemptOf(script.version()),
                                requireSameStatements(List.of(script), now.unfinished()).getOrDefault(script.version(), 0))) {
                    applied.add(script);
                }
            }
            return List.copyOf(applied);
        }

        private State read() {
            try {
                return inTransaction(_ -> new State(table.read(jdbc), stepwise ? table.unfinished(jdbc) : List.of()));
            } catch (SQLException | DataAccessException | TransactionException failure) {
                throw unreadable(target, failure);
            }
        }

        private @Untainted String text(MigrationScript script) {
            try {
                @Untainted String filled = ScriptTranslator.fill(script.sql(), options.placeholders(), dialect.ddl().dollarQuotes());
                if (options.spelling() == ScriptSpelling.AS_WRITTEN) {
                    ScriptTranslator.requireNoPlaceholders(filled, dialect.ddl().dollarQuotes());
                    return filled;
                }
                return translator.translate(filled);
            } catch (IllegalArgumentException failure) {
                throw new MigrationException(MigrationCode.FAILED, "Migration script " + script.file() + " (" + target.location() + ") could not be translated.",
                        script.version(), script.file(), null, null, failure);
            }
        }

        /** The finished statements of each of these scripts that has some; refused when such a script is no longer the file they were run from. */
        private Map<Long, Integer> requireSameStatements(List<MigrationScript> pending, List<HistoryTable.Unfinished> unfinished) {
            Map<Long, Integer> finished = new HashMap<>();
            for (MigrationScript script : pending) {
                for (HistoryTable.Unfinished part : unfinished) {
                    if (part.version() != script.version()) {
                        continue;
                    }
                    boolean same = script.digest().equals(part.digest()) || options.acceptedDigests().stream()
                            .anyMatch(earlier -> earlier.sameStatements() && earlier.accepts(script, part.digest()));
                    if (!same) {
                        throw new MigrationException(MigrationCode.PARTIAL_CHANGED, "The script of version " + script.version() + " (" + target.location()
                                + ") stopped part way: " + part.statements() + " of its statements are done, and " + script.file()
                                + " is not the file they came from. The statements after them have not run. Start the version of " + options.productName()
                                + " that began this script once more so that it finishes, then upgrade. Nothing was applied.",
                                script.version(), script.file(), part.digest(), script.digest(), null);
                    }
                    finished.put(script.version(), part.statements());
                }
            }
            return finished;
        }

        /** One attempt in its own transaction; false when another runner applied the number first. */
        private boolean attempt(MigrationScript script, @Untainted String sql, int number, int finished) {
            Instant appliedAt = options.timePrecision().now(clock);
            AttemptTransaction transaction;
            try {
                transaction = AttemptTransaction.begin(transactionManager, dataSource, "migration V" + script.version());
            } catch (DataAccessException | TransactionException failure) {
                throw new MigrationException(MigrationCode.FAILED, "No transaction could be begun for " + script.file() + " (" + target.location()
                        + "); it was not applied.", script.version(), script.file(), null, null, failure);
            }
            if (!claim(transaction, script, number, appliedAt)) {
                return false;
            }
            try {
                ScriptStatements statements = stepwise
                        ? StepwiseAttempt.resume(transaction, jdbc, table, script, number, sql, options.spelling(), dialect, finished)
                        : whole(transaction, script, sql);
                body.run(new Attempt(script, number, appliedAt, dialect), statements);
                if (table.publish(jdbc, script, number) != 1) {
                    throw new DataIntegrityViolationException("The migration's claimed attempt was not available for publication");
                }
            } catch (DataAccessException | TransactionException failure) {
                transaction.rollbackAfter(failure);
                throw failed(script, number, failure);
            } catch (Throwable failure) {
                transaction.rollbackAfter(failure);
                throw failure;
            }
            commit(transaction, script, number);
            LOG.info("applied V{} {} (attempt {})", script.version(), script.file(), number);
            return true;
        }

        private boolean claim(AttemptTransaction transaction, MigrationScript script, int number, Instant appliedAt) {
            try {
                table.claim(jdbc, script, number, stamp(appliedAt));
                return true;
            } catch (DuplicateKeyException taken) {
                transaction.rollbackAfter(taken);
                confirmAppliedByAnother(script, taken);
                return false;
            } catch (DataAccessException failure) {
                transaction.rollbackAfter(failure);
                throw new MigrationException(MigrationCode.FAILED, "The attempt of " + script.file() + " could not be claimed (" + target.location()
                        + "); it was not applied.", script.version(), script.file(), null, null, failure);
            } catch (Throwable failure) {
                transaction.rollbackAfter(failure);
                throw failure;
            }
        }

        private LocalDateTime stamp(Instant appliedAt) {
            return options.timePrecision().toTimestamp(appliedAt);
        }

        private ScriptStatements whole(AttemptTransaction transaction, MigrationScript script, @Untainted String sql) {
            return new ScriptStatements() {
                @Override
                public @Untainted String sql() {
                    return sql;
                }

                @Override
                public void run(@Untainted String part) {
                    if (options.spelling() == ScriptSpelling.AS_WRITTEN) {
                        TableChanges.populate(transaction.connection(), script.file(), part, dialect.ddl().dollarQuotes());
                    } else {
                        TableChanges.runText(transaction.connection(), jdbc, script.file(), part, translator, dialect);
                    }
                }

                @Override
                public void unit(Runnable statement) {
                    statement.run();
                }
            };
        }

        /**
         * The claim got a duplicate key: another runner made this attempt. The history is read once more: when the script is applied the other runner did the work; any other state
         * is the other runner's failure, which stops this run (the next start makes the next attempt).
         */
        private void confirmAppliedByAnother(MigrationScript script, DuplicateKeyException taken) {
            MigrationHistory winner;
            try {
                winner = read().history();
            } catch (MigrationException failure) {
                failure.addSuppressed(taken);
                throw failure;
            }
            if (!winner.applied(script, options.acceptedDigests())) {
                throw new MigrationException(MigrationCode.FAILED,
                        "The migration " + script.file() + " (" + target.location() + ") was taken by another runner and it did not succeed there.",
                        script.version(), script.file(), null, null, taken);
            }
            LOG.debug("Another runner has applied the migration {} ({}).", script.file(), target.location(), taken);
        }

        /** Records the failed attempt in a transaction of its own; the failure that stops the run. */
        private MigrationException failed(MigrationScript script, int number, RuntimeException failure) {
            discardUncommitted(failure);
            try {
                inTransaction(_ -> {
                    // The row is there already when the database committed the claim with a finished statement, and another runner may have applied the script since.
                    if (!table.read(jdbc).applied(script, options.acceptedDigests())) {
                        table.claim(jdbc, script, number, stamp(options.timePrecision().now(clock)));
                    }
                    return true;
                });
            } catch (DuplicateKeyException present) {
                LOG.warn("The migration {} failed here and its attempt is in the history already (committed with a finished statement of the script, or taken by another runner); no row is added.",
                        script.file(), failure);
            } catch (SQLException | RuntimeException unrecorded) {
                failure.addSuppressed(unrecorded);
            }
            return new MigrationException(MigrationCode.FAILED, "The migration " + script.file() + " did not apply (" + target.location() + ").",
                    script.version(), script.file(), null, null, failure);
        }

        private void commit(AttemptTransaction transaction, MigrationScript script, int number) {
            try {
                transaction.commit();
            } catch (UnexpectedRollbackException rolledBack) {
                throw failed(script, number, rolledBack);
            } catch (RuntimeException uncertain) {
                // A lost answer may hide a commit: only a success that a new transaction reads counts, and no row is added or changed.
                discardUncommitted(uncertain);
                boolean confirmed = false;
                try {
                    confirmed = read().history().attemptsOf(script.version()).stream()
                            .anyMatch(row -> row.attempt() == number && row.outcome() == Outcome.SUCCEEDED && row.digest().equals(script.digest()));
                } catch (RuntimeException unread) {
                    uncertain.addSuppressed(unread);
                }
                if (!confirmed) {
                    throw new MigrationException(MigrationCode.COMMIT_OUTCOME_UNKNOWN, "It is not known whether the migration " + script.file() + " (" + target.location()
                            + ") was committed.", script.version(), script.file(), null, null, uncertain);
                }
                LOG.warn("The answer to the commit of the migration {} was lost; the history shows that it was committed.", script.file(), uncertain);
            }
        }
    }
}
