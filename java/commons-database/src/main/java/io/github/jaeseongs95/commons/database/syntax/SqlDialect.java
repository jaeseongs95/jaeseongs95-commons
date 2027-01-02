// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jdbc.core.dialect.JdbcDialect;

/**
 * The query dialect of one database product: Spring Data JDBC's dialect of the product, which renders the repositories' derived queries, widened by what hand-written SQL needs.
 * One object serves both, so a derived query and a hand-written one never spell the same thing two ways. The defaults are the ANSI forms; a product's class overrides only what its
 * product does not take. Each product's class extends Spring's {@code Jdbc<Product>Dialect} and overrides {@link #limit()} with {@link RowLimitClause}.
 */
public interface SqlDialect extends JdbcDialect {
    /** The parts of a {@code TIMESTAMP} column that {@link #timeField} takes out. */
    enum TimeField {
        /** Calendar year. */
        YEAR,
        /** Month of year (1-12). */
        MONTH,
        /** Day of month (1-31). */
        DAY,
        /** Hour of day (0-23). */
        HOUR,
        /** Minute of hour (0-59). */
        MINUTE
    }

    /**
     * The clause that limits the rows of a query to {@code parameter}, a JDBC placeholder or a whole number's digits (never a value from a caller). ANSI: {@code FETCH FIRST n ROWS ONLY}.
     *
     * @param parameter a JDBC placeholder or integer literal for the row limit
     * @return the row-limit SQL clause
     */
    default @Untainted String rowLimit(@Untainted String parameter) {
        return "FETCH FIRST " + parameter + " ROWS ONLY";
    }

    /**
     * {@code sql} with {@link #rowLimit} appended, checked: {@code parameter} is a JDBC placeholder ({@code ?} or {@code :name}) or a positive whole number of at most nine digits, and the
     * query orders its rows itself. A limit without an order gives rows that differ from one run to the next.
     *
     * @param sql fixed SQL of a query with an {@code ORDER BY} of its own (one inside parentheses or a literal does not count)
     * @param parameter the row limit: {@code ?}, {@code :name} or digits
     * @return the limited query
     * @throws IllegalArgumentException if the parameter has another shape or the query has no {@code ORDER BY}
     */
    default @Untainted String applyLimit(@Untainted String sql, @Untainted String parameter) {
        RowLimitShape.requireParameter(parameter);
        RowLimitShape.requireOrdered(sql);
        return sql + " " + rowLimit(parameter);
    }

    /**
     * {@code select} limited to any {@code parameter} of its rows, for work in pieces where it does not matter which rows are taken (deleting old rows): no {@code ORDER BY}
     * is asked for, and one is added where the product's limit cannot stand without it ({@link #limitNeedsOrder}). A limit whose rows matter is {@link #applyLimit}.
     *
     * @param select fixed SQL of a query without a row limit
     * @param parameter the row limit: {@code ?}, {@code :name} or digits
     * @return the limited query
     * @throws IllegalArgumentException if the parameter has another shape
     */
    default @Untainted String anyRowsLimit(@Untainted String select, @Untainted String parameter) {
        RowLimitShape.requireParameter(parameter);
        @Untainted String query = limitNeedsOrder() && RowLimitShape.unordered(select) ? select + " ORDER BY (SELECT NULL)" : select;
        return query + " " + rowLimit(parameter);
    }

    /**
     * Whether {@link #rowLimit} is a part of the {@code ORDER BY} clause, so that it cannot follow a query without one.
     *
     * @return {@code true} for SQL Server's {@code OFFSET ... FETCH}
     */
    default boolean limitNeedsOrder() {
        return false;
    }

    /**
     * Whether {@code LIKE} reads {@code [} as the start of a set of characters, so that a literal one has to be escaped.
     *
     * @return {@code true} for SQL Server
     */
    default boolean likeReadsBrackets() {
        return false;
    }

