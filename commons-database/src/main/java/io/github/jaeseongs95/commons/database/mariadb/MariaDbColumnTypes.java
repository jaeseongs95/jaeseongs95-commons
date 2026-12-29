// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.mariadb;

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
    public static final MariaDbColumnTypes INSTANCE = new MariaDbColumnTypes();

    private MariaDbColumnTypes() {
    }

    @Override
    public String booleanType() {
        return "BOOLEAN";
    }

    @Override
    public String booleanLiteral(boolean value) {
        return value ? "TRUE" : "FALSE";
    }

    @Override
    public String timestampType() {
        return "DATETIME(3)";
    }

    @Override
    public String longTextType() {
        return "LONGTEXT";
    }

    @Override
    public String textType(int characters) {
        return "VARCHAR(" + characters + ")";
    }

    @Override
    public String identityClause() {
        return "AUTO_INCREMENT";
    }
}
