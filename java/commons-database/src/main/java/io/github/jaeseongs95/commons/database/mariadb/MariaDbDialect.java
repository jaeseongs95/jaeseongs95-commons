// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.mariadb;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jdbc.core.dialect.JdbcMariaDbDialect;
import org.springframework.data.relational.core.dialect.LimitClause;
import org.springframework.data.relational.core.sql.IdentifierProcessing;

import io.github.jaeseongs95.commons.database.syntax.RowLimitClause;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.syntax.SqlFragmentSink;

/**
 * MariaDB's query dialect. The row limit is <a href="https://mariadb.com/docs/server/reference/sql-statements/data-manipulation/selecting-data/limit">LIMIT</a>, in every version, as Spring Data's dialect of
 * the product writes it. Parts of a time: <a href="https://mariadb.com/docs/server/reference/sql-functions/date-time-functions/extract">EXTRACT</a>.
 *
 * <p>Probes: <a href="https://mariadb.com/docs/server/reference/sql-functions/string-functions/char_length">CHAR_LENGTH</a>; a cast takes {@code CHAR}, not {@code VARCHAR}, and is not padded.
 * {@code LOCALTIMESTAMP} is the session's time zone, which is the server's unless one is set.
 *
 * <p>The schema character set probe asks the default character set of the current schema, the server's ({@code character_set_server}) and the database's own verdict (1 when both are {@code utf8mb4}),
 * because the cast of the encoding probe is in the connection's character set while the tables are made in the schema's. The names are folded with
 * <a href="https://mariadb.com/docs/server/reference/sql-functions/string-functions/lower">LOWER</a> first, since whether {@code =} ignores case depends on the collation; a NULL name answers 0.
 * Only {@code utf8mb4} holds the text (<a href="https://mariadb.com/docs/server/reference/data-types/string-data-types/character-sets/supported-character-sets-and-collations">character sets</a>);
 * <a href="https://mariadb.com/docs/server/reference/system-tables/information-schema/information-schema-tables/information-schema-schemata-table">SCHEMATA</a>.
 */
public class MariaDbDialect extends JdbcMariaDbDialect implements SqlDialect {
    /** With the quoting Spring Data's dialect of the product has when none is read from a connection: backticks, lower case. */
    public static final MariaDbDialect INSTANCE = new MariaDbDialect(IdentifierProcessing.create(new IdentifierProcessing.Quoting("`"), IdentifierProcessing.LetterCasing.LOWER_CASE));

    /**
     * Creates a MariaDB dialect with the quoting of identifiers of a connected database.
     *
     * @param identifierProcessing the identifier quoting and letter casing of the connected server
     */
    public MariaDbDialect(IdentifierProcessing identifierProcessing) {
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
     * MariaDB {@code CAST} supports only 64-bit {@code SIGNED} integers rather than {@code SMALLINT};
     * callers requiring strict 16-bit range checks must validate bounds in Java.
     */
    @Override
    public @Untainted String castSmallintType() {
        return "SIGNED";
    }

    /**
     * MariaDB {@code CAST} supports only 64-bit {@code SIGNED} integers rather than {@code INTEGER};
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

    // https://mariadb.com/kb/en/information-schema-innodb_lock_waits-table/
    @Override
    public @Untainted String blockedSessionsQuery(@Untainted long holder) {
        return "SELECT DISTINCT r.trx_mysql_thread_id FROM information_schema.innodb_lock_waits w "
                + "JOIN information_schema.innodb_trx r ON r.trx_id = w.requesting_trx_id JOIN information_schema.innodb_trx b ON b.trx_id = w.blocking_trx_id "
                + "WHERE b.trx_mysql_thread_id = " + holder + namedLockWaiters(holder);
    }

    // MariaDB answers from InnoDB's cache of its transactions and locks, which it fills anew only when it has not been read for 0.1 s (storage/innobase/trx/trx0i_s.cc:
    // can_cache_be_updated, CACHE_MIN_IDLE_TIME_NS; every read sets last_read), so looks closer than that would see the first answer for ever.
    @Override
    public Duration blockedSessionsRest() {
        return Duration.ofMillis(150);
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

    // https://mariadb.com/kb/en/supported-character-sets-and-collations/ : the names say _ci (case) and _ai (accents) where they do not tell them apart.
    @Override
    public Optional<@Untainted String> inexactDefaultCollationQuery() {
        return Optional.of("SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name = DATABASE() AND (default_collation_name LIKE '%!_ci' ESCAPE '!' OR default_collation_name LIKE '%!_ai%' ESCAPE '!')");
    }

    @Override
    public Optional<@Untainted String> inexactColumnsQuery() {
        return Optional.of("SELECT CONCAT(table_name, '.', column_name) FROM information_schema.columns WHERE table_schema = DATABASE() AND (collation_name LIKE '%!_ci' ESCAPE '!' OR collation_name LIKE '%!_ai%' ESCAPE '!') ORDER BY 1");
    }
}