    /**
     * A statement that brings the planner's statistics of a table up to date, for use after a large write in the same transaction.
     *
     * @param table the table, fixed SQL
     * @return the statement, or empty where this library knows none that the product runs inside a transaction
     */
    default Optional<@Untainted String> statisticsRefresh(@Untainted String table) {
        return Optional.empty();
    }

    /**
     * The clause that skips {@code parameter} rows, placed before {@link #rowLimit}. ANSI: {@code OFFSET n ROWS}.
     *
     * @param parameter a JDBC placeholder or integer literal for the row offset
     * @return the row-offset SQL clause
     */
    default @Untainted String rowOffset(@Untainted String parameter) {
        return "OFFSET " + parameter + " ROWS";
    }

    /**
     * The clause that skips {@code offset} rows and reads at most {@code limit}; each is a named placeholder or a whole number's digits, not a positional {@code ?}: the products
     * write the two in different orders (ANSI the offset, then the limit; MySQL and MariaDB the limit first), so the order of positional parameters would differ with the product.
     *
     * @param limit named placeholder or integer literal for the row limit
     * @param offset named placeholder or integer literal for the row offset
     * @return the combined offset/limit SQL clause
     * @throws IllegalArgumentException if {@code limit} or {@code offset} is {@code null} or positional {@code "?"}
     */
    default @Untainted String rowLimitOffset(@Untainted String limit, @Untainted String offset) {
        rejectPositional(limit, offset);
        return rowOffset(offset) + " " + rowLimit(limit);
    }

    /**
     * Rejects positional {@code "?"} placeholders (or {@code null}) in {@link #rowLimitOffset(String, String)}.
     *
     * @param limit the limit placeholder or literal
     * @param offset the offset placeholder or literal
     * @throws IllegalArgumentException if either argument is {@code null} or {@code "?"}
     */
    static void rejectPositional(@Nullable String limit, @Nullable String offset) {
        if (limit == null || offset == null) {
            throw new IllegalArgumentException("limit and offset must not be null.");
        }
        if ("?".equals(limit.strip()) || "?".equals(offset.strip())) {
            throw new IllegalArgumentException(
                    "rowLimitOffset does not accept positional '?' placeholders because parameter order differs across dialects; use named placeholders or integer literals.");
        }
    }

    /**
     * A query of one table whose rows stay locked for writing until the transaction ends; all arguments are fixed SQL, {@code rest} is the {@code WHERE} clause and, when more than one row
     * is read, the {@code ORDER BY} that gives the order of the locks. ANSI: {@code FOR UPDATE} after the query.
     *
     * @param columns the fixed SQL projection list
     * @param table the fixed SQL table name
     * @param rest the fixed SQL {@code WHERE} and optional {@code ORDER BY} clauses
     * @return the row-locking {@code SELECT} SQL statement
     */
    default @Untainted String lockedSelect(@Untainted String columns, @Untainted String table, @Untainted String rest) {
        return "SELECT " + columns + " FROM " + table + " " + rest + " FOR UPDATE";
    }

    /**
     * The expression of one part of a {@code TIMESTAMP} column, a whole number; the column is fixed SQL. ANSI: {@code EXTRACT(part FROM column)}.
     *
     * @param field the timestamp field to extract
     * @param column the fixed SQL timestamp column expression
     * @return the SQL extraction expression
     */
    default @Untainted String timeField(TimeField field, @Untainted String column) {
        @Untainted String part = switch (field) {
            case YEAR -> "YEAR";
            case MONTH -> "MONTH";
            case DAY -> "DAY";
            case HOUR -> "HOUR";
            case MINUTE -> "MINUTE";
        };
        return "EXTRACT(" + part + " FROM " + column + ")";
    }

    /**
     * Target SQL type name for {@code CAST(... AS <type>)} when converting to a 16-bit signed
     * integer. ANSI default: {@code SMALLINT}.
     *
     * @return the target smallint cast type
     */
    default @Untainted String castSmallintType() {
        return "SMALLINT";
    }

