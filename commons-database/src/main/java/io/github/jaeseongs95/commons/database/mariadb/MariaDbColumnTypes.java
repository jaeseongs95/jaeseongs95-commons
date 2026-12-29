// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.mariadb;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;

/**
 * The column types of MariaDB.
 * <ul>
 * <li>BOOLEAN is a synonym of TINYINT(1), TRUE and FALSE are 1 and 0: <a href="https://mariadb.com/docs/server/reference/data-types/numeric-data-types/boolean">https://mariadb.com/docs/server/reference/data-types/numeric-data-types/boolean</a></li>
 * <li>Its {@code TIMESTAMP} is an instant shown in the session's zone, of a narrow range; {@code DATETIME(3)} keeps the UTC fields the service wrote, to the millisecond:
 * <a href="https://mariadb.com/docs/server/reference/data-types/date-and-time-data-types/datetime">https://mariadb.com/docs/server/reference/data-types/date-and-time-data-types/datetime</a></li>
 * <li>LONGTEXT, 4,294,967,295 bytes, takes no length: <a href="https://mariadb.com/docs/server/reference/data-types/string-data-types/longtext">https://mariadb.com/docs/server/reference/data-types/string-data-types/longtext</a></li>
 * <li>There is no identity column; {@code AUTO_INCREMENT} is the same thing: <a href="https://mariadb.com/docs/server/reference/data-types/auto_increment">https://mariadb.com/docs/server/reference/data-types/auto_increment</a></li>
 * </ul>
 */
public final class MariaDbColumnTypes implements ColumnTypes {
    /** Singleton instance for MariaDB column types. */
    public static final MariaDbColumnTypes INSTANCE = new MariaDbColumnTypes();

    private MariaDbColumnTypes() {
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
