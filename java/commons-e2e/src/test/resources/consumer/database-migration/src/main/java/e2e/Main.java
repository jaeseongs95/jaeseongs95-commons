// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package e2e;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import io.github.jaeseongs95.commons.base.Timestamps;
import io.github.jaeseongs95.commons.database.ConnectedDialect;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.query.CommonSql;
import io.github.jaeseongs95.commons.database.query.CompiledQuery;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypeOverrides;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.migration.HistoryMigrator;
import io.github.jaeseongs95.commons.migration.MigrationOptions;
import io.github.jaeseongs95.commons.migration.MigrationScript;
import io.github.jaeseongs95.commons.migration.MigrationTarget;
import io.github.jaeseongs95.commons.migration.SchemaMetadata;
import io.github.jaeseongs95.commons.migration.ScriptTranslator;

public final class Main {
    public static void main(String[] args) throws SQLException {
        MigrationTarget target = new MigrationTarget("app", "schema_history", "db/main");
        try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:e2e")) {
            // H2 commits each DDL statement at once, so the run takes a second connection for its lock; the one above keeps the database open.
            DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:e2e");
            HistoryMigrator migrator = new HistoryMigrator(dataSource, new DataSourceTransactionManager(dataSource), Clock.systemUTC(),
                    MigrationOptions.of("the consumer", new Timestamps(ChronoUnit.MICROS)));
            List<MigrationScript> scripts = MigrationScript.load(new PathMatchingResourcePatternResolver(), target.location());
            System.out.println("e2e.applied=" + migrator.migrate(target, scripts).size());
            System.out.println("e2e.applied.again=" + migrator.migrate(target, scripts).size());
            try (Statement statement = connection.createStatement()) {
                try (ResultSet history = statement.executeQuery("SELECT version, attempt, script, outcome FROM app.schema_history ORDER BY version, attempt")) {
                    while (history.next()) {
                        System.out.println("e2e.history=" + history.getLong(1) + " " + history.getInt(2) + " " + history.getString(3) + " " + history.getString(4));
                    }
                }
                statement.executeUpdate("INSERT INTO app.note (id, body) VALUES (1, 'migrated')");
                try (ResultSet note = statement.executeQuery("SELECT body FROM app.note WHERE id = 1")) {
                    note.next();
                    System.out.println("e2e.note=" + note.getString(1));
                }

                DdlSyntax ddl = DatabaseProduct.H2.ddl();
                connection.setSchema("APP");
                SchemaMetadata current = SchemaMetadata.forCurrentSchema(connection, ddl);
                System.out.println("e2e.index.migrated=" + current.hasIndex("note", "note_mig_ix"));

                DdlSyntax.IndexDefinition index = new DdlSyntax.IndexDefinition(
                        "app", "note", "note_body_ix",
                        List.of(new DdlSyntax.IndexColumn("body", DdlSyntax.SortDirection.DESC)),
                        false);
                statement.execute(ddl.createIndex(index));
                SchemaMetadata metadata = new SchemaMetadata(connection, "app", ddl);
                System.out.println("e2e.index.created=" + metadata.hasIndex("note", "note_body_ix"));

                ConnectedDialect connected = new ConnectedDialect(new SingleConnectionDataSource(connection, true));
                CompiledQuery query = connected.compile("SELECT id, body FROM app.note WHERE id = :id ORDER BY id ASC");
                Object[] parameters = query.bind(Map.of("id", 1L));
                try (PreparedStatement prepared = connection.prepareStatement(query.sql())) {
                    for (int i = 0; i < parameters.length; i++) {
                        prepared.setObject(i + 1, parameters[i]);
                    }
                    try (ResultSet found = prepared.executeQuery()) {
                        found.next();
                        System.out.println("e2e.commonSql.body=" + found.getString(2));
                    }
                }

                boolean refused = false;
                boolean leaked = false;
                try {
                    connected.compile("SELECT SECRET_MARKER FROM app.note; DROP TABLE app.note");
                } catch (IllegalArgumentException expected) {
                    refused = true;
                    leaked = expected.getMessage().contains("SECRET_MARKER");
                }
                System.out.println("e2e.commonSql.refused=" + refused);
                System.out.println("e2e.commonSql.leaked=" + leaked);

                CompiledQuery oraclePos = CommonSql.compile(DatabaseProduct.ORACLE, "SELECT POSITION(:a IN :b)");
                System.out.println("e2e.oracle.pos=" + oraclePos.sql() + "|" + oraclePos.bindOrder());

                CompiledQuery sqlServerPaged = CommonSql.compile(
                        DatabaseProduct.SQLSERVER,
                        "SELECT id FROM app.note ORDER BY id ASC OFFSET :off ROWS FETCH FIRST :lim ROWS ONLY");
                System.out.println("e2e.sqlserver.paged=" + sqlServerPaged.sql());

                CompiledQuery dateAndCast = CommonSql.compile(
                        DatabaseProduct.SQLSERVER,
                        "SELECT CAST(id AS INTEGER), CAST(id AS DECIMAL(10, 2)), DATE '2026-12-31' FROM app.note WHERE id = 1");
                System.out.println("e2e.sqlserver.dateCast=" + dateAndCast.sql());

                CompiledQuery oracleTsDateCast = CommonSql.compile(
                        DatabaseProduct.ORACLE,
                        "SELECT CAST(TIMESTAMP '2026-12-31 12:34:56' AS DATE)");
                System.out.println("e2e.oracle.dateCast=" + oracleTsDateCast.sql());

                ScriptTranslator translator = new ScriptTranslator(DatabaseProduct.POSTGRESQL);
                System.out.println("e2e.translator=" + translator.translate("CREATE TABLE t (d ${date}, v ${varchar(20)});"));

                ColumnTypeOverrides overrides = new ColumnTypeOverrides(
                        Map.of("date", "DATE"),
                        Map.of("h2", Map.of("varchar", "VARCHAR({length})")));
                ConnectedDialect overridden = new ConnectedDialect(new SingleConnectionDataSource(connection, true), overrides);
                System.out.println("e2e.override.varchar=" + overridden.columnTypes().varcharType(32));

                statement.execute(ddl.dropIndex(new DdlSyntax.IndexRef("app", "note", "note_body_ix")));
                System.out.println("e2e.index.dropped=" + !metadata.hasIndex("note", "note_body_ix"));
            }
        }
    }
}
