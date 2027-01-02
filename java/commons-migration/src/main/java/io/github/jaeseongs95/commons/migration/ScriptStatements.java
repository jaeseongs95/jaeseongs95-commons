// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import org.checkerframework.checker.tainting.qual.Untainted;

/**
 * The statements of one attempt.
 *
 * <p>A body that needs one statement of the script run in its own way, for one with the time of the attempt bound instead of {@code CURRENT_TIMESTAMP}, cuts {@link #sql} there and
 * runs the parts around a {@link #unit} of its own. Refusing a text that does not hold the statement exactly once leaves no row of the attempt:
 *
 * <pre>{@code
 * String sql = statements.sql();
 * int at = sql.indexOf(written);
 * if (at < 0 || sql.indexOf(written, at + written.length()) >= 0) {
 *     throw new MigrationException(MigrationCode.CHANGED, "The script does not hold the statement to bind exactly once.");
 * }
 * statements.run(sql.substring(0, at));
 * statements.unit(() -> jdbc.sql(bound).param(attempt.appliedAt().atOffset(ZoneOffset.UTC).toLocalDateTime()).update());
 * statements.run(sql.substring(at + written.length()));
 * }</pre>
 */
public interface ScriptStatements {
    /**
     * The text of the script as the database is given it: line ends LF, the caller's placeholders filled and, unless the spelling is {@link ScriptSpelling#AS_WRITTEN}, translated
     * for the product. A column change whose spelling depends on the table is still written as the script has it.
     *
     * @return the text
     */
    @Untainted String sql();

    /** Runs the statements of the script: {@code run(sql())}. */
    default void run() {
        run(sql());
    }

    /**
     * Runs a part of {@link #sql}. The parts of one attempt are given in the order they stand in the text, and each ends where a statement ends: on a database whose DDL commits at
     * once every statement of a part is counted, as a {@link #unit} is, and an attempt that goes on after an earlier one passes over those already finished. A part that holds no
     * statement, only blanks and comments, runs nothing.
     *
     * @param part the part of the text
     */
    void run(@Untainted String part);

    /**
     * Runs one statement of the caller's own, counted like a statement of the script: on a database whose DDL commits at once it is committed together with the count, and an
     * attempt that goes on after an earlier one passes it over when it was finished.
     *
     * @param statement the action that runs the statement
     */
    void unit(Runnable statement);
}