    /**
     * Target SQL type name for {@code CAST(... AS <type>)} when converting to a 32-bit signed
     * integer. ANSI default: {@code INTEGER}.
     *
     * @return the target integer cast type
     */
    default @Untainted String castIntegerType() {
        return "INTEGER";
    }

    /**
     * Target SQL type name for {@code CAST(... AS <type>)} when converting to a 64-bit signed
     * integer. ANSI default: {@code BIGINT}.
     *
     * @return the target bigint cast type
     */
    default @Untainted String castBigintType() {
        return "BIGINT";
    }

    /**
     * Target SQL type name for {@code CAST(... AS <type>)} when converting to a fixed-point
     * decimal. ANSI default: {@code DECIMAL(precision, scale)}.
     *
     * @param precision total decimal digits (must be at least 1)
     * @param scale fractional decimal digits (must satisfy {@code 0 <= scale <= precision})
     * @return the target decimal cast type
     * @throws IllegalArgumentException if {@code precision < 1}, {@code scale < 0}, or
     *     {@code scale > precision}
     */
    default @Untainted String castDecimalType(@Untainted int precision, @Untainted int scale) {
        ColumnTypes.requireDecimalPrecisionAndScale(precision, scale);
        return "DECIMAL(" + precision + ", " + scale + ")";
    }

