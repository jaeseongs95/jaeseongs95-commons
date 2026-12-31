// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.mysql;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;

/**
 * The column types of MySQL 8.0+.
 *
 * <table>
 * <caption>MySQL 8.0+ column type mappings and physical limits</caption>
 * <thead><tr><th>Method</th><th>SQL Type</th><th>Physical Limits / Notes</th></tr></thead>
 * <tbody>
 * <tr><td>{@code booleanType()}</td><td>{@code BOOLEAN}</td><td>Synonym of {@code TINYINT(1)}; {@code TRUE} / {@code FALSE}</td></tr>
 * <tr><td>{@code smallintType()}</td><td>{@code SMALLINT}</td><td>16-bit signed</td></tr>
 * <tr><td>{@code integerType()}</td><td>{@code INTEGER}</td><td>32-bit signed</td></tr>
 * <tr><td>{@code bigintType()}</td><td>{@code BIGINT}</td><td>64-bit signed</td></tr>
 * <tr><td>{@code decimalType(p, s)}</td><td>{@code DECIMAL(p, s)}</td><td>Precision 1..65, scale 0..30</td></tr>
 * <tr><td>{@code charType(n)}</td><td>{@code CHAR(n)}</td><td>Max 255 characters</td></tr>
 * <tr><td>{@code varcharType(n)}</td><td>{@code VARCHAR(n)}</td><td>Subject to 65,535-byte row limit (max ~16,383 {@code utf8mb4} chars)</td></tr>
 * <tr><td>{@code nvarcharType(n)}</td><td>{@code VARCHAR(n)}</td><td>Requires {@code utf8mb4} schema character set</td></tr>
 * <tr><td>{@code clobType()}</td><td>{@code LONGTEXT}</td><td>Up to 4,294,967,295 bytes</td></tr>
 * <tr><td>{@code dateType()}</td><td>{@code DATE}</td><td>Supported range {@code 1000-01-01} to {@code 9999-12-31}</td></tr>
 * <tr><td>{@code timestampType()}</td><td>{@code DATETIME(3)}</td><td>UTC fields without zone; range starts at year {@code 1000}</td></tr>
 * <tr><td>{@code varbinaryType(n)}</td><td>{@code VARBINARY(n)}</td><td>Subject to 65,535-byte row limit</td></tr>
 * <tr><td>{@code blobType()}</td><td>{@code LONGBLOB}</td><td>Up to 4,294,967,295 bytes</td></tr>
 * <tr><td>{@code identityClause()}</td><td>{@code AUTO_INCREMENT}</td><td>MySQL auto-increment attribute</td></tr>
 * </tbody>
 * </table>
 *
 * <ul>
 * <li>Numeric types: <a href="https://dev.mysql.com/doc/refman/8.4/en/numeric-type-syntax.html">numeric-type-syntax</a></li>
 * <li>Datetime types: <a href="https://dev.mysql.com/doc/refman/8.4/en/datetime.html">datetime</a></li>
 * <li>String/binary types: <a href="https://dev.mysql.com/doc/refman/8.4/en/string-type-syntax.html">string-type-syntax</a></li>
 * <li>Auto-increment: <a href="https://dev.mysql.com/doc/refman/8.4/en/example-auto-increment.html">auto-increment</a></li>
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
    public @Untainted String clobType() {
        return "LONGTEXT";
    }

    @Override
    public @Untainted String timestampType() {
        return "DATETIME(3)";
    }

    @Override
    public @Untainted String blobType() {
        return "LONGBLOB";
    }

    @Override
    public @Untainted String identityClause() {
        return "AUTO_INCREMENT";
    }
}
