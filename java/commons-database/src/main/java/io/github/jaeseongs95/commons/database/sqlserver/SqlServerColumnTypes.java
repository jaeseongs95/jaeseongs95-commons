// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.sqlserver;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;

/**
 * The column types of SQL Server 2019+.
 *
 * <table>
 * <caption>SQL Server 2019+ column type mappings and physical limits</caption>
 * <thead><tr><th>Method</th><th>SQL Type</th><th>Physical Limits / Notes</th></tr></thead>
 * <tbody>
 * <tr><td>{@code booleanType()}</td><td>{@code BIT}</td><td>{@code 1} / {@code 0}</td></tr>
 * <tr><td>{@code smallintType()}</td><td>{@code SMALLINT}</td><td>16-bit signed</td></tr>
 * <tr><td>{@code integerType()}</td><td>{@code INT}</td><td>32-bit signed</td></tr>
 * <tr><td>{@code bigintType()}</td><td>{@code BIGINT}</td><td>64-bit signed</td></tr>
 * <tr><td>{@code decimalType(p, s)}</td><td>{@code DECIMAL(p, s)}</td><td>Precision 1..38</td></tr>
 * <tr><td>{@code charType(n)}</td><td>{@code CHAR(n)}</td><td>Max 8000 bytes</td></tr>
 * <tr><td>{@code varcharType(n)}</td><td>{@code VARCHAR(n)}</td><td>Max 8000 bytes (UTF-8 collation recommended)</td></tr>
 * <tr><td>{@code nvarcharType(n)}</td><td>{@code NVARCHAR(n)}</td><td>Max 4000 UTF-16 code units</td></tr>
 * <tr><td>{@code clobType()}</td><td>{@code NVARCHAR(MAX)}</td><td>Up to ~2 GB UTF-16</td></tr>
 * <tr><td>{@code dateType()}</td><td>{@code DATE}</td><td>{@code 0001-01-01} to {@code 9999-12-31}</td></tr>
 * <tr><td>{@code timestampType()}</td><td>{@code DATETIME2(3)}</td><td>Millisecond precision ({@code TIMESTAMP} is rowversion)</td></tr>
 * <tr><td>{@code varbinaryType(n)}</td><td>{@code VARBINARY(n)}</td><td>Max 8000 bytes</td></tr>
 * <tr><td>{@code blobType()}</td><td>{@code VARBINARY(MAX)}</td><td>Up to ~2 GB</td></tr>
 * <tr><td>{@code identityClause()}</td><td>{@code IDENTITY}</td><td>Seed and increment 1 when omitted</td></tr>
 * </tbody>
 * </table>
 *
 * <ul>
 * <li>BIT: <a href="https://learn.microsoft.com/en-us/sql/t-sql/data-types/bit-transact-sql">bit</a></li>
 * <li>DATETIME2: <a href="https://learn.microsoft.com/en-us/sql/t-sql/data-types/datetime2-transact-sql">datetime2</a></li>
 * <li>NCHAR/NVARCHAR: <a href="https://learn.microsoft.com/en-us/sql/t-sql/data-types/nchar-and-nvarchar-transact-sql">nchar-and-nvarchar</a></li>
 * <li>IDENTITY: <a href="https://learn.microsoft.com/en-us/sql/t-sql/statements/create-table-transact-sql-identity-property">identity</a></li>
 * </ul>
 */
public final class SqlServerColumnTypes implements ColumnTypes {
    /** Singleton instance for SQL Server column types. */
    public static final SqlServerColumnTypes INSTANCE = new SqlServerColumnTypes();

    private SqlServerColumnTypes() {
    }

    @Override
    public @Untainted String booleanType() {
        return "BIT";
    }

    @Override
    public @Untainted String booleanLiteral(boolean value) {
        return value ? "1" : "0";
    }

    @Override
    public @Untainted String integerType() {
        return "INT";
    }

    @Override
    public @Untainted String nvarcharType(@Untainted int length) {
        ColumnTypes.requirePositiveLength(length);
        return "NVARCHAR(" + length + ")";
    }

    @Override
    public @Untainted String clobType() {
        return "NVARCHAR(MAX)";
    }

    @Override
    public @Untainted String timestampType() {
        return "DATETIME2(3)";
    }

    @Override
    public @Untainted String blobType() {
        return "VARBINARY(MAX)";
    }

    @Override
    public @Untainted String identityClause() {
        return "IDENTITY";
    }
}
