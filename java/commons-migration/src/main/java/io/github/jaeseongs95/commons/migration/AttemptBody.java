// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

/**
 * What happens in the transaction of one attempt: locks and data checks, {@link ScriptStatements#run()}, and follow-up work. The repositories the caller uses join the
 * transaction of the attempt, so what they write is undone with a failed attempt.
 *
 * <p>A body that throws something other than a {@code DataAccessException} or a {@code TransactionException} refuses the script: the attempt is rolled back, no row is added and
 * the exception reaches the caller of {@link HistoryMigrator#migrate} as it is. The scripts before it are applied by then: a caller that must refuse before anything is applied
 * asks {@link HistoryMigrator#readHistory} and {@link MigrationHistory#pending} before the run. A script that another runner applied first has no attempt here, so a check of what
 * it left behind belongs after {@code migrate} has returned. On a database whose DDL commits at once the first DDL statement releases the locks and commits
 * the row of the attempt, so checks belong before {@code run()}, writes that must happen once belong in {@link ScriptStatements#unit}, and a transaction of the caller's own must
 * not span {@code run()} or {@code unit}.
 */
@FunctionalInterface
public interface AttemptBody {
    /**
     * Runs the attempt. A body that does not call {@link ScriptStatements#run()} records the script as applied without running it.
     *
     * @param attempt the attempt
     * @param script its statements
     */
    void run(Attempt attempt, ScriptStatements script);
}
