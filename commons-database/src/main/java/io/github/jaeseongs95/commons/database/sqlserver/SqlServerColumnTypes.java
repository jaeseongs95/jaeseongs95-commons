// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.sqlserver;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;

/**
 * The column types of SQL Server.
 * <ul>
 * <li>A truth value is {@code BIT} with 1 and 0: <a href="https://learn.microsoft.com/en-us/sql/t-sql/data-types/bit-transact-sql">https://learn.microsoft.com/en-us/sql/t-sql/data-types/bit-transact-sql</a></li>
 * <li>Its {@code TIMESTAMP} is a row version and no time; a time is {@code DATETIME2}: <a href="https://learn.microsoft.com/en-us/sql/t-sql/data-types/datetime2-transact-sql">https://learn.microsoft.com/en-us/sql/t-sql/data-types/datetime2-transact-sql</a></li>
 * <li>The number of a {@code VARCHAR} counts bytes. A text a person or an agent writes and the service limits by its characters is an {@code NVARCHAR}, whose number counts
 * UTF-16 units, as {@link String#length()} does; a key column stays a {@code VARCHAR}, because the size of a key is limited in bytes. {@code NVARCHAR(MAX)} is UTF-16
 * whatever the collation: <a href="https://learn.microsoft.com/en-us/sql/t-sql/data-types/nchar-and-nvarchar-transact-sql">https://learn.microsoft.com/en-us/sql/t-sql/data-types/nchar-and-nvarchar-transact-sql</a></li>
 * <li>Identity column (seed and increment 1 when omitted): <a href="https://learn.microsoft.com/en-us/sql/t-sql/statements/create-table-transact-sql-identity-property">https://learn.microsoft.com/en-us/sql/t-sql/statements/create-table-transact-sql-identity-property</a></li>
 * </ul>
 */
public final class SqlServerColumnTypes implements ColumnTypes {
    public static final SqlServerColumnTypes INSTANCE = new SqlServerColumnTypes();

    private SqlServerColumnTypes() {
    }

    @Override
    public String booleanType() {
        return "BIT";
    }

    @Override
    public String booleanLiteral(boolean value) {
        return value ? "1" : "0";
    }

    @Override
    public String timestampType() {
        return "DATETIME2(3)";
    }

    @Override
    public String longTextType() {
        return "NVARCHAR(MAX)";
    }

    @Override
    public String textType(int characters) {
        return "VARCHAR(" + characters + ")";
    }

    @Override
    public String personTextType(int characters) {
        return "NVARCHAR(" + characters + ")";
    }

    @Override
    public String identityClause() {
        return "IDENTITY";
    }
}
