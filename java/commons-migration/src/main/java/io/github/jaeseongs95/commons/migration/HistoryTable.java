// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.base.Timestamps;

/** The statements of the history table of a {@link MigrationTarget} and of its statement progress table. */
final class HistoryTable {
    private static final Pattern PRECISION = Pattern.compile("^(.*)\\(\\s*([0-9]{1,2})\\s*\\)$");

    private final MigrationTarget target;
    private final @Untainted String history;
    private final @Untainted String progress;
    private final @Untainted String lock;

    HistoryTable(MigrationTarget target) {
        this.target = target;
        this.history = target.qualified();
        this.progress = target.schema() + "." + target.progressName();
        this.lock = target.schema() + "." + target.lockName();
    }

    /** A script of which some statements are committed, applied or not. */
    record Unfinished(long version, String digest, int statements) {
    }

    /** The table as the product spells it. The time column keeps as many digits as the precision of the caller, also where the product's own type keeps fewer. */
    @Untainted String createHistory(ScriptTranslator translator, @Untainted String timestampType, Timestamps precision) {
        @Untainted String table = translator.translate("CREATE TABLE " + history
                + " (version BIGINT NOT NULL, attempt INTEGER NOT NULL, script VARCHAR(255) NOT NULL, digest CHAR(64) NOT NULL, "
                + "applied_at applied_at_type NOT NULL, outcome VARCHAR(10) NOT NULL, CONSTRAINT pk_" + target.table() + " PRIMARY KEY (version, attempt))");
        return table.replace("applied_at_type", widened(timestampType, precision));
    }

    static @Untainted String widened(@Untainted String type, Timestamps precision) {
        int digits = switch (precision.precision()) {
            case SECONDS -> 0;
            case MILLIS -> 3;
            default -> 6;
        };
        Matcher declared = PRECISION.matcher(type);
        if (!declared.matches() || Integer.parseInt(declared.group(2)) >= digits) {
            return type;
        }
        return type.substring(0, declared.end(1)) + "(" + digits + ")";
    }

    @Untainted String createProgress(ScriptTranslator translator) {
        return translator.translate("CREATE TABLE " + progress
                + " (version BIGINT NOT NULL, attempt INTEGER NOT NULL, digest CHAR(64) NOT NULL, done_statements INTEGER NOT NULL, CONSTRAINT pk_" + target.progressName()
                + " PRIMARY KEY (version))");
    }

    @Untainted String createLock(ScriptTranslator translator) {
        return translator.translate("CREATE TABLE " + lock + " (id INTEGER NOT NULL, runs BIGINT NOT NULL, CONSTRAINT pk_" + target.lockName() + " PRIMARY KEY (id))");
    }

    /**
     * Makes the one row of the lock table when it is not there. The row is counted first: an insert of a key that is there would wait, on some databases, for the run that holds
     * the row. A runner that made the row at the same moment fails the insert with a duplicate key.
     */
    void seedLock(JdbcClient jdbc) {
        if (jdbc.sql("SELECT COUNT(*) FROM " + lock).query(Integer.class).single() == 0) {
            jdbc.sql("INSERT INTO " + lock + " (id, runs) VALUES (1, 0)").update();
        }
    }

    /** The statement that locks the row until its transaction ends: a change, so that no database passes it over. */
    @Untainted String takeLock() {
        return "UPDATE " + lock + " SET runs = runs + 1 WHERE id = 1";
    }

    MigrationHistory read(JdbcClient jdbc) {
        return new MigrationHistory(target.location(), jdbc.sql("SELECT version, attempt, script, digest, applied_at, outcome FROM " + history + " ORDER BY version, attempt")
                .query((resultSet, _) -> {
                    long version = resultSet.getLong("version");
                    int attempt = resultSet.getInt("attempt");
                    String script = resultSet.getString("script");
                    String digest = resultSet.getString("digest");
                    LocalDateTime appliedAt = Objects.requireNonNull(resultSet.getObject("applied_at", LocalDateTime.class), "applied_at");
                    String outcome = resultSet.getString("outcome");
                    return new HistoryRow(version, attempt, script, digest, Timestamps.toInstant(appliedAt), outcome(version, attempt, script, outcome));
                })
                .list());
    }

    /** The outcome column is a text, so a name that is none of {@link Outcome} means the history cannot be read. */
    private Outcome outcome(long version, int attempt, String script, String text) {
        for (Outcome known : Outcome.values()) {
            if (known.name().equals(text)) {
                return known;
            }
        }
        throw MigrationException.of(MigrationCode.FAILED, "The history (" + target.location() + ") cannot be read: version " + version + ", attempt " + attempt
                + " has the outcome '" + text + "', which is none of " + Arrays.toString(Outcome.values()) + "; nothing was applied.", version, script);
    }

    /** The first statement of an attempt: its row, as FAILED. The key is what a second runner of the same number waits on. */
    void claim(JdbcClient jdbc, MigrationScript script, int attempt, LocalDateTime appliedAt) {
        jdbc.sql("INSERT INTO " + history + " (version, attempt, script, digest, applied_at, outcome) VALUES (?, ?, ?, ?, ?, ?)")
                .params(script.version(), attempt, script.file(), script.digest(), appliedAt, Outcome.FAILED.name()).update();
    }

    /** Turns the row that this attempt inserted, and no other, to SUCCEEDED; the number of rows changed. */
    int publish(JdbcClient jdbc, MigrationScript script, int attempt) {
        return jdbc.sql("UPDATE " + history + " SET outcome = ? WHERE version = ? AND attempt = ? AND script = ? AND digest = ? AND outcome = ?")
                .params(Outcome.SUCCEEDED.name(), script.version(), attempt, script.file(), script.digest(), Outcome.FAILED.name()).update();
    }

    List<Unfinished> unfinished(JdbcClient jdbc) {
        return jdbc.sql("SELECT version, digest, done_statements FROM " + progress + " WHERE done_statements > 0")
                .query((resultSet, _) -> new Unfinished(resultSet.getLong("version"), resultSet.getString("digest").strip(), resultSet.getInt("done_statements")))
                .list();
    }

    /** Gives the progress row of the version to this attempt, or makes it; the finished statements it says. */
    int resumeProgress(JdbcClient jdbc, MigrationScript script, int attempt) {
        if (jdbc.sql("UPDATE " + progress + " SET attempt = ?, digest = ? WHERE version = ?").params(attempt, script.digest(), script.version()).update() == 0) {
            jdbc.sql("INSERT INTO " + progress + " (version, attempt, digest, done_statements) VALUES (?, ?, ?, 0)")
                    .params(script.version(), attempt, script.digest()).update();
        }
        return jdbc.sql("SELECT done_statements FROM " + progress + " WHERE version = ?").param(script.version()).query(Integer.class).single();
    }

    /** Whether the progress of the version was {@code from} and is {@code to} now. */
    boolean moveProgress(JdbcClient jdbc, long version, int from, int to) {
        return jdbc.sql("UPDATE " + progress + " SET done_statements = ? WHERE version = ? AND done_statements = ?").params(to, version, from).update() == 1;
    }
}
