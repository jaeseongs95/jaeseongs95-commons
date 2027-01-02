// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;

/** Pieces of SQL that a store writes the same way on every product (ANSI). */
public final class SqlClauses {
    private static final Pattern NAMED = Pattern.compile(":[A-Za-z][A-Za-z0-9_]*");

    private SqlClauses() {
    }

    /**
     * The assignment of a {@code SET} clause that writes the end of a row that has a beginning (a revoked session, a retired key): the time of the parameter, or the row's
     * own beginning when that is later. So the end is never before the beginning, also when the clock was set back in between.
     *
     * @param end the column of the end
     * @param start the column of the beginning
     * @param parameter the named placeholder of the time, for example {@code :at}; the clause names it twice
     * @return {@code end = CASE WHEN start > parameter THEN start ELSE parameter END}
     * @throws IllegalArgumentException if a name is no column name or the parameter is no named placeholder
     */
    public static @Untainted String setNotBefore(@Untainted String end, @Untainted String start, @Untainted String parameter) {
        Statements.requireColumn(end);
        Statements.requireColumn(start);
        if (!NAMED.matcher(parameter).matches()) {
            throw new IllegalArgumentException("Not a named placeholder: " + parameter);
        }
        return end + " = CASE WHEN " + start + " > " + parameter + " THEN " + start + " ELSE " + parameter + " END";
    }
}