    /**
     * Emits a cast of {@code emitExpr} to a calendar {@code DATE} without time of day. ANSI
     * default: {@code CAST(<expr> AS DATE)}.
     *
     * @param sink the SQL fragment sink
     * @param emitExpr callback that emits the source expression
     * @throws NullPointerException if {@code sink} or {@code emitExpr} is {@code null}
     */
    default void emitCastToDate(SqlFragmentSink sink, Runnable emitExpr) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitExpr, "emitExpr");
        sink.text("CAST(");
        emitExpr.run();
        sink.text(" AS DATE)");
    }

    /**
     * Target SQL type name for {@code CAST(... AS <type>)} when converting to a variable-length
     * character string of non-truncating buffer size {@code length}. Callers must stay within the
     * target engine's physical limits (for example Oracle 4000 bytes, SQL Server
     * {@code NVARCHAR(<length>)} with {@code length <= 4000}, Db2 8168 {@code CODEUNITS32}). Note
     * that SQL Server ({@code NVARCHAR(n)}) and H2 measure {@code VARCHAR(n)} cast lengths in
     * UTF-16 code units rather than Unicode code points. ANSI default: {@code VARCHAR(<length>)}.
     *
     * @param length positive character buffer length
     * @return the target character cast type
     * @throws IllegalArgumentException if {@code length < 1}
     */
    default @Untainted String castVarcharType(@Untainted int length) {
        if (length < 1) {
            throw new IllegalArgumentException("length must be at least 1.");
        }
        return "VARCHAR(" + length + ")";
    }

    /**
     * Target SQL type name for {@code CAST(... AS <type>)} when converting to a timestamp. ANSI
     * default: {@code TIMESTAMP}.
     *
     * @return the target timestamp cast type
     */
    default @Untainted String castTimestampType() {
        return "TIMESTAMP";
    }

    /**
     * Formats an ANSI date literal for a validated {@code YYYY-MM-DD} string. ANSI default:
     * {@code DATE '<value>'}.
     *
     * @param isoDate the strict ANSI date string
     * @return the formatted SQL date literal
     * @throws IllegalArgumentException if {@code isoDate} is {@code null}, malformed, uses year
     *     {@code 0000}, or is not a valid calendar date
     */
    default @Untainted String dateLiteral(@Untainted String isoDate) {
        return "DATE '" + validateIsoDate(isoDate) + "'";
    }

    /**
     * Validates that {@code isoDate} strictly matches {@code YYYY-MM-DD} and represents a real
     * calendar date in years {@code 0001} through {@code 9999} (year {@code 0000} is rejected).
     * Note that MySQL and MariaDB document {@code DATE} minimum value {@code 1000-01-01}; callers
     * targeting those engines should keep date literals in {@code 1000-01-01..9999-12-31} for
     * cross-engine execution. The raw input is never echoed in the exception message or attached
     * as a cause.
     *
     * @param isoDate the candidate date text
     * @return the validated date text
     * @throws IllegalArgumentException if {@code isoDate} is {@code null}, malformed, uses year
     *     {@code 0000}, or is invalid on the calendar
     */
    static @Untainted String validateIsoDate(@Nullable @Untainted String isoDate) {
        if (isoDate == null || !matchesIsoDateFormat(isoDate)) {
            throw new IllegalArgumentException("Invalid ANSI date literal.");
        }
        try {
            LocalDate parsed = LocalDate.parse(isoDate, IsoTimestamps.DATE);
            if (parsed.getYear() < 1) {
                throw new IllegalArgumentException("Invalid ANSI date literal.");
            }
        } catch (DateTimeParseException _) {
            throw new IllegalArgumentException("Invalid ANSI date literal.");
        }
        return isoDate;
    }

    private static boolean matchesIsoDateFormat(String s) {
        if (s.length() != 10) {
            return false;
        }
        for (int i = 0; i < 10; i++) {
            char c = s.charAt(i);
            boolean ok = switch (i) {
                case 4, 7 -> c == '-';
                default -> c >= '0' && c <= '9';
            };
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * Formats an ANSI timestamp literal for a validated {@code YYYY-MM-DD HH:MM:SS} or
     * {@code YYYY-MM-DD HH:MM:SS.SSS} string. ANSI default: {@code TIMESTAMP '<value>'}.
     *
     * @param isoTimestamp the strict ANSI timestamp string
     * @return the formatted SQL timestamp literal
     * @throws IllegalArgumentException if {@code isoTimestamp} is {@code null}, malformed, or not
     *     a valid calendar date/time
     */
    default @Untainted String timestampLiteral(@Untainted String isoTimestamp) {
        return "TIMESTAMP '" + validateIsoTimestamp(isoTimestamp) + "'";
    }

    /**
     * Validates that {@code isoTimestamp} strictly matches {@code YYYY-MM-DD HH:MM:SS} or
     * {@code YYYY-MM-DD HH:MM:SS.SSS} and represents a real calendar date and time in years
     * {@code 0001} through {@code 9999} (year {@code 0000} is rejected). Note that MySQL and
     * MariaDB document {@code DATETIME} minimum year {@code 1000}; callers targeting those
     * engines should keep literal timestamps in {@code 1000..9999} for cross-engine execution.
     * The raw input is never echoed in the exception message or attached as a cause.
     *
     * @param isoTimestamp the candidate timestamp text
     * @return the validated timestamp text
     * @throws IllegalArgumentException if {@code isoTimestamp} is {@code null}, malformed,
     *     uses year {@code 0000}, or is invalid on the calendar
     */
    static @Untainted String validateIsoTimestamp(@Nullable @Untainted String isoTimestamp) {
        if (isoTimestamp == null || !matchesIsoTimestampFormat(isoTimestamp)) {
            throw new IllegalArgumentException("Invalid ANSI timestamp literal.");
        }
        try {
            LocalDateTime parsed = LocalDateTime.parse(
                    isoTimestamp,
                    isoTimestamp.length() == 19 ? IsoTimestamps.SECONDS : IsoTimestamps.MILLIS);
            if (parsed.getYear() < 1) {
                throw new IllegalArgumentException("Invalid ANSI timestamp literal.");
            }
        } catch (DateTimeParseException _) {
            throw new IllegalArgumentException("Invalid ANSI timestamp literal.");
        }
        return isoTimestamp;
    }

    private static boolean matchesIsoTimestampFormat(String s) {
        int len = s.length();
        if (len != 19 && len != 23) {
            return false;
        }
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            boolean ok = switch (i) {
                case 4, 7 -> c == '-';
                case 10 -> c == ' ';
                case 13, 16 -> c == ':';
                case 19 -> c == '.';
                default -> c >= '0' && c <= '9';
            };
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /**
     * Emits the pagination clause for optional offset and limit callbacks in the target product's
     * required clause and parameter order. ANSI default: {@code OFFSET <offset> ROWS} followed by
     * {@code FETCH FIRST <limit> ROWS ONLY}.
     *
     * @param sink the SQL fragment sink
     * @param emitOffset optional callback that emits the row offset expression, or {@code null}
     * @param emitLimit optional callback that emits the row limit expression, or {@code null}
     * @throws NullPointerException if {@code sink} is {@code null}
     */
    default void emitPagination(SqlFragmentSink sink, @Nullable Runnable emitOffset, @Nullable Runnable emitLimit) {
        Objects.requireNonNull(sink, "sink");
        if (emitOffset != null) {
            sink.text(" OFFSET ");
            emitOffset.run();
            sink.text(" ROWS");
        }
        if (emitLimit != null) {
            sink.text(" FETCH FIRST ");
            emitLimit.run();
            sink.text(" ROWS ONLY");
        }
    }

    /**
     * Emits {@code LIMIT <limit|maxLimit> [OFFSET <offset>]} pagination for dialects where
     * {@code LIMIT} precedes {@code OFFSET} and an unbounded offset requires an explicit maximum
     * row count.
     *
     * @param sink the SQL fragment sink
     * @param emitOffset optional callback that emits the row offset expression, or {@code null}
     * @param emitLimit optional callback that emits the row limit expression, or {@code null}
     * @param maxLimit fixed upper-bound row count emitted when only {@code emitOffset} is provided
     * @throws NullPointerException if {@code sink} or {@code maxLimit} is {@code null}
     */
    static void emitLimitOffsetPagination(SqlFragmentSink sink, @Nullable Runnable emitOffset, @Nullable Runnable emitLimit, @Untainted String maxLimit) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(maxLimit, "maxLimit");
        if (emitLimit == null && emitOffset == null) {
            return;
        }
        sink.text(" LIMIT ");
        if (emitLimit != null) {
            emitLimit.run();
        } else {
            sink.text(maxLimit);
        }
        if (emitOffset != null) {
            sink.text(" OFFSET ");
            emitOffset.run();
        }
    }

    /**
     * Optional table-level locking hint placed immediately after the table name in a {@code FROM}
     * clause (SQL Server).
     *
     * @return the table locking hint, or empty when locking uses a trailing clause
     */
    default Optional<@Untainted String> fromTableLockHint() {
        return Optional.empty();
    }

    /**
     * Optional trailing row-locking clause appended at the end of a {@code SELECT} statement. ANSI
     * default: {@code FOR UPDATE}.
     *
     * @return the trailing row-lock clause, or empty when locking uses a {@code FROM} hint
     */
    default Optional<@Untainted String> trailingRowLockClause() {
        return Optional.of("FOR UPDATE");
    }

    /**
     * Whether the target database supports ANSI {@code NULLS FIRST} / {@code NULLS LAST} clauses in
     * {@code ORDER BY}.
     *
     * @return {@code true} when {@code NULLS FIRST} / {@code NULLS LAST} are supported natively
     */
    default boolean supportsOrderByNullsOrdering() {
        return true;
    }

    /**
     * Optional single-row dummy table required for scalar {@code SELECT} queries without a user
     * table (for example {@code DUAL} on Oracle or {@code SYSIBM.SYSDUMMY1} on Db2).
     *
     * @return the dummy table name, or empty when {@code FROM} may be omitted
     */
    default Optional<@Untainted String> dummyFromTable() {
        return Optional.empty();
    }

    // ---- start-up probes: the product's own spelling of what the start-up checks ask the database

    /**
     * A query with two {@code ?} (the same text twice) for the start-up check that the database keeps UTF-8 text in its variable-length character type: the number of characters the
     * database counts in the cast value, and the cast value itself. See {@code DataSourceFactory} for the judgment. The count catches a database that counts bytes (PostgreSQL's
     * SQL_ASCII); the value catches a type that loses the text (a code page that has no such character turns it into {@code ?}, and the count may still be right). Both must equal
     * the text ({@link #countsCodePoints}).
     *
     * <p>The text of the check holds a character outside the Basic Multilingual Plane (an emoji), which no legacy code page has: a Korean code page (PostgreSQL EUC_KR, Oracle
     * KO16MSWIN949, SQL Server Korean_Wansung, Db2 CP949) holds Korean syllables and would pass a check of Korean alone. The length of the cast is 40: it is counted in bytes on
     * Oracle ({@code VARCHAR2} has BYTE semantics by default), SQL Server (a UTF-8 {@code VARCHAR}) and Db2, where the text is 10 bytes.
     *
     * <p>Each product spells it itself, not a JDBC scalar function escape ({@code {fn CHAR_LENGTH(...)}}): the escape's translation is each driver's own and a driver's
     * documentation of it could not be confirmed for all seven products, and the products differ in more than the function name (a FROM clause, the type name). Where a cast
     * to {@code CHAR(n)} would pad the value (PostgreSQL's value comes back padded), a variable-length type is used.
     *
     * <p>The result is the database's, not the schema's character set, except on MariaDB and MySQL where the cast takes the connection's character set
     * ({@link #schemaCharsetProbe}).
     *
     * @return the two-parameter SQL encoding probe query
     */
    @Untainted String encodingProbe();

    /**
     * Whether the count of {@link #encodingProbe()} is the number of code points of the text.
     *
     * @return {@code true} if the probe count measures Unicode code points
     */
    boolean countsCodePoints();

    /**
     * A query of one column, the local time of the database at the statement, as a {@code TIMESTAMP} without a time zone: the clock that {@code TIMESTAMP} columns written by the database hold.
     *
     * @return the database time probe query
     */
    String databaseTimeProbe();

    /**
     * Connection properties of the product's driver that no JDBC setting stands for; the factory's connections carry them over any property of the same name.
     *
     * @return the properties; none by default
     */
    default Map<String, String> driverProperties() {
        return Map.of();
    }

    /**
     * The query that answers, in one row of one number, the id of the session it runs in.
     *
     * @return the query
     */
    @Untainted String sessionIdQuery();

    /**
     * The query that answers the ids of the sessions that wait for what the session {@code holder} has. No standard names this; the account needs the product's right to read
     * the view.
     *
     * @param holder a session id of {@link #sessionIdQuery}
     * @return the query, one id a row
     */
    @Untainted String blockedSessionsQuery(@Untainted long holder);

    /**
     * How long to rest between two looks of {@link #blockedSessionsQuery}.
     *
     * @return the rest; 10 ms by default, the product's view being live
     */
    default Duration blockedSessionsRest() {
        return Duration.ofMillis(10);
    }

    /**
     * A query that waits for the lock of {@code key}, a lock of the session with no table behind it, and answers 1 in one row once the session holds it. The lock ends with the
     * session.
     *
     * @param key the number that names the lock
     * @return the query, or empty where the product's lock of a name is not used by this library
     */
    default Optional<@Untainted String> sessionLockQuery(@Untainted long key) {
        return Optional.empty();
    }

    /**
     * As {@link #sessionLockQuery} without a wait: answers 1 in one row when the session got the lock, and another value when another session holds it.
     *
     * @param key the number that names the lock
     * @return the query, or empty where the library does not try the lock of a name
     */
    default Optional<@Untainted String> trySessionLockQuery(@Untainted long key) {
        return Optional.empty();
    }

    /**
     * A query that answers, in one row of three numbers, the most connections the account, a second account and the database take ({@code -1} for no limit). Its one parameter is
     * the name of the second account; an account the server does not know, or a {@code null} name, answers {@code NULL} in the second place.
     *
     * @return the query, or empty where the product states no such limit to the account itself
     */
    default Optional<@Untainted String> connectionLimitQuery() {
        return Optional.empty();
    }

    /**
     * Whether a failure of {@link #encodingProbe()} says that the database cannot take the text. ANSI: a data exception, SQLSTATE class 22.
     *
     * @param sqlState the first SQLSTATE of the failure
     * @param errorCode the vendor error code that came with it
     * @return {@code true} when the failure is about the text
     */
    default boolean refusesText(String sqlState, int errorCode) {
        return sqlState.startsWith("22");
    }

    /**
     * Whether {@code Connection.setSchema} of the product's driver changes the schema of unqualified names, with the driver's default settings.
     *
     * @return {@code true} when a connection's schema can be set
     */
    default boolean setsSessionSchema() {
        return true;
    }

    /**
     * Whether the product's driver takes {@code Connection.releaseSavepoint}.
     *
     * @return {@code true} when a savepoint can be released before the transaction ends
     */
    default boolean releasesSavepoints() {
        return true;
    }

    /**
     * One statement that inserts a row and, when a row of the same {@code keys} is there, updates it or leaves it, where the product has one. Its parameters are those of the
     * {@code columns}, in their order. Only a conflict on {@code keys} is taken up; another unique key fails the statement.
     *
     * @param table the table, fixed SQL
     * @param columns the columns of the insert
     * @param keys the columns of the unique key the conflict is on
     * @param replaced the columns an existing row takes from the new one
     * @param incremented the columns of an existing row that go up by one; with {@code replaced} also empty, an existing row is left as it is
     * @return the statement, or empty where the product has none (the caller then inserts under a savepoint)
     */
    default Optional<@Untainted String> insertOnConflict(@Untainted String table, List<@Untainted String> columns, List<@Untainted String> keys, List<@Untainted String> replaced,
            List<@Untainted String> incremented) {
        return Optional.empty();
    }

    /**
     * A statement that keeps every other transaction from writing to the table until this transaction ends.
     *
     * @param table the table, fixed SQL
     * @return the statement, or empty where the product has no table lock that lasts for the transaction
     */
    default Optional<@Untainted String> lockTableExclusive(@Untainted String table) {
        return Optional.empty();
    }

    /**
     * A query of one column, whose result is not 0 when the database's default collation finds a name equal to the same name in upper case or with an accent.
     *
     * @return the query, or empty where the product's collation is not checked by this library
     */
    default Optional<@Untainted String> inexactDefaultCollationQuery() {
        return Optional.empty();
    }

    /**
     * A query of the columns ({@code table.column}) of the current schema whose collation may find two different texts equal.
     *
     * @return the query, or empty where the product's collation is not checked by this library
     */
    default Optional<@Untainted String> inexactColumnsQuery() {
        return Optional.empty();
    }

    /**
     * A query of one column, the page size in bytes of the database, for the check before the migrations that the database can hold the keys of the tables; empty where the
     * product's keys do not depend on it.
     *
     * @return the page-size probe query, or empty
     */
    default Optional<@Untainted String> pageSizeProbe() {
        return Optional.empty();
    }

    /**
     * A query of the character sets of the schema and the server and the database's own verdict (MariaDB, MySQL); empty where the encoding probe is the whole check.
     *
     * @return the schema character set probe query, or empty
     */
    default @Untainted Optional<@Untainted String> schemaCharsetProbe() {
        return Optional.empty();
    }
}
