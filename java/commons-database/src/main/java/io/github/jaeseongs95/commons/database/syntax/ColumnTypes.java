// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import org.checkerframework.checker.tainting.qual.Untainted;

/**
 * Canonical column type spellings for one database product across thirteen portable SQL types,
 * plus boolean literals and identity column clauses. {@code TIME} is intentionally excluded because
 * Oracle 12.2+ has no native SQL {@code TIME} data type.
 *
 * <p>Implementations return fixed, documented SQL type spellings. Parameter validation enforces only
 * structural bounds ({@code length >= 1}; {@code precision >= 1 && scale >= 0 && scale <= precision}).
 * Physical engine limits (for example Oracle {@code VARCHAR2} 4000 bytes, SQL Server
 * {@code NVARCHAR(4000)}, or Db2 {@code CHAR(255)} in OCTETS vs {@code VARCHAR(8168 CODEUNITS32)})
 * are documented on each product implementation and enforced by the target DBMS or caller overrides.
 */
public interface ColumnTypes {
    /**
     * A truth value. ANSI: {@code BOOLEAN}.
     *
     * @return the SQL type name for booleans
     */
    @Untainted String booleanType();

    /**
     * A literal of {@link #booleanType()}, for a {@code DEFAULT} or predicate. ANSI: {@code TRUE},
     * {@code FALSE}.
     *
     * @param value the boolean value
     * @return the SQL boolean literal
     */
    @Untainted String booleanLiteral(boolean value);

    /**
     * A 16-bit signed integer. ANSI default: {@code SMALLINT}.
     *
     * @return the SQL 16-bit integer type name
     */
    default @Untainted String smallintType() {
        return "SMALLINT";
    }

    /**
     * A 32-bit signed integer. ANSI default: {@code INTEGER}.
     *
     * @return the SQL 32-bit integer type name
     */
    default @Untainted String integerType() {
        return "INTEGER";
    }

    /**
     * A 64-bit signed integer. ANSI default: {@code BIGINT}.
     *
     * @return the SQL 64-bit integer type name
     */
    default @Untainted String bigintType() {
        return "BIGINT";
    }

    /**
     * An exact fixed-point decimal number. ANSI default: {@code DECIMAL(precision, scale)}.
     *
     * @param precision total decimal digits (must be at least 1)
     * @param scale fractional decimal digits (must satisfy {@code 0 <= scale <= precision})
     * @return the SQL decimal type name
     * @throws IllegalArgumentException if {@code precision < 1}, {@code scale < 0}, or
     *     {@code scale > precision}
     */
    default @Untainted String decimalType(@Untainted int precision, @Untainted int scale) {
        requireDecimalPrecisionAndScale(precision, scale);
        return "DECIMAL(" + precision + ", " + scale + ")";
    }

    /**
     * A fixed-length character string of {@code length} units. ANSI default: {@code CHAR(length)}.
     *
     * @param length the declared length (must be at least 1)
     * @return the SQL fixed-length character type name
     * @throws IllegalArgumentException if {@code length < 1}
     */
    default @Untainted String charType(@Untainted int length) {
        requirePositiveLength(length);
        return "CHAR(" + length + ")";
    }

    /**
     * A variable-length character string of at most {@code length} units. ANSI default:
     * {@code VARCHAR(length)}.
     *
     * @param length the maximum declared length (must be at least 1)
     * @return the SQL variable-length character type name
     * @throws IllegalArgumentException if {@code length < 1}
     */
    default @Untainted String varcharType(@Untainted int length) {
        requirePositiveLength(length);
        return "VARCHAR(" + length + ")";
    }

    /**
     * A variable-length Unicode character string of at most {@code length} units (mapped to
     * {@code NVARCHAR(n)} on SQL Server and to {@link #varcharType(int)} on engines whose standard
     * variable character type is already Unicode).
     *
     * @param length the maximum declared length (must be at least 1)
     * @return the SQL Unicode variable-length character type name
     * @throws IllegalArgumentException if {@code length < 1}
     */
    default @Untainted String nvarcharType(@Untainted int length) {
        return varcharType(length);
    }

    /**
     * An unbounded or maximum-size character large object type.
     *
     * @return the SQL CLOB type name
     */
    @Untainted String clobType();

    /**
     * A calendar date without time of day. ANSI default: {@code DATE}.
     *
     * @return the SQL date type name
     */
    default @Untainted String dateType() {
        return "DATE";
    }

    /**
     * A date and time of day without time zone (callers write UTC fields). ANSI: {@code TIMESTAMP}.
     *
     * @return the SQL timestamp type name
     */
    @Untainted String timestampType();

    /**
     * A variable-length binary string of at most {@code length} bytes. ANSI default:
     * {@code VARBINARY(length)}.
     *
     * @param length the maximum declared length in bytes (must be at least 1)
     * @return the SQL variable-length binary type name
     * @throws IllegalArgumentException if {@code length < 1}
     */
    default @Untainted String varbinaryType(@Untainted int length) {
        requirePositiveLength(length);
        return "VARBINARY(" + length + ")";
    }

    /**
     * An unbounded or maximum-size binary large object type.
     *
     * @return the SQL BLOB type name
     */
    @Untainted String blobType();

    /**
     * What follows the type of a column whose value the database generates. ANSI:
     * {@code GENERATED BY DEFAULT AS IDENTITY}.
     *
     * @return the SQL identity clause
     */
    @Untainted String identityClause();

    /**
     * Validates that a declared length parameter is positive.
     *
     * @param length the declared length
     * @throws IllegalArgumentException if {@code length < 1}
     */
    static void requirePositiveLength(int length) {
        if (length < 1) {
            throw new IllegalArgumentException("length must be at least 1: " + length);
        }
    }

    /**
     * Validates decimal {@code precision} and {@code scale} structural bounds.
     *
     * @param precision total decimal digits (must be at least 1)
     * @param scale fractional decimal digits (must satisfy {@code 0 <= scale <= precision})
     * @throws IllegalArgumentException if bounds are violated
     */
    static void requireDecimalPrecisionAndScale(int precision, int scale) {
        if (precision < 1 || scale < 0 || scale > precision) {
            throw new IllegalArgumentException(
                    "Invalid decimal precision/scale: precision=" + precision + ", scale=" + scale + ".");
        }
    }
}
