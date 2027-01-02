// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.boot.jdbc.DatabaseDriver;

import io.github.jaeseongs95.commons.database.db2.Db2ColumnTypes;
import io.github.jaeseongs95.commons.database.db2.Db2Ddl;
import io.github.jaeseongs95.commons.database.db2.Db2Dialect;
import io.github.jaeseongs95.commons.database.h2.H2ColumnTypes;
import io.github.jaeseongs95.commons.database.h2.H2Ddl;
import io.github.jaeseongs95.commons.database.h2.H2Dialect;
import io.github.jaeseongs95.commons.database.mariadb.MariaDbColumnTypes;
import io.github.jaeseongs95.commons.database.mariadb.MariaDbDdl;
import io.github.jaeseongs95.commons.database.mariadb.MariaDbDialect;
import io.github.jaeseongs95.commons.database.mysql.MySqlColumnTypes;
import io.github.jaeseongs95.commons.database.mysql.MySqlDdl;
import io.github.jaeseongs95.commons.database.mysql.MySqlDialect;
import io.github.jaeseongs95.commons.database.oracle.OracleColumnTypes;
import io.github.jaeseongs95.commons.database.oracle.OracleDdl;
import io.github.jaeseongs95.commons.database.oracle.OracleDialect;
import io.github.jaeseongs95.commons.database.postgres.PostgresColumnTypes;
import io.github.jaeseongs95.commons.database.postgres.PostgresDdl;
import io.github.jaeseongs95.commons.database.postgres.PostgresDialect;
import io.github.jaeseongs95.commons.database.sqlserver.SqlServerColumnTypes;
import io.github.jaeseongs95.commons.database.sqlserver.SqlServerDdl;
import io.github.jaeseongs95.commons.database.sqlserver.SqlServerDialect;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;
import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * The database products this library writes SQL for. The SQL is ANSI SQL; where a product does not take an ANSI form, the product's own spelling lives in the three parts
 * this enum hands out, each in the product's own package: the query dialect ({@link SqlDialect}), the column types ({@link ColumnTypes}) and the DDL ({@link DdlSyntax}). No other
 * class names a product's spelling. A product is added by its package and one constant here.
 */
public enum DatabaseProduct implements SqlTarget {
    /** H2 Database Engine (2.2+). */
    H2,
    /** PostgreSQL (15+). */
    POSTGRESQL,
    /** Oracle Database (12.2+). */
    ORACLE,
    /** IBM Db2 for Linux, UNIX and Windows (11.5+). */
    DB2,
    /** Microsoft SQL Server (2019+). */
    SQLSERVER,
    /** MariaDB (10.11 LTS+). */
    MARIADB,
    /** MySQL (8.0+). */
    MYSQL;

    /**
     * The oldest server version of the product that this library's SQL is written for.
     *
     * @return the major and minor version
     */
    public Runtime.Version minimumVersion() {
        return Runtime.Version.parse(switch (this) {
            case H2 -> "2.2";
            case POSTGRESQL, SQLSERVER -> "15";
            case ORACLE -> "12.2";
            case DB2 -> "11.5";
            case MARIADB -> "10.11";
            case MYSQL -> "8";
        });
    }

    /**
     * The query dialect of the product with the product's default quoting of identifiers. It is for SQL written by hand where no connection is at hand (the migration
     * runner, the start-up probes); the dialect of the connected database itself, which also renders Spring Data JDBC's queries, is {@link ConnectedDialect#dialect()}.
     *
     * @return the product's default {@link SqlDialect}
     */
    @Override
    public SqlDialect dialect() {
        return switch (this) {
            case H2 -> H2Dialect.INSTANCE;
            case POSTGRESQL -> PostgresDialect.INSTANCE;
            case ORACLE -> OracleDialect.INSTANCE;
            case DB2 -> Db2Dialect.INSTANCE;
            case SQLSERVER -> SqlServerDialect.INSTANCE;
            case MARIADB -> MariaDbDialect.INSTANCE;
            case MYSQL -> MySqlDialect.INSTANCE;
        };
    }

