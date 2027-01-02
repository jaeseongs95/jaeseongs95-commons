// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.db2;

import java.util.Optional;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.springframework.data.jdbc.core.dialect.JdbcDb2Dialect;
import org.springframework.data.relational.core.dialect.LimitClause;

import io.github.jaeseongs95.commons.database.syntax.RowLimitClause;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;

/**
 * Db2's query dialect.
 *
 * <p>Row limit: <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=design-guidelines-restricting-select-statements">restricting SELECT statements</a>. Parts of a time:
 * <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=functions-extract">EXTRACT</a>.
 *
 * <p>Probes: <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=functions-character-length">CHARACTER_LENGTH</a> with {@code CODEUNITS32} (UTF-32 code units), from {@code SYSIBM.SYSDUMMY1};
 * <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=registers-current-timestamp">CURRENT TIMESTAMP</a> is the clock of the database server.
 * The page size is the {@code PAGESIZE} of the catalog table space {@code SYSCATSPACE} in <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=views-syscattablespaces">SYSCAT.TABLESPACES</a>:
 * it is the default page size the database was made with (<a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=commands-create-database">CREATE DATABASE, PAGESIZE</a>), and that
 * table space cannot be dropped.
 */
public class Db2Dialect extends JdbcDb2Dialect implements SqlDialect {
    /** Singleton instance for the Db2 query dialect. */
    public static final Db2Dialect INSTANCE = new Db2Dialect();

    private Db2Dialect() {
    }


    @Override
    public LimitClause limit() {
        return new RowLimitClause(this, super.limit().getClausePosition());
    }

    /** Db2 keeps the lock of a row that was only read with the <a href="https://www.ibm.com/docs/en/db2/12.1.x?topic=statement-isolation-clause">isolation clause</a>. */
    @Override
    public @Untainted String lockedSelect(@Untainted String columns, @Untainted String table, @Untainted String rest) {
        return "SELECT " + columns + " FROM " + table + " " + rest + " FOR UPDATE WITH RS USE AND KEEP EXCLUSIVE LOCKS";
    }

    @Override
    public @Untainted String castVarcharType(@Untainted int length) {
        if (length < 1) {
            throw new IllegalArgumentException("length must be at least 1.");
        }
        return "VARCHAR(" + length + " CODEUNITS32)";
    }

    @Override
    public Optional<@Untainted String> trailingRowLockClause() {
        return Optional.of("FOR UPDATE WITH RS USE AND KEEP EXCLUSIVE LOCKS");
    }

    @Override
    public Optional<@Untainted String> dummyFromTable() {
        return Optional.of("SYSIBM.SYSDUMMY1");
    }

    @Override
    public @Untainted String encodingProbe() {
        return "SELECT CHARACTER_LENGTH(CAST(? AS VARCHAR(40)) USING CODEUNITS32), CAST(? AS VARCHAR(40)) FROM SYSIBM.SYSDUMMY1";
    }

    /** An index key of Db2 is at most a quarter of the page size, and a new database has 4K pages. */
    @Override
    public Optional<@Untainted String> pageSizeProbe() {
        return Optional.of("SELECT PAGESIZE FROM SYSCAT.TABLESPACES WHERE TBSPACE = 'SYSCATSPACE'");
    }

    @Override
    public boolean countsCodePoints() {
        return true;
    }

    @Override
    public String databaseTimeProbe() {
        return "SELECT CURRENT TIMESTAMP FROM SYSIBM.SYSDUMMY1";
    }

    @Override
    public Optional<@Untainted String> lockTableExclusive(@Untainted String table) {
        return Optional.of("LOCK TABLE " + table + " IN EXCLUSIVE MODE");
    }

    @Override
    public @Untainted String sessionIdQuery() {
        return "VALUES MON_GET_APPLICATION_HANDLE()";
    }

    // https://www.ibm.com/docs/en/db2/11.5?topic=views-mon-lockwaits-administrative-view
    @Override
    public @Untainted String blockedSessionsQuery(@Untainted long holder) {
        return "SELECT DISTINCT req_application_handle FROM sysibmadm.mon_lockwaits WHERE hld_application_handle = " + holder;
    }

    // https://www.ibm.com/docs/en/db2/11.5?topic=collation-unicode-algorithm-based-collations : a literal compares with the database collation; _S1 ignores case and accents, _S2 case.
    @Override
    public Optional<@Untainted String> inexactDefaultCollationQuery() {
        return Optional.of("SELECT COUNT(*) FROM SYSIBM.SYSDUMMY1 WHERE 'name' = 'NAME' OR 'name' = 'náme'");
    }

    @Override
    public Optional<@Untainted String> inexactColumnsQuery() {
        return Optional.of("SELECT RTRIM(tabname) || '.' || colname FROM syscat.columns WHERE tabschema = CURRENT SCHEMA AND (LOCATE('_S1', collationname) > 0 OR LOCATE('_S2', collationname) > 0) ORDER BY 1");
    }
}
