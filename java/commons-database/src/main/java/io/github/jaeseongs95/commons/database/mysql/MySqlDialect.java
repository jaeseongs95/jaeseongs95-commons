// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.mysql;

import java.util.Map;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jdbc.core.dialect.JdbcMySqlDialect;
import org.springframework.data.relational.core.dialect.LimitClause;
import org.springframework.data.relational.core.sql.IdentifierProcessing;

import io.github.jaeseongs95.commons.database.syntax.RowLimitClause;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.syntax.SqlFragmentSink;

/**
 * MySQL's query dialect. The row limit is <a href="https://dev.mysql.com/doc/refman/8.4/en/select.html">LIMIT</a>, which takes a parameter in a prepared statement. Parts of a time:
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/date-and-time-functions.html#function_extract">EXTRACT</a>.
 *
 * <p>Probes: <a href="https://dev.mysql.com/doc/refman/8.4/en/string-functions.html">CHAR_LENGTH</a> counts code points; a cast takes {@code CHAR}, not {@code VARCHAR}, and is not padded.
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/date-and-time-functions.html">LOCALTIMESTAMP</a> is the session's time zone, which is the server's unless one is set.
 *
 * <p>The schema character set probe asks the default character set of the current schema, the server's ({@code character_set_server}) and the database's own verdict: 1 when both are {@code utf8mb4}, else 0
 * (the first two are for the message only). The verdict is {@code LOWER(name) = 'utf8mb4'} for each name inside a {@code CASE}: a character set name is a string, and whether {@code =} on strings ignores
 * case depends on the collation of the operands (<a href="https://dev.mysql.com/doc/refman/8.4/en/case-sensitivity.html">case sensitivity in string searches</a>; a {@code _bin} collation compares
 * case-sensitively and the collation of a system variable's value differs from the column's,
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/charset-collation-coercibility.html">collation coercibility</a>), so the names are folded first.
 * <a href="https://dev.mysql.com/doc/refman/8.4/en/string-functions.html#function_lower">LOWER</a> changes every non-binary string whatever its collation, and a literal has the lowest coercibility, so it
 * takes the collation of the column or variable with no "illegal mix of collations". A name that is NULL makes the condition unknown, and {@code CASE} answers 0 for it. The cast of the encoding probe is in
 * the connection's character set ({@code CAST(... AS CHAR)} with no {@code CHARACTER SET}), so a schema in latin1 with a driver connected as utf8mb4 would pass it, while the tables are made in the schema's
 * own set. A created schema takes the server's set when none is given (<a href="https://dev.mysql.com/doc/refman/8.4/en/charset-database.html">database character set</a>), so both are asked. Only
 * {@code utf8mb4} holds the text: {@code utf8mb3} (and {@code utf8}, its alias) "supports BMP characters only"
 * (<a href="https://dev.mysql.com/doc/refman/8.4/en/charset-unicode-utf8mb3.html">utf8mb3</a>). <a href="https://dev.mysql.com/doc/refman/8.4/en/information-schema-schemata-table.html">SCHEMATA</a>.
 */
public class MySqlDialect extends JdbcMySqlDialect implements SqlDialect {
    /** With the quoting Spring Data's dialect of the product has when none is read from a connection: backticks, lower case. */
    public static final MySqlDialect INSTANCE = new MySqlDialect(IdentifierProcessing.create(new IdentifierProcessing.Quoting("`"), IdentifierProcessing.LetterCasing.LOWER_CASE));

    /**
     * Creates a MySQL dialect with the quoting of identifiers of a connected database.
     *
     * @param identifierProcessing the identifier quoting and letter casing of the connected server
     */
    public MySqlDialect(IdentifierProcessing identifierProcessing) {
        super(identifierProcessing);
    }


    @Override
    public LimitClause limit() {
        return new RowLimitClause(this, super.limit().getClausePosition());
    }

    @Override
    public @Untainted String rowLimit(@Untainted String parameter) {
        return "LIMIT " + parameter;
    }

    /** Rows are skipped without a limit only by a limit of the largest number, as Spring Data's dialect writes it. */
    @Override
    public @Untainted String rowOffset(@Untainted String parameter) {
        return "LIMIT " + parameter + ", 18446744073709551615";
    }

    @Override
    public @Untainted String rowLimitOffset(@Untainted String limit, @Untainted String offset) {
        SqlDialect.rejectPositional(limit, offset);
        return rowLimit(limit) + " OFFSET " + offset;
    }

    /**
     * MySQL {@code CAST} supports only 64-bit {@code SIGNED} integers rather than {@code SMALLINT};
     * callers requiring strict 16-bit range checks must validate bounds in Java.
     */
    @Override
    public @Untainted String castSmallintType() {
        return "SIGNED";
    }

    /**
     * MySQL {@code CAST} supports only 64-bit {@code SIGNED} integers rather than {@code INTEGER};
     * callers requiring strict 32-bit range checks must validate bounds in Java.
     */
    @Override
    public @Untainted String castIntegerType() {
        return "SIGNED";
    }

    @Override
    public @Untainted String castBigintType() {
        return "SIGNED";
    }

    @Override
    public @Untainted String castVarcharType(@Untainted int length) {
        if (length < 1) {
            throw new IllegalArgumentException("length must be at least 1.");
        }
        return "CHAR(" + length + ")";
    }

