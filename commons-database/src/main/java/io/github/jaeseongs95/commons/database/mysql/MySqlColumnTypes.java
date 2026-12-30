// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.mysql;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;

/**
 * The column types of MySQL.
 * <ul>
 * <li>BOOLEAN is a synonym of TINYINT(1), TRUE and FALSE are 1 and 0: <a href="https://dev.mysql.com/doc/refman/8.4/en/numeric-type-syntax.html">https://dev.mysql.com/doc/refman/8.4/en/numeric-type-syntax.html</a></li>
 * <li>Its {@code TIMESTAMP} is an instant shown in the session's zone, of a narrow range; {@code DATETIME(3)} keeps the UTC fields the service wrote, to the millisecond:
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/datetime.html">https://dev.mysql.com/doc/refman/8.4/en/datetime.html</a></li>
 * <li>VARCHAR(n) counts characters; LONGTEXT, 4,294,967,295 bytes, takes no length: <a href="https://dev.mysql.com/doc/refman/8.4/en/string-type-syntax.html">https://dev.mysql.com/doc/refman/8.4/en/string-type-syntax.html</a></li>
 * <li>There is no identity column; {@code AUTO_INCREMENT} is the same thing: <a href="https://dev.mysql.com/doc/refman/8.4/en/example-auto-increment.html">https://dev.mysql.com/doc/refman/8.4/en/example-auto-increment.html</a></li>
 * </ul>
 */
public final class MySqlColumnTypes implements ColumnTypes {
    /** Singleton instance for MySQL column types. */
    public static final MySqlColumnTypes INSTANCE = new MySqlColumnTypes();

    private MySqlColumnTypes() {
    }

    @Override
    public @Untainted String booleanType() {
        return "BOOLEAN";
    }

    @Override
    public @Untainted String booleanLiteral(boolean value) {
        return value ? "TRUE" : "FALSE";
    }

    @Override
    public @Untainted String timestampType() {
        return "DATETIME(3)";
    }

    @Override
    public @Untainted String longTextType() {
        return "LONGTEXT";
    }

    @Override
    public @Untainted String textType(int characters) {
        if (characters < 1) {
            throw new IllegalArgumentException("characters must be at least 1: " + characters);
        }
        return new StringBuilder("VARCHAR(").append(characters).append(')').toString();
    }

    @Override
    public @Untainted String identityClause() {
        return "AUTO_INCREMENT";
    }
}
