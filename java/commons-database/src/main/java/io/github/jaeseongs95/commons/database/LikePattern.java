// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * A keyword as the bind value of a {@code LIKE ... }{@value #ESCAPE_CLAUSE}: every character of the keyword is literal, so a keyword never acts as a wildcard. The escape
 * character is {@code !}, not a backslash, which MariaDB and MySQL read as an escape in the text of a statement itself. Which characters are escaped depends on the product:
 * SQL Server reads {@code [} as a wildcard too, and Oracle and Db2 refuse an escape before a character that is none.
 */
public final class LikePattern {
    /** The clause that follows the pattern's placeholder. */
    public static final String ESCAPE_CLAUSE = "ESCAPE '!'";

    private LikePattern() {
    }

    /**
     * The pattern of a text that contains the keyword.
     *
     * @param target the database of the statement
     * @param keyword the keyword
     * @return the bind value
     */
    public static String contains(SqlTarget target, String keyword) {
        return "%" + escaped(target, keyword) + "%";
    }

    /**
     * The pattern of a text that starts with the keyword.
     *
     * @param target the database of the statement
     * @param keyword the keyword
     * @return the bind value
     */
    public static String startsWith(SqlTarget target, String keyword) {
        return escaped(target, keyword) + "%";
    }

    /**
     * The pattern of a text that ends with the keyword.
     *
     * @param target the database of the statement
     * @param keyword the keyword
     * @return the bind value
     */
    public static String endsWith(SqlTarget target, String keyword) {
        return "%" + escaped(target, keyword);
    }

    private static String escaped(SqlTarget target, String keyword) {
        String literal = keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return target.dialect().likeReadsBrackets() ? literal.replace("[", "![") : literal;
    }
}
