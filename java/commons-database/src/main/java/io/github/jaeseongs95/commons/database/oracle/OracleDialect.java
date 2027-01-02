// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.oracle;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.data.jdbc.core.dialect.JdbcOracleDialect;
import org.springframework.data.relational.core.dialect.LimitClause;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.RowLimitClause;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.syntax.SqlFragmentSink;

/**
 * Oracle's query dialect. It takes the ANSI forms of {@link SqlDialect}.
 *
 * <p>Row limit: <a href="https://docs.oracle.com/en/database/oracle/oracle-database/23/sqlrf/SELECT.html">SELECT</a>. Parts of a time:
 * <a href="https://docs.oracle.com/en/database/oracle/oracle-database/23/sqlrf/EXTRACT-datetime.html">EXTRACT</a> (HOUR and MINUTE need a TIMESTAMP, not a DATE).
 *
 * <p>Probes: <a href="https://docs.oracle.com/en/database/oracle/oracle-database/23/sqlrf/LENGTH.html">LENGTH</a> counts the characters of the database character set; the type is {@code VARCHAR2} and the
 * query has {@code FROM DUAL}, as before 23ai. The time probe is
 * <a href="https://docs.oracle.com/database/122/SQLRF/LOCALTIMESTAMP.htm">LOCALTIMESTAMP</a>, in the session's time zone, which the JDBC driver takes from the client's JVM.
 * Table lock: <a href="https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/LOCK-TABLE.html">LOCK TABLE</a>.
 */
public class OracleDialect extends JdbcOracleDialect implements SqlDialect {
    /** Singleton instance for the Oracle query dialect. */
    public static final OracleDialect INSTANCE = new OracleDialect();

    private OracleDialect() {
    }


    @Override
    public LimitClause limit() {
        return new RowLimitClause(this, super.limit().getClausePosition());
    }

    @Override
    public @Untainted String castSmallintType() {
        return "NUMBER(5)";
    }

    @Override
    public @Untainted String castIntegerType() {
        return "NUMBER(10)";
    }

    @Override
    public @Untainted String castBigintType() {
        return "NUMBER(19)";
    }

    @Override
    public @Untainted String castDecimalType(@Untainted int precision, @Untainted int scale) {
        ColumnTypes.requireDecimalPrecisionAndScale(precision, scale);
        return "NUMBER(" + precision + ", " + scale + ")";
    }

    /** Oracle {@code DATE} retains time-of-day components; {@code TRUNC} strips them to midnight. */
    @Override
    public void emitCastToDate(SqlFragmentSink sink, Runnable emitExpr) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(emitExpr, "emitExpr");
        sink.text("TRUNC(CAST(");
        emitExpr.run();
        sink.text(" AS DATE))");
    }

    @Override
    public @Untainted String castVarcharType(@Untainted int length) {
        if (length < 1) {
            throw new IllegalArgumentException("length must be at least 1.");
        }
        return "VARCHAR2(" + length + " CHAR)";
    }

    @Override
    public Optional<@Untainted String> dummyFromTable() {
        return Optional.of("DUAL");
    }

    @Override
    public @Untainted String encodingProbe() {
        return "SELECT LENGTH(CAST(? AS VARCHAR2(40))), CAST(? AS VARCHAR2(40)) FROM DUAL";
    }

    @Override
    public boolean countsCodePoints() {
        return true;
    }

    // LOCALTIMESTAMP is in the time zone of the session, which the driver takes from the client, so it says nothing of the database
    // (https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/LOCALTIMESTAMP.html). SYSTIMESTAMP is the time of the system the database runs on, with its zone,
    // whatever the session's zone is (https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/SYSTIMESTAMP.html); the cast keeps its local fields.
    @Override
    public String databaseTimeProbe() {
        return "SELECT CAST(SYSTIMESTAMP AS TIMESTAMP) FROM DUAL";
    }

    @Override
    public boolean releasesSavepoints() {
        return false;
    }

    @Override
    public Optional<@Untainted String> lockTableExclusive(@Untainted String table) {
        return Optional.of("LOCK TABLE " + table + " IN EXCLUSIVE MODE");
    }

    // Applies to TCPS only (OracleConnection, CONNECTION_PROPERTY_THIN_SSL_SERVER_DN_MATCH): older drivers leave the match of the server's name off by default.
    @Override
    public Map<String, String> driverProperties() {
        return Map.of("oracle.net.ssl_server_dn_match", "true");
    }

    @Override
    public @Untainted String sessionIdQuery() {
        return "SELECT SYS_CONTEXT('USERENV', 'SID') FROM dual";
    }

    // https://docs.oracle.com/en/database/oracle/oracle-database/23/refrn/V-SESSION.html : BLOCKING_SESSION
    @Override
    public @Untainted String blockedSessionsQuery(@Untainted long holder) {
        return "SELECT sid FROM v$session WHERE blocking_session = " + holder;
    }

    // https://docs.oracle.com/en/database/oracle/oracle-database/19/arpls/DBMS_LOCK.html : REQUEST takes an id from 0 to 1073741823, answers 0 for the lock and 4 when the
    // session has it, and a lock that is not released on commit ends with the session. The account needs EXECUTE on DBMS_LOCK. The function is declared in the query
    // (https://docs.oracle.com/en/database/oracle/oracle-database/23/sqlrf/SELECT.html, plsql_declarations), since its BOOLEAN argument exists in PL/SQL alone.
    @Override
    public Optional<@Untainted String> sessionLockQuery(@Untainted long key) {
        return Optional.of("WITH FUNCTION session_lock RETURN NUMBER IS BEGIN RETURN CASE WHEN DBMS_LOCK.REQUEST(" + Math.floorMod(key, 1_073_741_824L)
                + ", DBMS_LOCK.X_MODE, DBMS_LOCK.MAXWAIT, FALSE) IN (0, 4) THEN 1 ELSE 0 END; END; SELECT session_lock FROM dual");
    }

    // https://docs.oracle.com/en/database/oracle/oracle-database/19/nlspg/linguistic-sorting-and-matching.html : _CI and _AI collations, set for a column, as a schema default or by NLS_SORT with NLS_COMP=LINGUISTIC.
    @Override
    public Optional<@Untainted String> inexactDefaultCollationQuery() {
        return Optional.of("SELECT COUNT(*) FROM dual WHERE EXISTS (SELECT 1 FROM all_users WHERE username = SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') AND REGEXP_LIKE(default_collation, '_(CI|AI)$')) OR EXISTS (SELECT 1 FROM nls_session_parameters c, nls_session_parameters s WHERE c.parameter = 'NLS_COMP' AND c.value = 'LINGUISTIC' AND s.parameter = 'NLS_SORT' AND REGEXP_LIKE(s.value, '_(CI|AI)$'))");
    }

    @Override
    public Optional<@Untainted String> inexactColumnsQuery() {
        return Optional.of("SELECT table_name || '.' || column_name FROM all_tab_columns WHERE owner = SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') AND REGEXP_LIKE(collation, '_(CI|AI)$') ORDER BY 1");
    }
}
