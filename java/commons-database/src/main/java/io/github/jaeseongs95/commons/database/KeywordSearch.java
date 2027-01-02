// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * The condition of a search for keywords in some text columns, whatever their case: a keyword is found when one of the columns contains it ({@link LikePattern}), and a row
 * is found when it holds any or all of the keywords. The keywords are bound as named parameters ({@code :keyword0}, {@code :keyword1}, ... in the order of the keywords), and
 * their length and number are the caller's to limit.
 *
 * @param columns the columns, with or without their table or alias
 * @param match whether one keyword is enough
 */
public record KeywordSearch(List<@Untainted String> columns, Match match) {
    /** How many of the keywords a row has to hold. */
    public enum Match {
        /** At least one. */
        ANY,
        /** Every one. */
        ALL
    }

    /**
     * The condition and the values it names.
     *
     * @param sql the condition, in parentheses
     * @param parameters the bind values by parameter name
     */
    public record Condition(@Untainted String sql, Map<String, Object> parameters) {
        /** Keeps a copy of the values. */
        public Condition {
            parameters = Map.copyOf(parameters);
        }
    }

    /** Refuses no column and a name that is no column name. */
    public KeywordSearch {
        columns = List.copyOf(columns);
        if (columns.isEmpty()) {
            throw new IllegalArgumentException("A search needs at least one column.");
        }
        columns.forEach(Statements::requireQualifiedColumn);
        Objects.requireNonNull(match, "match");
    }

    /**
     * The condition of these keywords.
     *
     * @param target the database of the statement
     * @param keywords at least one keyword
     * @return the condition and its values
     * @throws IllegalArgumentException if there is no keyword
     */
    public Condition condition(SqlTarget target, List<String> keywords) {
        if (keywords.isEmpty()) {
            throw new IllegalArgumentException("A search needs at least one keyword.");
        }
        Map<String, Object> parameters = new LinkedHashMap<>();
        for (int i = 0; i < keywords.size(); i++) {
            parameters.put("keyword" + i, LikePattern.contains(target, keywords.get(i)));
        }
        return new Condition(sql(keywords.size()), parameters);
    }

    /**
     * The text of the condition alone, the same as that of {@link #condition} for as many keywords, for a statement that is prepared before its values are known. It names the
     * parameters {@code :keyword0} up to {@code :keyword}<i>n - 1</i> of {@code n} keywords; the caller binds to each {@link LikePattern#contains} of its keyword, for the
     * database that runs the statement.
     *
     * @param keywords the number of keywords, at least one
     * @return the condition, in parentheses
     * @throws IllegalArgumentException if the number is less than one
     */
    public @Untainted String sql(int keywords) {
        if (keywords < 1) {
            throw new IllegalArgumentException("A search needs at least one keyword.");
        }
        StringJoiner terms = new StringJoiner(match == Match.ALL ? " AND " : " OR ", "(", ")");
        for (int i = 0; i < keywords; i++) {
            StringJoiner found = new StringJoiner(" OR ", "(", ")");
            for (@Untainted String column : columns) {
                found.add("LOWER(" + column + ") LIKE LOWER(:keyword" + i + ") " + LikePattern.ESCAPE_CLAUSE);
            }
            terms.add(found.toString());
        }
        return terms.toString();
    }
}