    @Override
    public @Untainted String castTimestampType() {
        return "DATETIME(3)";
    }

    @Override
    public void emitPagination(SqlFragmentSink sink, @Nullable Runnable emitOffset, @Nullable Runnable emitLimit) {
        SqlDialect.emitLimitOffsetPagination(sink, emitOffset, emitLimit, "18446744073709551615");
    }

    @Override
    public boolean supportsOrderByNullsOrdering() {
        return false;
    }

    @Override
    public @Untainted String encodingProbe() {
        return "SELECT CHAR_LENGTH(CAST(? AS CHAR(40))), CAST(? AS CHAR(40))";
    }

    @Override
    public boolean countsCodePoints() {
        return true;
    }

    @Override
    public String databaseTimeProbe() {
        return "SELECT LOCALTIMESTAMP";
    }

    /** The drivers' default takes a database for a catalog, and then {@code setSchema} does nothing. */
    @Override
    public boolean setsSessionSchema() {
        return false;
    }

    /** ER_TRUNCATED_WRONG_VALUE_FOR_FIELD (1366), a character the column cannot hold, has SQLSTATE HY000 on MySQL. */
    @Override
    public boolean refusesText(String sqlState, int errorCode) {
        return SqlDialect.super.refusesText(sqlState, errorCode) || errorCode == 1366;
    }

    @Override
    public Optional<@Untainted String> schemaCharsetProbe() {
        return Optional.of("SELECT DEFAULT_CHARACTER_SET_NAME, @@character_set_server, "
                + "CASE WHEN LOWER(DEFAULT_CHARACTER_SET_NAME) = 'utf8mb4' AND LOWER(@@character_set_server) = 'utf8mb4' THEN 1 ELSE 0 END "
                + "FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = DATABASE()");
    }

    // Off by default, stated so. The first puts the statement with its values into the message of an exception, the second the server's InnoDB status, which quotes rows.
    @Override
    public Map<String, String> driverProperties() {
        return Map.of("dumpQueriesOnException", "false", "includeInnodbStatusInDeadlockExceptions", "false");
    }

    @Override
    public @Untainted String sessionIdQuery() {
        return "SELECT CONNECTION_ID()";
    }

    // https://dev.mysql.com/doc/refman/8.4/en/locking-functions.html : a lock name is server-wide and at most 64 characters. MariaDB refuses a negative timeout, so the wait
    // without an end is a year.
    @Override
    public Optional<@Untainted String> sessionLockQuery(@Untainted long key) {
        return Optional.of("SELECT GET_LOCK('session-lock:" + Long.toHexString(key) + "', 31536000)");
    }

    // https://dev.mysql.com/doc/refman/8.4/en/performance-schema-data-lock-waits-table.html
    // The holder is found by its transaction, not by BLOCKING_THREAD_ID: a row an INSERT holds by an implicit lock gets its lock structure from the waiter that converts it,
    // so that column names the waiter itself. The holder's own locks of the transaction (its table lock) carry its thread.
    @Override
    public @Untainted String blockedSessionsQuery(@Untainted long holder) {
        return "SELECT DISTINCT r.processlist_id FROM performance_schema.data_lock_waits w "
                + "JOIN performance_schema.threads r ON r.thread_id = w.requesting_thread_id "
                + "JOIN performance_schema.data_locks l ON l.engine_transaction_id = w.blocking_engine_transaction_id "
                + "AND l.lock_type = 'TABLE' "
                + "JOIN performance_schema.threads b ON b.thread_id = l.thread_id "
                + "WHERE b.processlist_id = " + holder + " AND r.thread_id <> b.thread_id" + namedLockWaiters(holder);
    }

    @Override
    public Optional<@Untainted String> trySessionLockQuery(@Untainted long key) {
        return Optional.of("SELECT GET_LOCK('session-lock:" + Long.toHexString(key) + "', 0)");
    }

    /** The sessions that wait for a lock of a name that the holder has: found by the name in the statement of {@link #sessionLockQuery}, which alone shows it. */
    private static @Untainted String namedLockWaiters(@Untainted long holder) {
        return " UNION SELECT id FROM information_schema.processlist WHERE state = 'User lock' AND info LIKE 'SELECT GET!_LOCK(%' ESCAPE '!'"
                + " AND IS_USED_LOCK(SUBSTRING_INDEX(SUBSTRING_INDEX(info, '''', 2), '''', -1)) = " + holder;
    }

    // https://dev.mysql.com/doc/refman/8.4/en/charset-collation-names.html : _ci ignores case, _ai ignores accents.
    @Override
    public Optional<@Untainted String> inexactDefaultCollationQuery() {
        return Optional.of("SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name = DATABASE() AND (default_collation_name LIKE '%!_ci' ESCAPE '!' OR default_collation_name LIKE '%!_ai%' ESCAPE '!')");
    }

    @Override
    public Optional<@Untainted String> inexactColumnsQuery() {
        return Optional.of("SELECT CONCAT(table_name, '.', column_name) FROM information_schema.columns WHERE table_schema = DATABASE() AND (collation_name LIKE '%!_ci' ESCAPE '!' OR collation_name LIKE '%!_ai%' ESCAPE '!') ORDER BY 1");
    }
}
