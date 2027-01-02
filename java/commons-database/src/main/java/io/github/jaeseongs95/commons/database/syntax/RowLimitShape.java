// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import java.util.regex.Pattern;

/** The checks of {@link SqlDialect#applyLimit} and {@link SqlDialect#anyRowsLimit}. */
final class RowLimitShape {
    private static final Pattern PARAMETER = Pattern.compile("\\?|:[A-Za-z][A-Za-z0-9_]*|[1-9][0-9]{0,8}");
    private static final Pattern ORDER_BY = Pattern.compile("\\bORDER\\s+BY\\b", Pattern.CASE_INSENSITIVE);

    private RowLimitShape() {
    }

    static void requireParameter(String parameter) {
        if (!PARAMETER.matcher(parameter).matches()) {
            throw new IllegalArgumentException("A row limit is '?', ':name' or a positive whole number, not '" + parameter + "'.");
        }
    }

    static void requireOrdered(String sql) {
        if (unordered(sql)) {
            throw new IllegalArgumentException("A limited query must order its rows (ORDER BY).");
        }
    }

    /** Whether the query leaves the order of its rows open: it has no ORDER BY of its own. */
    static boolean unordered(String sql) {
        return !ORDER_BY.matcher(outermost(sql)).find();
    }

    /** The text without what is inside parentheses, quotes and comments: an ORDER BY there is not the query's own. */
    private static String outermost(String sql) {
        StringBuilder text = new StringBuilder();
        int depth = 0;
        int at = 0;
        while (at < sql.length()) {
            char next = sql.charAt(at);
            int end = at + 1;
            if (next == '\'' || next == '"' || next == '`') {
                end = past(sql, String.valueOf(next), at + 1);
            } else if (next == '[') {
                end = past(sql, "]", at + 1);
            } else if (sql.startsWith("--", at)) {
                end = past(sql, "\n", at + 2);
            } else if (sql.startsWith("/*", at)) {
                end = past(sql, "*/", at + 2);
            } else if (next == '(') {
                depth++;
            } else if (next == ')') {
                depth--;
                // What follows a closing parenthesis is a word of its own: IN(1)ORDER BY.
                text.append(' ');
            } else if (depth == 0) {
                text.append(next);
            }
            if (end > at + 1) {
                text.append(' ');
            }
            at = end;
        }
        return text.toString();
    }

    private static int past(String sql, String closing, int from) {
        int found = sql.indexOf(closing, from);
        return found < 0 ? sql.length() : found + closing.length();
    }
}