    /**
     * The names of the column types the migration scripts declare, as the product spells them.
     *
     * @return the product's {@link ColumnTypes}
     */
    @Override
    public ColumnTypes columnTypes() {
        return switch (this) {
            case H2 -> H2ColumnTypes.INSTANCE;
            case POSTGRESQL -> PostgresColumnTypes.INSTANCE;
            case ORACLE -> OracleColumnTypes.INSTANCE;
            case DB2 -> Db2ColumnTypes.INSTANCE;
            case SQLSERVER -> SqlServerColumnTypes.INSTANCE;
            case MARIADB -> MariaDbColumnTypes.INSTANCE;
            case MYSQL -> MySqlColumnTypes.INSTANCE;
        };
    }

    /**
     * The DDL statements and catalog queries of the migration runner and of the database dump, as the product spells them.
     *
     * @return the product's {@link DdlSyntax}
     */
    @Override
    public DdlSyntax ddl() {
        return switch (this) {
            case H2 -> H2Ddl.INSTANCE;
            case POSTGRESQL -> PostgresDdl.INSTANCE;
            case ORACLE -> OracleDdl.INSTANCE;
            case DB2 -> Db2Ddl.INSTANCE;
            case SQLSERVER -> SqlServerDdl.INSTANCE;
            case MARIADB -> MariaDbDdl.INSTANCE;
            case MYSQL -> MySqlDdl.INSTANCE;
        };
    }

    @Override
    public Optional<String> overrideKey() {
        return Optional.of(name().toLowerCase(Locale.ROOT));
    }

    static DatabaseProduct of(DatabaseDriver driver) {
        return switch (driver) {
            case H2 -> H2;
            case POSTGRESQL -> POSTGRESQL;
            case ORACLE -> ORACLE;
            case DB2 -> DB2;
            case SQLSERVER -> SQLSERVER;
            case MARIADB -> MARIADB;
            case MYSQL -> MYSQL;
            default -> throw new DatabaseException(DatabaseFailure.UNSUPPORTED_DATABASE_PRODUCT, "Unsupported database: " + driver);
        };
    }

    /**
     * The product a JDBC URL names (no connection is made); throws {@link DatabaseException} with {@link DatabaseFailure#UNSUPPORTED_DATABASE_PRODUCT} for one this library has no SQL for.
     *
     * @param jdbcUrl the JDBC URL to inspect
     * @return the matching {@link DatabaseProduct}
     */
    public static DatabaseProduct ofJdbcUrl(String jdbcUrl) {
        return of(DatabaseDriver.fromJdbcUrl(jdbcUrl));
    }

    /**
     * The product a connection reports ({@code DatabaseMetaData.getDatabaseProductName()}); throws {@link DatabaseException} with {@link DatabaseFailure#UNSUPPORTED_DATABASE_PRODUCT} for one this library has no SQL for.
     *
     * @param productName the database product name reported by JDBC metadata
     * @return the matching {@link DatabaseProduct}
     */
    public static DatabaseProduct ofProductName(String productName) {
        return of(DatabaseDriver.fromProductName(productName));
    }

    /**
     * Checks the configured URL against the product of the connection before the pool is made ready.
     *
     * @param jdbcUrl the configured JDBC URL
     * @param productName the database product name reported by the connection
     */
    public static void requireSame(String jdbcUrl, String productName) {
        DatabaseProduct configured = ofJdbcUrl(jdbcUrl);
        DatabaseProduct actual = ofProductName(productName);
        if (configured != actual) {
            throw new DatabaseException(DatabaseFailure.DATABASE_PRODUCT_MISMATCH, null, DatabaseException.Effect.NONE,
                    "Configured database " + configured + " does not match connected product " + actual, null, Map.of("expected", configured.name(), "actual", productName));
        }
    }
}
