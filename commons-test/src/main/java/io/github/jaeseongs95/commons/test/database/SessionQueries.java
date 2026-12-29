// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.time.Duration;

import org.checkerframework.checker.tainting.qual.Untainted;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import io.github.jaeseongs95.commons.database.DatabaseProduct;

/**
 * Who waits for whom, asked in each product's own words, because no standard names it. The ids of sessions are the database's own numbers, so they are written into the
 * statements. H2 is asked as PostgreSQL is.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class SessionQueries {
    /** The id of the session the statement runs in. */
    static @Untainted String ownSession(DatabaseProduct product) {
        return switch (product) {
            case POSTGRESQL, H2 -> "SELECT pg_backend_pid()";
            case ORACLE -> "SELECT SYS_CONTEXT('USERENV', 'SID') FROM dual";
            case DB2 -> "VALUES MON_GET_APPLICATION_HANDLE()";
            case SQLSERVER -> "SELECT @@SPID";
            case MYSQL, MARIADB -> "SELECT CONNECTION_ID()";
        };
    }

    /**
     * The rest between two looks at {@link #blockedBy}. MariaDB answers from InnoDB's cache of its transactions and locks, which it fills anew only when it has not been read for
     * 0.1 s (storage/innobase/trx/trx0i_s.cc: can_cache_be_updated, CACHE_MIN_IDLE_TIME_NS; every read sets last_read), so looks closer than that would see the first answer for
     * ever. The other products answer from live views.
     */
    static Duration betweenLooks(DatabaseProduct product) {
        return product == DatabaseProduct.MARIADB ? Duration.ofMillis(150) : Duration.ofMillis(10);
    }

    /** The ids of the sessions that wait for what the session {@code holder} has. */
    static String blockedBy(DatabaseProduct product, long holder) {
        return switch (product) {
            // https://www.postgresql.org/docs/18/functions-info.html : pg_blocking_pids
            case POSTGRESQL, H2 -> "SELECT pid FROM pg_stat_activity WHERE datname = current_database() AND " + holder + " = ANY(pg_blocking_pids(pid))";
            // https://docs.oracle.com/en/database/oracle/oracle-database/23/refrn/V-SESSION.html : BLOCKING_SESSION
            case ORACLE -> "SELECT sid FROM v$session WHERE blocking_session = " + holder;
            // https://www.ibm.com/docs/en/db2/11.5?topic=views-mon-lockwaits-administrative-view
            case DB2 -> "SELECT DISTINCT req_application_handle FROM sysibmadm.mon_lockwaits WHERE hld_application_handle = " + holder;
            // https://learn.microsoft.com/en-us/sql/relational-databases/system-dynamic-management-views/sys-dm-exec-requests-transact-sql
            case SQLSERVER -> "SELECT session_id FROM sys.dm_exec_requests WHERE blocking_session_id = " + holder;
            // https://dev.mysql.com/doc/refman/8.4/en/performance-schema-data-lock-waits-table.html
            // The holder is found by its transaction, not by BLOCKING_THREAD_ID: a row an INSERT holds by an implicit lock gets its lock structure from the waiter that converts it,
            // so that column names the waiter itself. The holder's own locks of the transaction (its table lock) carry its thread.
            case MYSQL -> "SELECT DISTINCT r.processlist_id FROM performance_schema.data_lock_waits w "
                    + "JOIN performance_schema.threads r ON r.thread_id = w.requesting_thread_id "
                    + "JOIN performance_schema.data_locks l ON l.engine_transaction_id = w.blocking_engine_transaction_id "
                    + "AND l.lock_type = 'TABLE' "
                    + "JOIN performance_schema.threads b ON b.thread_id = l.thread_id "
                    + "WHERE b.processlist_id = " + holder + " AND r.thread_id <> b.thread_id";
            // https://mariadb.com/kb/en/information-schema-innodb_lock_waits-table/
            case MARIADB -> "SELECT DISTINCT r.trx_mysql_thread_id FROM information_schema.innodb_lock_waits w "
                    + "JOIN information_schema.innodb_trx r ON r.trx_id = w.requesting_trx_id JOIN information_schema.innodb_trx b ON b.trx_id = w.blocking_trx_id "
                    + "WHERE b.trx_mysql_thread_id = " + holder;
        };
    }
}
