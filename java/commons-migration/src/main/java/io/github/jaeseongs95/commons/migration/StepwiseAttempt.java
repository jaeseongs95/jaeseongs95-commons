// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;

import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * The statements of an attempt on a database whose DDL commits at once: they are committed one by one, each with the count of the finished ones, and those an earlier attempt
 * finished are passed over.
 */
final class StepwiseAttempt implements ScriptStatements {
    private final AttemptTransaction transaction;
    private final JdbcClient jdbc;
    private final HistoryTable table;
    private final MigrationScript script;
    private final @Untainted String text;
    private final ScriptSpelling spelling;
    private final SqlTarget sqlTarget;
    private final int done;
    private int place;

    private StepwiseAttempt(AttemptTransaction transaction, JdbcClient jdbc, HistoryTable table, MigrationScript script, @Untainted String text, ScriptSpelling spelling,
            SqlTarget sqlTarget, int done) {
        this.transaction = transaction;
        this.jdbc = jdbc;
        this.table = table;
        this.script = script;
        this.text = text;
        this.spelling = spelling;
        this.sqlTarget = sqlTarget;
        this.done = done;
    }

    /**
     * The progress of this attempt, taken up where an earlier one stopped, in the transaction of the claim. A count other than the one read before the claim means that another
     * runner is at work on the script, and this one stops. The run lock keeps other runners out; the counts still catch one that does not take it.
     */
    static StepwiseAttempt resume(AttemptTransaction transaction, JdbcClient jdbc, HistoryTable table, MigrationScript script, int attempt, @Untainted String text,
            ScriptSpelling spelling, SqlTarget sqlTarget, int finished) {
        int done = table.resumeProgress(jdbc, script, attempt);
        if (done != finished) {
            throw concurrent(script);
        }
        return new StepwiseAttempt(transaction, jdbc, table, script, text, spelling, sqlTarget, done);
    }

    private static MigrationException concurrent(MigrationScript script) {
        return MigrationException.of(MigrationCode.CONCURRENT_RUNNER, "Another runner is applying " + script.file() + ".", script.version(), script.file());
    }

    @Override
    public @Untainted String sql() {
        return text;
    }

    @Override
    public void run(@Untainted String part) {
        ScriptTranslator translator = new ScriptTranslator(sqlTarget);
        Map<Integer, ScriptTranslator.TableChange> changes = spelling == ScriptSpelling.AS_WRITTEN ? Map.of()
                : TableChanges.of(translator, part).stream().collect(Collectors.toMap(ScriptTranslator.TableChange::start, Function.identity()));
        for (ScriptTranslator.Sentence sentence : ScriptTranslator.sentences(part, sqlTarget.ddl().dollarQuotes())) {
            switch (changes.get(sentence.start())) {
                case null -> {
                    @Untainted String statement = sentence.terminated() ? part.substring(sentence.start(), sentence.end() + 1)
                            : part.substring(sentence.start(), sentence.end());
                    unit(() -> TableChanges.populate(transaction.connection(), script.file(), statement, sqlTarget.ddl().dollarQuotes()));
                }
                // One column at a time: each removal commits by itself, and a column that is gone cannot be named again.
                case ScriptTranslator.ColumnDrop drop -> drop.columns().forEach(column ->
                        unit(() -> change(new ScriptTranslator.ColumnDrop(drop.start(), drop.end(), drop.table(), List.of(column)))));
                case ScriptTranslator.NotNull required -> unit(() -> change(required));
            }
        }
    }

    private void change(ScriptTranslator.TableChange change) {
        TableChanges.change(transaction.connection(), jdbc, script.file(), change, sqlTarget);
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
            transaction.commitAndContinue();
        } catch (RuntimeException failure) {
            throw new DataAccessResourceFailureException("A statement of " + script.file() + " could not be committed", failure);
        }
    }

    private void move(int from, int to) {
        if (!table.moveProgress(jdbc, script.version(), from, to)) {
            throw concurrent(script);
        }
    }
}
