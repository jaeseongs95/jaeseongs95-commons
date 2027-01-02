// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import lombok.extern.slf4j.Slf4j;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypeOverrides;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * A migration runner: the scripts of a jar ({@code V<number>__<description>.sql}) applied in number order, once each, with plain JDBC and Spring's script reader
 * ({@link ResourceDatabasePopulator}, which splits a script at its semicolons and knows quoted text and comments). Unlike a tool that keeps a list of the databases it knows
 * and a part for each, this class holds no DBMS name. The target's column types and DDL ({@link SqlTarget#columnTypes}, {@link SqlTarget#ddl}), optionally layered with
 * {@link ColumnTypeOverrides}, spell what it writes ({@link ScriptTranslator}): a history table of ANSI types, the schema, and the scripts. A product that makes no schema by a statement has to have it already; the run is refused
 * before it has any effect otherwise. A product's runners are adapters of
 * this class: they open the connection and turn a {@link MigrationException} into their own failure; the format and the rules are here, once.
 *
 * <p>The history table (a {@link MigrationTarget}) has a row per attempt: {@code (version, attempt)} is its key, with the script's file, the SHA-256 of the file, when the attempt
 * was made (a UTC {@code TIMESTAMP} from the injected clock) and whether it {@link Outcome#SUCCEEDED} or {@link Outcome#FAILED}. An attempt is one transaction. Its first statement
 * inserts its row as {@code FAILED}, which claims the number; its last statement turns that row, and no other, to {@code SUCCEEDED}. A row is never deleted, and no row but the
 * attempt's own is changed. A script that failed leaves its {@code FAILED} row, and the next run makes attempt + 1.
 *
 * <p>The scripts are numbered 1, 2, 3 ... one after the other ({@link MigrationCode#GAP} otherwise). A script that was applied is never read again, and a changed file is refused:
 * the run stops with {@link MigrationCode#CHANGED} before it applies anything and adds no row, because the database was made by other text than the jar holds (a changed file is no
 * attempt). {@link MigrationCode#MISSING} (an applied number the jar has no script for) and {@link MigrationCode#OUT_OF_ORDER} (a script not applied below the highest applied one)
 * stop the run the same way.
 *
 * <p>Two runners at once do not apply a script twice, and neither waits by a clock: both insert the claim {@code (version, attempt)}, so the second one waits in the database for the
 * first one's transaction. When that transaction commits the claim, the second one gets a duplicate key and reads the history once more: when the number is {@code SUCCEEDED} with the
 * digest it has, the other runner did the work, and it goes on; otherwise the other one failed, and it stops with {@link MigrationCode#FAILED} (the next start tries again). When the
 * first one rolls its claim back (its script failed and nothing of it was committed), the second one's claim goes through and it applies the script itself, as the next start would.
 * A database whose DDL is not transactional ({@link DdlSyntax#ddlCommitsImmediately}:
 * each DDL statement commits what came before it, the claim included) so never shows a half-applied script as {@code SUCCEEDED}: what it has committed of it says
 * {@code FAILED} until the whole script has run.
 *
 * <p>On such a database an attempt cannot be one transaction, so its statements are units of their own: after each one the number of finished statements is committed to a second
 * table of the runner ({@link MigrationTarget#progressName()}, made like the history table), with the digest of the script. The next attempt of a script with the same digest goes on
 * after the last finished statement; a changed script stops the run ({@link MigrationCode#PARTIAL_CHANGED}). A statement that changes data is committed together with its count, so it
 * runs once. A DDL statement commits by itself before its count is written: a process that dies between the two repeats that one statement. A part that an adapter runs itself
 * without {@link ScriptRun} has to give the same result when it runs again.
 */
@Slf4j
public final class HistoryMigrator {
    /** The precision of {@code applied_at}. */
    private static final Timestamps MILLIS = new Timestamps(ChronoUnit.MILLIS);

    /** What a history row says. The column holds the constant's name; the runner is its only writer. */
    enum Outcome { SUCCEEDED, FAILED }

    /** The final commit was sent but its durable outcome could not be established. */
    public static final class CommitOutcomeUnknown extends SQLException {
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Wraps the {@link SQLException} raised when {@link Connection#commit()} failed after sending the commit.
         *
         * @param cause the underlying commit failure
         */
        public CommitOutcomeUnknown(SQLException cause) {
            super("The migration commit outcome is unknown; inspect its history before retrying.", cause.getSQLState(), cause.getErrorCode(), cause);
        }
    }

    /**
     * One exact statement to execute with the attempt timestamp as its sole JDBC parameter.
     *
     * @param originalStatement exact SQL text as written in the translated script
     * @param parameterizedStatement SQL statement containing one {@code ?} placeholder for the attempt timestamp
     */
    public record TimestampBinding(String originalStatement, @Untainted String parameterizedStatement) {}

    /** Supplies statements that receive the attempt timestamp as a bound parameter for a given script. */
    @FunctionalInterface
    public interface TimestampBindings {
        /**
         * The statements of the script that take the attempt's time, in the order they stand in it; empty for a script that runs as written.
         *
         * @param script the pending migration script
         * @return ordered list of timestamp bindings for {@code script}
         */
        List<TimestampBinding> forScript(MigrationScript script);
    }

    /**
     * Read-only history supplied to a product adapter before pending scripts are claimed.
     *
     * @param version the script version number
     * @param script the script file name
     * @param digest the recorded SHA-256 hex digest
     * @param succeeded whether this attempt succeeded
     */
    public record AttemptView(long version, String script, String digest, boolean succeeded) { }

    /** Pre-claim guard allowing an adapter to inspect pending scripts and history before any attempt is claimed. */
    @FunctionalInterface
    public interface PendingGuard {
        /**
         * Validates pending scripts against recorded history before claiming any script; throw to abort the run with nothing applied.
         *
         * @param product the connected database product
         * @param pending the ordered pending scripts to apply
         * @param history read-only snapshot of recorded attempts
         */
        void check(DatabaseProduct product, List<MigrationScript> pending, List<AttemptView> history);
    }

    /** Pre-claim guard allowing an adapter to inspect pending scripts and history against a {@link SqlTarget} before any attempt is claimed. */
    @FunctionalInterface
    public interface TargetPendingGuard {
        /**
         * Validates pending scripts against recorded history before claiming any script; throw to abort the run with nothing applied.
         *
         * @param target the effective target database syntax (including any configured {@link ColumnTypeOverrides})
         * @param pending the ordered pending scripts to apply
         * @param history read-only snapshot of recorded attempts
         */
        void check(SqlTarget target, List<MigrationScript> pending, List<AttemptView> history);
    }

    /**
     * The statements of one attempt. Where an attempt is one transaction they simply run; where DDL commits at once each statement or unit is counted, and those an earlier attempt
     * finished are passed over.
     */
    public interface ScriptRun {
        /**
         * Runs the statements of a part of the script.
         *
         * @param sql fixed translated SQL statements
         */
        void statements(@Untainted String sql);

        /**
         * Runs one statement of the adapter's own, which counts as one statement of the script.
         *
         * @param statement the action executing one statement
         */
        void unit(Runnable statement);
    }

    /** A targeted adapter may execute a pending script on this attempt; false retains normal execution. */
    @FunctionalInterface
    public interface ScriptExecutor {
        /**
         * Optionally executes a pending script on behalf of the runner.
         *
         * @param connection the open migration connection
         * @param script the pending script being applied
         * @param sql the dialect-translated SQL text
         * @param run the transactional or stepwise statement runner
         * @return {@code true} if the adapter executed the script, {@code false} to use normal execution
         */
        boolean execute(Connection connection, MigrationScript script, @Untainted String sql, ScriptRun run);
    }

    /** A targeted adapter may verify a duplicate claim in the fresh history-read transaction. */
    @FunctionalInterface
    public interface ClaimCheck {
        /**
         * Optionally verifies whether another runner's claim represents a confirmed completion.
         *
         * @param connection the open migration connection in the fresh read transaction
         * @param script the script whose claim collided
         * @param claimedSucceeded whether the collided attempt itself recorded {@code SUCCEEDED}
         * @param history read-only snapshot of the freshly read history
         * @return {@code Optional.of(true)} if confirmed applied, {@code Optional.of(false)} to fail, or empty for default verification
         */
        Optional<Boolean> verify(Connection connection, MigrationScript script, boolean claimedSucceeded, List<AttemptView> history);

        /**
         * Whether this check also owns failures while reading this script's duplicate-claim history.
         *
         * @param script the script whose claim collided
         * @return {@code true} if read failures should preserve the duplicate claim as suppressed and roll back
         */
        default boolean handlesReadFailure(MigrationScript script) {
            Objects.requireNonNull(script, "script");
            return false;
        }
    }

    private record HistoryRow(long version, int attempt, String script, String digest, Outcome outcome) {
        /**
         * One history row as the database holds it. The outcome column is a text, so a name that is none of {@link Outcome} means the history cannot be read: the
         * run stops with {@link MigrationCode#FAILED} before it applies anything.
         */
        static HistoryRow read(MigrationTarget target, long version, int attempt, String script, String digest, String outcome) {
            for (Outcome known : Outcome.values()) {
                if (known.name().equals(outcome)) {
                    return new HistoryRow(version, attempt, script, digest, known);
                }
            }
            throw new MigrationException(MigrationCode.FAILED, "The history (" + target.location() + ") cannot be read: version " + version + ", attempt " + attempt
                    + " has the outcome '" + outcome + "', which is none of " + Arrays.toString(Outcome.values()) + "; nothing was applied.");
        }
    }

    private final Clock clock;
    private final String productName;
    private final ColumnTypeOverrides overrides;

    /**
     * Creates a migration runner with no column type overrides.
     *
     * @param clock the application's one Clock, which stamps the history rows
     * @param productName the product's name as a message to its administrator writes it
     * @throws NullPointerException if {@code clock} or {@code productName} is {@code null}
     */
    public HistoryMigrator(Clock clock, String productName) {
        this(clock, productName, ColumnTypeOverrides.EMPTY);
    }

    /**
     * Creates a migration runner.
     *
     * @param clock the application's one Clock, which stamps the history rows
     * @param productName the product's name as a message to its administrator writes it
     * @param overrides optional column type overrides layered onto the target's {@link SqlTarget#columnTypes()}
     * @throws NullPointerException if {@code clock}, {@code productName}, or {@code overrides} is {@code null}
     */
    public HistoryMigrator(Clock clock, String productName, ColumnTypeOverrides overrides) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.productName = Objects.requireNonNull(productName, "productName");
        this.overrides = Objects.requireNonNull(overrides, "overrides");
    }

    /**
     * Applies the pending ones of these scripts (the jar's, or the ones a test gives); the number applied by this call. The connection is the caller's own, of the account that may
     * create tables; its auto-commit is turned off here, and it is left open for the caller to close.
     *
     * @param connection the open JDBC connection of the schema owner
     * @param target the history table target
     * @param scripts the complete ordered or unordered list of scripts to verify and apply
     * @return the number of scripts applied by this call
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     * @throws SQLException the database answered with a failure the runner has no code for
     */
    public int run(Connection connection, MigrationTarget target, List<MigrationScript> scripts) throws SQLException {
        return run(connection, target, scripts, _ -> List.of());
    }

    /**
     * Applies pending scripts, allowing the adapter to bind the attempt timestamp to statements of a pending script.
     *
     * @param connection the open JDBC connection of the schema owner
     * @param target the history table target
     * @param scripts the scripts to verify and apply
     * @param timestampBindings provider of timestamp-bound statements per script
     * @return the number of scripts applied by this call
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     * @throws SQLException the database answered with a failure the runner has no code for
     */
    public int run(Connection connection, MigrationTarget target, List<MigrationScript> scripts,
            TimestampBindings timestampBindings) throws SQLException {
        return run(connection, target, scripts, timestampBindings, (_, _, _) -> { });
    }

    /**
     * Allows an adapter to refuse a pending script before claiming it, without altering generic migration behavior.
     *
     * @param connection the open JDBC connection of the schema owner
     * @param target the history table target
     * @param scripts the scripts to verify and apply
     * @param timestampBindings provider of timestamp-bound statements per script
     * @param guard pre-claim guard inspecting pending scripts and history
     * @return the number of scripts applied by this call
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     * @throws SQLException the database answered with a failure the runner has no code for
     */
    public int run(Connection connection, MigrationTarget target, List<MigrationScript> scripts,
            TimestampBindings timestampBindings, PendingGuard guard) throws SQLException {
        return run(connection, target, scripts, timestampBindings, guard, (_, _, _, _) -> false);
    }

    /**
     * Applies pending scripts with an optional adapter-supplied {@link ScriptExecutor}.
     *
     * @param connection the open JDBC connection of the schema owner
     * @param target the history table target
     * @param scripts the scripts to verify and apply
     * @param timestampBindings provider of timestamp-bound statements per script
     * @param guard pre-claim guard inspecting pending scripts and history
     * @param executor optional custom executor for targeted scripts
     * @return the number of scripts applied by this call
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     * @throws SQLException the database answered with a failure the runner has no code for
     */
    public int run(Connection connection, MigrationTarget target, List<MigrationScript> scripts,
            TimestampBindings timestampBindings, PendingGuard guard, ScriptExecutor executor) throws SQLException {
        return run(connection, target, scripts, timestampBindings, guard, executor, (_, _, _, _) -> Optional.empty());
    }

    /**
     * Applies pending scripts with full adapter hooks for timestamp bindings, pre-claim guarding, script execution, and duplicate-claim verification.
     *
     * @param connection the open JDBC connection of the schema owner
     * @param target the history table target
     * @param scripts the scripts to verify and apply
     * @param timestampBindings provider of timestamp-bound statements per script
     * @param guard pre-claim guard inspecting pending scripts and history
     * @param executor optional custom executor for targeted scripts
     * @param claimCheck optional verifier when another runner claimed the same attempt
     * @return the number of scripts applied by this call
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     * @throws SQLException the database answered with a failure the runner has no code for
     */
    public int run(Connection connection, MigrationTarget target, List<MigrationScript> scripts,
            TimestampBindings timestampBindings, PendingGuard guard, ScriptExecutor executor, ClaimCheck claimCheck) throws SQLException {
        connection.setAutoCommit(false);
        DatabaseProduct product = DatabaseProduct.ofProductName(connection.getMetaData().getDatabaseProductName());
        SqlTarget effectiveTarget = overrides.applyTo(product);
        return runWithTarget(connection, effectiveTarget, target, scripts, timestampBindings,
                (_, pending, history) -> guard.check(product, pending, history), executor, claimCheck);
    }

    /**
     * Applies pending scripts against an explicit {@link SqlTarget}, bypassing {@link DatabaseProduct#ofProductName(String)} so custom database targets work end to end.
     *
     * @param connection the open JDBC connection of the schema owner
     * @param sqlTarget the explicit target database syntax bundle
     * @param target the history table target
     * @param scripts the scripts to verify and apply
     * @return the number of scripts applied by this call
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     * @throws SQLException the database answered with a failure the runner has no code for
     * @throws NullPointerException if {@code sqlTarget} is {@code null}
     */
    public int run(Connection connection, SqlTarget sqlTarget, MigrationTarget target, List<MigrationScript> scripts) throws SQLException {
        return run(connection, sqlTarget, target, scripts, _ -> List.of());
    }

    /**
     * Applies pending scripts against an explicit {@link SqlTarget} with timestamp-bound statements.
     *
     * @param connection the open JDBC connection of the schema owner
     * @param sqlTarget the explicit target database syntax bundle
     * @param target the history table target
     * @param scripts the scripts to verify and apply
     * @param timestampBindings provider of timestamp-bound statements per script
     * @return the number of scripts applied by this call
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     * @throws SQLException the database answered with a failure the runner has no code for
     * @throws NullPointerException if {@code sqlTarget} is {@code null}
     */
    public int run(Connection connection, SqlTarget sqlTarget, MigrationTarget target, List<MigrationScript> scripts,
            TimestampBindings timestampBindings) throws SQLException {
        return run(connection, sqlTarget, target, scripts, timestampBindings, (_, _, _) -> { });
    }

    /**
     * Applies pending scripts against an explicit {@link SqlTarget} with a pre-claim {@link TargetPendingGuard}.
     *
     * @param connection the open JDBC connection of the schema owner
     * @param sqlTarget the explicit target database syntax bundle
     * @param target the history table target
     * @param scripts the scripts to verify and apply
     * @param timestampBindings provider of timestamp-bound statements per script
     * @param guard pre-claim guard inspecting pending scripts and history against the effective {@link SqlTarget}
     * @return the number of scripts applied by this call
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     * @throws SQLException the database answered with a failure the runner has no code for
     * @throws NullPointerException if {@code sqlTarget} is {@code null}
     */
    public int run(Connection connection, SqlTarget sqlTarget, MigrationTarget target, List<MigrationScript> scripts,
            TimestampBindings timestampBindings, TargetPendingGuard guard) throws SQLException {
        return run(connection, sqlTarget, target, scripts, timestampBindings, guard, (_, _, _, _) -> false);
    }

    /**
     * Applies pending scripts against an explicit {@link SqlTarget} with an optional {@link ScriptExecutor}.
     *
     * @param connection the open JDBC connection of the schema owner
     * @param sqlTarget the explicit target database syntax bundle
     * @param target the history table target
     * @param scripts the scripts to verify and apply
     * @param timestampBindings provider of timestamp-bound statements per script
     * @param guard pre-claim guard inspecting pending scripts and history against the effective {@link SqlTarget}
     * @param executor optional custom executor for targeted scripts
     * @return the number of scripts applied by this call
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     * @throws SQLException the database answered with a failure the runner has no code for
     * @throws NullPointerException if {@code sqlTarget} is {@code null}
     */
    public int run(Connection connection, SqlTarget sqlTarget, MigrationTarget target, List<MigrationScript> scripts,
            TimestampBindings timestampBindings, TargetPendingGuard guard, ScriptExecutor executor) throws SQLException {
        return run(connection, sqlTarget, target, scripts, timestampBindings, guard, executor, (_, _, _, _) -> Optional.empty());
    }

    /**
     * Applies pending scripts against an explicit {@link SqlTarget} with full adapter hooks, bypassing {@link DatabaseProduct#ofProductName(String)}.
     *
     * @param connection the open JDBC connection of the schema owner
     * @param sqlTarget the explicit target database syntax bundle
     * @param target the history table target
     * @param scripts the scripts to verify and apply
     * @param timestampBindings provider of timestamp-bound statements per script
     * @param guard pre-claim guard inspecting pending scripts and history against the effective {@link SqlTarget}
     * @param executor optional custom executor for targeted scripts
     * @param claimCheck optional verifier when another runner claimed the same attempt
     * @return the number of scripts applied by this call
     * @throws MigrationException the run stopped for a reason of {@link MigrationCode}
     * @throws SQLException the database answered with a failure the runner has no code for
     * @throws NullPointerException if {@code sqlTarget} is {@code null}
     */
    public int run(Connection connection, SqlTarget sqlTarget, MigrationTarget target, List<MigrationScript> scripts,
            TimestampBindings timestampBindings, TargetPendingGuard guard, ScriptExecutor executor, ClaimCheck claimCheck) throws SQLException {
        Objects.requireNonNull(sqlTarget, "sqlTarget");
        connection.setAutoCommit(false);
        SqlTarget effectiveTarget = overrides.applyTo(sqlTarget);
        return runWithTarget(connection, effectiveTarget, target, scripts, timestampBindings, guard, executor, claimCheck);
    }

    private int runWithTarget(Connection connection, SqlTarget sqlTarget, MigrationTarget target, List<MigrationScript> scripts,
            TimestampBindings timestampBindings, TargetPendingGuard guard, ScriptExecutor executor, ClaimCheck claimCheck) throws SQLException {
        ScriptTranslator translator = new ScriptTranslator(sqlTarget);
        JdbcClient history = JdbcClient.create(new SingleConnectionDataSource(connection, true));
        ensureHistory(connection, target, sqlTarget.ddl(), translator);
        boolean stepwise = sqlTarget.ddl().ddlCommitsImmediately();
        List<HistoryRow> rows;
        List<Unfinished> unfinished;
        try {
            rows = readHistory(history, target);
            unfinished = stepwise ? readUnfinished(history, target) : List.of();
        } catch (DataAccessException failure) {
            rollback(connection, failure);
            throw new MigrationException(MigrationCode.FAILED, "The migration history could not be read (" + target.location() + "); nothing was applied.", failure);
        } catch (RuntimeException | Error failure) {
            rollback(connection, failure);
            throw failure;
        }
        connection.commit();
        List<MigrationScript> pending = pending(scripts, rows, target);
        Map<Long, Integer> finished = finishedStatements(pending, unfinished, target, productName);
        guard.check(sqlTarget, pending, rows.stream().map(row -> new AttemptView(row.version(), row.script(), row.digest(), row.outcome() == Outcome.SUCCEEDED)).toList());
        // Every pending script is spelled before the first one runs: a script that cannot be spelled stops the run while nothing of it is applied.
        List<@Untainted String> texts = new ArrayList<>(pending.size());
        for (MigrationScript script : pending) {
            try {
                texts.add(script.text(translator));
            } catch (IllegalArgumentException failure) {
                throw new MigrationException(MigrationCode.FAILED, "Migration script " + script.file() + " could not be translated.", failure);
            }
        }
        int applied = 0;
        for (int next = 0; next < pending.size(); next++) {
            MigrationScript script = pending.get(next);
            if (apply(connection, history, target, script, nextAttempt(rows, script.version()),
                    texts.get(next), translator, sqlTarget, finished.getOrDefault(script.version(), 0), timestampBindings, executor, claimCheck)) {
                applied++;
            }
        }
        return applied;
    }

    // ------------------------------------------------------------------------------------------------------------ history

    /** Makes the schema and the history table when they are not there. */
    private static void ensureHistory(Connection connection, MigrationTarget target, DdlSyntax ddl, ScriptTranslator translator) throws SQLException {
        SchemaMetadata schema = new SchemaMetadata(connection, target.schema(), ddl);
        Optional<@Untainted String> createSchema = ddl.createSchema(target.schema());
        if (createSchema.isEmpty()) {
            requireSchema(connection, target, ddl);
        } else if (!schema.exists()) {
            for (@Untainted String statement : createSchema.stream().toList()) {
                create(connection, statement, schema::exists);
            }
        }
        if (!schema.hasTable(target.table())) {
            create(connection, translator.translate(historyTable(target)), () -> schema.hasTable(target.table()));
        }
        if (ddl.ddlCommitsImmediately() && !schema.hasTable(target.progressName())) {
            create(connection, translator.translate(progressTable(target)), () -> schema.hasTable(target.progressName()));
        }
    }

    /** A product that makes no schema by a statement: the administrator made it before the first start, or the run stops with nothing done. */
    private static void requireSchema(Connection connection, MigrationTarget target, DdlSyntax ddl) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet found = statement.executeQuery(ddl.schemaExistsQuery(target.schema()))) {
            if (!found.next()) {
                throw new MigrationException(MigrationCode.FAILED, "The schema '" + target.schema() + "' does not exist and this database makes no schema by a statement: "
                        + "an administrator has to create the schema (or dedicated account/schema as required by this database), then start again. Nothing was applied.");
            }
        } catch (SQLException | RuntimeException | Error failure) {
            rollback(connection, failure);
            throw failure;
        }
        connection.commit();
    }

    private static @Untainted String historyTable(MigrationTarget target) {
        return "CREATE TABLE " + target.qualified() + " (version BIGINT NOT NULL, attempt INTEGER NOT NULL, script VARCHAR(255) NOT NULL, digest CHAR(64) NOT NULL, "
                + "applied_at TIMESTAMP NOT NULL, outcome VARCHAR(10) NOT NULL, PRIMARY KEY (version, attempt))";
    }

    private static @Untainted String progressTable(MigrationTarget target) {
        return "CREATE TABLE " + target.progressQualified() + " (version BIGINT NOT NULL, attempt INTEGER NOT NULL, digest CHAR(64) NOT NULL, done_statements INTEGER NOT NULL, "
                + "PRIMARY KEY (version))";
    }

    /** A script of which some statements are committed, applied or not. */
    private record Unfinished(long version, String digest, int statements) { }

    private static List<Unfinished> readUnfinished(JdbcClient history, MigrationTarget target) {
        return history.sql(target.unfinishedSql())
                .query((resultSet, _) -> new Unfinished(resultSet.getLong("version"), resultSet.getString("digest"), resultSet.getInt("done_statements")))
                .list();
    }

    /** The finished statements of each pending script that has some; refused when such a script is no longer the file they were run from. */
    private static Map<Long, Integer> finishedStatements(List<MigrationScript> pending, List<Unfinished> unfinished, MigrationTarget target, String productName) {
        Map<Long, Integer> finished = new HashMap<>();
        for (MigrationScript script : pending) {
            for (Unfinished part : unfinished) {
                if (part.version() != script.version()) {
                    continue;
                }
                if (!script.digest().equals(part.digest().strip())) {
                    throw new MigrationException(MigrationCode.PARTIAL_CHANGED, "The script of version " + script.version() + " (" + target.location() + ") stopped part way: "
                            + part.statements() + " of its statements are done, and " + script.file() + " is not the file they came from. The statements after them have not run. "
                            + "Start the version of " + productName + " that began this script once more so that it finishes, then upgrade. Nothing was applied.");
                }
                finished.put(script.version(), part.statements());
            }
        }
        return finished;
    }

    /** Runs one DDL statement. A runner that started at the same moment may have made the object first, which fails this statement: then the object is there, and that is what was wanted. */
    private static void create(Connection connection, @Untainted String ddl, ExistsCheck exists) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(ddl);
            connection.commit();
        } catch (SQLException failure) {
            rollback(connection, failure);
            boolean alreadyExists;
            try {
                alreadyExists = exists.test();
            } catch (SQLException checkFailed) {
                failure.addSuppressed(checkFailed);
                throw failure;
            }
            if (!alreadyExists) {
                throw failure;
            }
            LOG.debug("The runner that came first made the object; this statement is not needed: {}", ddl, failure);
        } catch (RuntimeException | Error failure) {
            rollback(connection, failure);
            throw failure;
        }
    }

    @FunctionalInterface
    private interface ExistsCheck {
        boolean test() throws SQLException;
    }

    private static List<HistoryRow> readHistory(JdbcClient history, MigrationTarget target) {
        return history.sql(target.readHistorySql())
                .query((resultSet, _) -> HistoryRow.read(target, resultSet.getLong("version"), resultSet.getInt("attempt"), resultSet.getString("script"),
                        resultSet.getString("digest"), resultSet.getString("outcome")))
                .list();
    }

    /** The attempt a script makes next: one more than its highest row in the history. */
    private static int nextAttempt(List<HistoryRow> history, long version) {
        return history.stream().filter(row -> row.version() == version).mapToInt(HistoryRow::attempt).max().orElse(0) + 1;
    }

    /**
     * The scripts still to apply, in number order, after the numbers and the history were checked against the jar: the scripts are numbered 1, 2, 3 ... without a gap, every script
     * that was applied has to be in the jar with the digest it had, and no script of the jar that is not applied lies below the highest one applied (a number added behind the
     * database's back). A {@code FAILED} row is no applied script: its file may have been fixed since.
     */
    private static List<MigrationScript> pending(List<MigrationScript> given, List<HistoryRow> history, MigrationTarget target) {
        List<MigrationScript> scripts = given.stream().sorted(Comparator.comparingLong(MigrationScript::version)).toList();
        long expected = 1;
        for (MigrationScript script : scripts) {
            if (script.version() != expected) {
                throw new MigrationException(MigrationCode.GAP, "The scripts (" + target.location() + ") are not numbered one after the other: the number " + expected
                        + " is expected next and " + script.file() + " has " + script.version() + ".");
            }
            expected++;
        }
        Map<Long, MigrationScript> byVersion = scripts.stream().collect(Collectors.toMap(MigrationScript::version, script -> script));
        long highest = 0;
        Set<Long> done = history.stream().filter(row -> row.outcome() == Outcome.SUCCEEDED).map(HistoryRow::version).collect(Collectors.toSet());
        for (HistoryRow row : history) {
            if (row.outcome() != Outcome.SUCCEEDED) {
                continue;
            }
            MigrationScript script = byVersion.get(row.version());
            if (script == null) {
                throw new MigrationException(MigrationCode.MISSING, "The database has applied " + row.script() + " (" + target.location() + "), which this version has no script for.");
            }
            if (!script.digest().equals(row.digest().strip())) {
                throw new MigrationException(MigrationCode.CHANGED,
                        "The script " + script.file() + " (" + target.location() + ") is not the one that was applied: its digest differs from the history.");
            }
            highest = Math.max(highest, row.version());
        }
        List<MigrationScript> pending = scripts.stream().filter(script -> !done.contains(script.version())).toList();
        for (MigrationScript script : pending) {
            if (script.version() < highest) {
                throw new MigrationException(MigrationCode.OUT_OF_ORDER,
                        "The script " + script.file() + " (" + target.location() + ") has a number below the highest one applied, " + highest + ".");
            }
        }
        return pending;
    }

    // ------------------------------------------------------------------------------------------------------------ one script

    /**
     * Applies one script in its own transaction; false when another runner applied the number first. The attempt is claimed first, as FAILED, and turned to SUCCEEDED by the last
     * statement of the transaction. Where DDL commits at once the statements are committed one by one and {@code finished} of them, done by an earlier attempt, are passed over.
     */
    private boolean apply(Connection connection, JdbcClient history, MigrationTarget target, MigrationScript script, int attempt,
            @Untainted String sql, ScriptTranslator translator, SqlTarget sqlTarget, int finished, TimestampBindings timestampBindings, ScriptExecutor executor,
            ClaimCheck claimCheck) throws SQLException {
        List<TimestampBinding> bindings = timestampBindings.forScript(script);
        int[] starts = statementStarts(sql, bindings, script, target);
        LocalDateTime appliedAt = MILLIS.toTimestamp(clock.instant());
        try {
            claim(history, target, script, attempt, appliedAt);
        } catch (DuplicateKeyException taken) {
            try {
                connection.rollback();
            } catch (SQLException rollback) {
                rollback.addSuppressed(taken);
                throw rollback;
            }
            confirmAppliedByAnother(connection, history, target, script, attempt, taken, claimCheck);
            return false; // nothing is applied here: the other runner did the work
        } catch (DataAccessException failure) {
            rollback(connection, failure);
            throw new MigrationException(MigrationCode.FAILED, "The attempt of " + script.file() + " could not be claimed (" + target.location() + "); it was not applied.", failure);
        } catch (RuntimeException | Error failure) {
            rollback(connection, failure);
            throw failure;
        }
        try {
            ScriptRun run = sqlTarget.ddl().ddlCommitsImmediately()
                    ? resume(connection, history, target, script, attempt, finished, translator, sqlTarget)
                    : new WholeScript(connection, history, script.file(), translator, sqlTarget);
            // When the adapter's executor answers true, it has executed the exact script on this attempt; otherwise the migrator does.
            boolean executedByAdapter = executor.execute(connection, script, sql, run);
            if (!executedByAdapter) {
                int done = 0;
                for (int i = 0; i < starts.length; i++) {
                    TimestampBinding binding = bindings.get(i);
                    run.statements(sql.substring(done, starts[i]));
                    run.unit(() -> history.sql(binding.parameterizedStatement()).param(appliedAt).update());
                    done = starts[i] + binding.originalStatement().length();
                }
                run.statements(sql.substring(done));
            }
            int published = history.sql(target.publishSql())
                    .params(Outcome.SUCCEEDED.name(), script.version(), attempt, script.file(), script.digest(), Outcome.FAILED.name()).update();
            if (published != 1) {
                throw new DataIntegrityViolationException("The migration's claimed attempt was not available for publication");
            }
        } catch (DataAccessException failure) {
            try {
                connection.rollback();
                recordFailure(connection, history, target, script, attempt, failure);
            } catch (SQLException | DataAccessException recordFailure) {
                failure.addSuppressed(recordFailure);
            }
            throw new MigrationException(MigrationCode.FAILED, "The migration " + script.file() + " did not apply (" + target.location() + ").", failure);
        } catch (RuntimeException | Error failure) {
            rollback(connection, failure);
            throw failure;
        }
        // A failed commit response may mean the commit succeeded. Do not create or change a failure row here.
        try {
            connection.commit();
        } catch (SQLException uncertain) {
            throw new CommitOutcomeUnknown(uncertain);
        }
        return true;
    }

    /** Where each statement to bind starts: each stands in the script exactly once, after the one before it. */
    private static int[] statementStarts(String sql, List<TimestampBinding> bindings, MigrationScript script, MigrationTarget target) {
        int[] starts = new int[bindings.size()];
        int done = 0;
        for (int i = 0; i < starts.length; i++) {
            String statement = bindings.get(i).originalStatement();
            int start = sql.indexOf(statement);
            if (start < done || sql.indexOf(statement, start + statement.length()) >= 0) {
                throw new MigrationException(MigrationCode.CHANGED, "The statement to bind in " + script.file() + " (" + target.location() + ") does not match.");
            }
            starts[i] = start;
            done = start + statement.length();
        }
        return starts;
    }

    /**
     * The progress of this attempt, taken up where an earlier one stopped: the row of the version is made, or given to this attempt, in the transaction of the claim. A count other
     * than the one read before the claim means that another runner is at work on the script, and this one stops.
     */
    private static ScriptRun resume(Connection connection, JdbcClient history, MigrationTarget target, MigrationScript script, int attempt, int finished,
            ScriptTranslator translator, SqlTarget sqlTarget) {
        if (history.sql(target.restartProgressSql()).params(attempt, script.digest(), script.version()).update() == 0) {
            history.sql(target.startProgressSql()).params(script.version(), attempt, script.digest()).update();
        }
        int done = history.sql(target.readProgressSql()).param(script.version()).query(Integer.class).single();
        if (done != finished) {
            throw new DataIntegrityViolationException("Another runner is applying " + script.file());
        }
        return new Stepwise(connection, history, target, script, done, translator, sqlTarget);
    }

    /** An attempt that is one transaction. */
    private record WholeScript(Connection connection, JdbcClient jdbc, String file, ScriptTranslator translator, SqlTarget sqlTarget) implements ScriptRun {
        @Override
        public void statements(@Untainted String sql) {
            runText(connection, jdbc, file, sql, translator, sqlTarget);
        }

        @Override
        public void unit(Runnable statement) {
            statement.run();
        }
    }

    /** An attempt whose statements are committed one by one, each with the count of the finished ones. */
    private static final class Stepwise implements ScriptRun {
        private final Connection connection;
        private final JdbcClient jdbc;
        private final MigrationTarget target;
        private final long version;
        private final String file;
        private final int done;
        private final ScriptTranslator translator;
        private final SqlTarget sqlTarget;
        private int place;

        Stepwise(Connection connection, JdbcClient jdbc, MigrationTarget target, MigrationScript script, int done, ScriptTranslator translator, SqlTarget sqlTarget) {
            this.connection = connection;
            this.jdbc = jdbc;
            this.target = target;
            this.version = script.version();
            this.file = script.file();
            this.done = done;
            this.translator = translator;
            this.sqlTarget = sqlTarget;
        }

        @Override
        public void statements(@Untainted String sql) {
            Map<Integer, ScriptTranslator.TableChange> changes = tableChanges(translator, sql).stream()
                    .collect(Collectors.toMap(ScriptTranslator.TableChange::start, change -> change));
            for (ScriptTranslator.Sentence sentence : ScriptTranslator.sentences(sql)) {
                switch (changes.get(sentence.start())) {
                    case null -> {
                        // With its semicolon: a text without one is split at each line break by Spring's script runner (ScriptUtils' fallback separator).
                        // When unterminated, place ';' on a new line so a trailing '--' line comment does not swallow it.
                        @Untainted String statement = sentence.terminated()
                                ? sql.substring(sentence.start(), sentence.end() + 1)
                                : sql.substring(sentence.start(), sentence.end()) + "\n;";
                        unit(() -> populate(connection, file, statement));
                    }
                    // One column at a time: each removal commits by itself, and a column that is gone cannot be named again.
                    case ScriptTranslator.ColumnDrop drop -> drop.columns().forEach(column ->
                            unit(() -> change(connection, jdbc, file, new ScriptTranslator.ColumnDrop(drop.start(), drop.end(), drop.table(), List.of(column)), sqlTarget)));
                    case ScriptTranslator.NotNull required -> unit(() -> change(connection, jdbc, file, required, sqlTarget));
                }
            }
        }

        @Override
        public void unit(Runnable statement) {
            int next = ++place;
            if (next <= done) {
                return;
            }
            // Taken before the statement: a second runner waits here for this one's commit, so a statement that changes data runs once.
            move(next - 1, next - 1);
            statement.run();
            move(next - 1, next);
            try {
                connection.commit();
            } catch (SQLException failure) {
                throw new DataAccessResourceFailureException("A statement of " + file + " could not be committed", failure);
            }
        }

        private void move(int from, int to) {
            if (jdbc.sql(target.moveProgressSql()).params(to, version, from).update() != 1) {
                throw new DataIntegrityViolationException("Another runner is applying " + file);
            }
        }
    }

    private static List<ScriptTranslator.TableChange> tableChanges(ScriptTranslator translator, @Untainted String sql) {
        return Stream.<ScriptTranslator.TableChange>concat(translator.columnDrops(sql).stream(), translator.notNulls(sql).stream())
                .sorted(Comparator.comparingInt(ScriptTranslator.TableChange::start)).toList();
    }

    private static void change(Connection connection, JdbcClient jdbc, String file, ScriptTranslator.TableChange change, SqlTarget sqlTarget) {
        try {
            alter(connection, jdbc, change, sqlTarget);
        } catch (SQLException | IllegalArgumentException failure) {
            throw new DataAccessResourceFailureException("The table of a column change in " + file + " could not be read", failure);
        }
    }

    /** Runs a part of a script; each statement that changes a table as it is (removes columns, sets NOT NULL) is spelled when its turn comes, for the table as the statements before it left it. */
    private static void runText(Connection connection, JdbcClient jdbc, String file, @Untainted String sql, ScriptTranslator translator, SqlTarget sqlTarget) {
        int done = 0;
        for (ScriptTranslator.TableChange change : tableChanges(translator, sql)) {
            populate(connection, file, sql.substring(done, change.start()));
            change(connection, jdbc, file, change, sqlTarget);
            done = change.end();
        }
        populate(connection, file, sql.substring(done));
    }

    /**
     * Makes the change as the product does it, for the table as it is now. A product that makes the table anew gives an identity column its next value from the definition, so the
     * definition of each one says it ({@link #nextIdentityValue}). Catalog metadata is read lazily: only products that rebuild tables or restate column definitions inspect columns,
     * and only products that rebuild tables inspect identity next values and indexes.
     */
    private static void alter(Connection connection, JdbcClient jdbc, ScriptTranslator.TableChange change, SqlTarget sqlTarget) throws SQLException {
        DdlSyntax ddl = sqlTarget.ddl();
        @Untainted String qualifiedTable = change.table();
        int dot = qualifiedTable.indexOf('.');
        @Untainted String schema;
        @Untainted String name;
        SchemaMetadata table;
        if (dot > 0) {
            schema = qualifiedTable.substring(0, dot);
            name = qualifiedTable.substring(dot + 1);
            table = new SchemaMetadata(connection, schema, ddl);
        } else {
            name = qualifiedTable;
            table = SchemaMetadata.forCurrentSchema(connection, ddl);
            schema = table.resolvedSchema();
        }
        boolean rebuilds = ddl.rebuildsOnColumnChange();
        boolean needColumns = rebuilds || (change instanceof ScriptTranslator.NotNull && ddl.needsColumnMetadataForSetNotNull());
        List<DdlSyntax.Column> current = List.of();
        boolean alreadyNotNull = false;
        if (needColumns) {
            String storedSchema = table.stored(schema);
            String storedTable = table.stored(name);
            Optional<Map<String, String>> defaults = ddl.columnDefaultsQuery().map(query -> {
                Map<String, String> found = new HashMap<>();
                jdbc.sql(query).params(storedSchema, storedTable).query((RowCallbackHandler) row -> found.put(row.getString(1), row.getString(2)));
                return found;
            });
            List<SchemaMetadata.TableColumn> metadataColumns = table.tableColumnsOf(name, sqlTarget.columnTypes(), defaults.orElse(null));
            if (rebuilds && change instanceof ScriptTranslator.NotNull required) {
                DdlSyntax.Column targetColumn = DdlSyntax.columnNamed(qualifiedTable, table.stored(required.column()),
                        metadataColumns.stream().map(SchemaMetadata.TableColumn::column).toList());
                alreadyNotNull = DdlSyntax.hasNotNull(targetColumn.definition());
            }
            boolean needsIdentityNext = rebuilds && !alreadyNotNull;
            List<DdlSyntax.Column> built = new ArrayList<>(metadataColumns.size());
            @Untainted String identityClause = sqlTarget.columnTypes().identityClause();
            for (SchemaMetadata.TableColumn entry : metadataColumns) {
                DdlSyntax.Column column = entry.column();
                if (needsIdentityNext && entry.identity()) {
                    long next = nextIdentityValue(jdbc, ddl, schema, name, qualifiedTable, column.name());
                    @Untainted String def = column.definition();
                    int at = def.indexOf(identityClause);
                    int after = at + identityClause.length();
                    @Untainted String restarted = at < 0 ? def
                            : def.substring(0, after) + " (START WITH " + next + ")" + def.substring(after);
                    column = new DdlSyntax.Column(column.name(), restarted, column.type());
                }
                built.add(column);
            }
            current = built;
        }
        List<@Untainted String> statements = switch (change) {
            case ScriptTranslator.ColumnDrop drop -> {
                List<@Untainted String> columns = new ArrayList<>();
                for (@Untainted String column : drop.columns()) {
                    columns.add(table.stored(column));
                }
                List<@Untainted String> indexes = rebuilds ? table.indexStatements(name, schema, ddl, columns) : List.of();
                yield ddl.dropColumns(drop.table(), columns, current, indexes);
            }
            case ScriptTranslator.NotNull required -> {
                List<@Untainted String> indexes = rebuilds && !alreadyNotNull ? table.indexStatements(name, schema, ddl, List.of()) : List.of();
                yield ddl.setNotNull(required.table(), table.stored(required.column()), current, indexes);
            }
        };
        statements.forEach(statement -> jdbc.sql(statement).update());
    }

    /**
     * The value a rebuilt identity column is to give out next: one past the highest value the table holds, or the value the database's catalog says it would give out, whichever is
     * larger, so that the number of a removed last row is not given out a second time.
     */
    private static long nextIdentityValue(JdbcClient jdbc, DdlSyntax ddl, String schema, String table, @Untainted String qualifiedTable, @Untainted String column) {
        long past = jdbc.sql("SELECT COALESCE(MAX(" + column + "), 0) FROM " + qualifiedTable).query(Long.class).single() + 1;
        return ddl.identityNextValueQuery()
                .flatMap(query -> jdbc.sql(query).params(schema, table, column).query(Long.class).list().stream().filter(Objects::nonNull).findFirst())
                .map(catalog -> Math.max(catalog, past))
                .orElse(past);
    }

    /**
     * Runs a part of a script. A part with no statement is nothing to run: the text between two statements that are bound one after the other ({@link TimestampBinding}) is a line break.
     */
    private static void populate(Connection connection, String file, @Untainted String sql) {
        if (ScriptTranslator.sentences(sql).isEmpty()) {
            return;
        }
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator(false, false, StandardCharsets.UTF_8.name(),
                new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8), file));
        populator.populate(connection);
    }

    /** The first statement of an attempt: its row, as FAILED. The key is what a second runner of the same number waits on. */
    private static void claim(JdbcClient history, MigrationTarget target, MigrationScript script, int attempt, LocalDateTime appliedAt) {
        history.sql(target.claimSql())
                .params(script.version(), attempt, script.file(), script.digest(), appliedAt, Outcome.FAILED.name()).update();
    }

    /**
     * The claim got a duplicate key: another runner made this attempt (the transaction here is rolled back, so the other one has committed or rolled back its own). The history is
     * read once more: when the number is SUCCEEDED with this script's digest the other runner did the work, and this returns; any other state is the other runner's
     * failure, which stops this run with an exception (the next start makes the next attempt).
     */
    private static void confirmAppliedByAnother(Connection connection, JdbcClient history, MigrationTarget target, MigrationScript script, int attempt, DuplicateKeyException taken, ClaimCheck claimCheck)
            throws SQLException {
        List<HistoryRow> rows;
        try {
            rows = readHistory(history, target);
        } catch (DataAccessException failure) {
            preserveReadFailure(connection, failure, taken);
            throw new MigrationException(MigrationCode.FAILED, "The winning migration history could not be read (" + target.location() + ").", failure);
        } catch (MigrationException failure) {
            if (claimCheck.handlesReadFailure(script)) {
                preserveReadFailure(connection, failure, taken);
            } else {
                rollback(connection, failure);
            }
            throw failure;
        } catch (RuntimeException | Error failure) {
            rollback(connection, failure);
            throw failure;
        }
        Optional<Boolean> verified;
        try {
            boolean claimedSucceeded = rows.stream().anyMatch(row -> row.version() == script.version() && row.attempt() == attempt && row.outcome() == Outcome.SUCCEEDED);
            verified = claimCheck.verify(connection, script, claimedSucceeded,
                    rows.stream().map(row -> new AttemptView(row.version(), row.script(), row.digest(), row.outcome() == Outcome.SUCCEEDED)).toList());
        } catch (DataAccessException failure) {
            preserveReadFailure(connection, failure, taken);
            throw new MigrationException(MigrationCode.FAILED, "The winning migration could not be verified (" + target.location() + ").", failure);
        } catch (RuntimeException | Error failure) {
            rollback(connection, failure);
            throw failure;
        }
        if (verified.isPresent()) {
            try {
                connection.rollback(); // finish the read-only transaction before returning, without recording a second attempt
            } catch (SQLException rollback) {
                rollback.addSuppressed(taken);
                throw rollback;
            }
            if (verified.orElseThrow()) return;
            throw new MigrationException(MigrationCode.FAILED,
                    "The migration " + script.file() + " (" + target.location() + ") has no exact confirmed winning completion.", taken);
        }
        connection.commit();
        boolean done = rows.stream().anyMatch(row -> row.version() == script.version() && row.outcome() == Outcome.SUCCEEDED && script.digest().equals(row.digest().strip()));
        if (!done) {
            throw new MigrationException(MigrationCode.FAILED,
                    "The migration " + script.file() + " (" + target.location() + ") was taken by another runner and it did not succeed there.", taken);
        }
        LOG.debug("Another runner has applied the migration {} ({}).", script.file(), target.location(), taken);
    }

    private static void preserveReadFailure(Connection connection, Throwable failure, DuplicateKeyException taken) {
        failure.addSuppressed(taken);
        rollback(connection, failure);
    }

    /** Ends the transaction of a failed statement; a rollback that fails too is kept with the failure it follows. */
    private static void rollback(Connection connection, Throwable failure) {
        try {
            connection.rollback();
        } catch (SQLException rollback) {
            failure.addSuppressed(rollback);
        }
    }

    /**
     * The attempt of a script that failed stays in the history, in a transaction of its own (the script's was rolled back). The row is there already when the database committed
     * the claim with a finished statement of the script (it says FAILED), or when another runner took the attempt; either way no row is added.
     */
    private void recordFailure(Connection connection, JdbcClient history, MigrationTarget target, MigrationScript script, int attempt, DataAccessException cause)
            throws SQLException {
        try {
            claim(history, target, script, attempt, MILLIS.toTimestamp(clock.instant()));
            connection.commit();
        } catch (DuplicateKeyException present) {
            connection.rollback();
            LOG.warn("The migration {} failed here and its attempt is in the history already (committed with a finished statement of the script, or taken by another runner); no row is added.",
                    script.file(), cause);
        }
    }
}
