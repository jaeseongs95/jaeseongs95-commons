// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.test.database.DatabaseLease;
import io.github.jaeseongs95.commons.test.database.DatabaseTest;
import io.github.jaeseongs95.commons.test.database.TestSql;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** {@link HistoryMigrator} on the database of the run: translated scripts apply, the history says what happened, and a stopped or a second run does nothing twice. */
@VeridgerKind("MIG")
@DatabaseTest
class HistoryMigratorDatabaseTest {
    private static final String SCHEMA = "commons_test";
    /** Only a failure reaches it. */
    private static final Duration LIMIT = Duration.ofSeconds(120);
    private DatabaseLease lease;
    /** Commits each statement: the test's own statements and reads. */
    private Connection connection;
    private JdbcClient jdbc;

    @BeforeEach
    void connect(DatabaseLease database) throws SQLException {
        lease = database;
        connection = TestSql.connect(database.owner());
        jdbc = JdbcClient.create(new SingleConnectionDataSource(connection, true));
    }

    @AfterEach
    void close() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    private static MigrationTarget target(@Untainted String table) {
        return new MigrationTarget(SCHEMA, table, "db/test");
    }

    private static MigrationScript script(long version, String sql) {
        byte[] bytes = sql.getBytes(StandardCharsets.UTF_8);
        return new MigrationScript(version, "V" + version + "__change.sql", bytes, Digests.sha256Hex(bytes), "");
    }

    /** One run on a connection of its own, as a start-up of an application is: one of the product's pool, which commits nothing by itself. */
    private int run(MigrationTarget target, List<MigrationScript> scripts) throws SQLException {
        try (Connection own = lease.owner().getConnection()) {
            return Migrators.over(Migrators.sharing(own, lease.owner()), Migrators.OPTIONS).migrate(target, scripts).size();
        }
    }

    private List<String> attempts(MigrationTarget target) {
        return jdbc.sql("SELECT version, attempt, outcome FROM " + target.schema() + "." + target.table() + " ORDER BY version, attempt")
                .query((row, _) -> row.getLong(1) + "/" + row.getInt(2) + " " + row.getString(3)).list();
    }

    private Set<String> nullableColumns() throws SQLException {
        var metadata = connection.getMetaData();
        String name = new SchemaMetadata(connection, SCHEMA).stored("mig_full");
        String schema = new SchemaMetadata(connection, SCHEMA).stored(SCHEMA);
        boolean schemas = metadata.supportsSchemasInTableDefinitions();
        Set<String> columns = new java.util.HashSet<>();
        try (var rows = metadata.getColumns(schemas ? connection.getCatalog() : schema, schemas ? SchemaMetadata.pattern(metadata, schema) : null,
                SchemaMetadata.pattern(metadata, name), "%")) {
            while (rows.next()) {
                if (name.equals(rows.getString("TABLE_NAME"))) {
                    String column = rows.getString("COLUMN_NAME").toLowerCase(Locale.ROOT);
                    columns.add(column + (rows.getInt("NULLABLE") == java.sql.DatabaseMetaData.columnNoNulls ? " not null" : " null"));
                }
            }
        }
        return columns;
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0002")
    void translatedScriptsChangeTheTableAndASecondRunAppliesNothing() throws SQLException {
        MigrationTarget target = target("mig_full_history");
        List<MigrationScript> scripts = List.of(
                script(1, """
                        CREATE TABLE commons_test.mig_full (
                            id BIGINT NOT NULL PRIMARY KEY,
                            title ${nvarchar(20)} NOT NULL,
                            flag ${boolean} DEFAULT ${true} NOT NULL,
                            created ${timestamp},
                            note ${clob});
                        CREATE INDEX mig_full_ix ON commons_test.mig_full (title);
                        INSERT INTO commons_test.mig_full (id, title) VALUES (1, 'first');
                        """),
                script(2, """
                        ALTER TABLE commons_test.mig_full ADD COLUMN extra ${varchar(10)}, ADD COLUMN amount INTEGER DEFAULT 5 NOT NULL;
                        UPDATE commons_test.mig_full SET extra = 'x';
                        ALTER TABLE commons_test.mig_full ALTER COLUMN extra SET NOT NULL;
                        ALTER TABLE commons_test.mig_full ADD COLUMN label ${varchar(10)} DEFAULT 'it''s';
                        UPDATE commons_test.mig_full SET label = 'it''s';
                        ALTER TABLE commons_test.mig_full ALTER COLUMN label SET NOT NULL;
                        """),
                script(3, """
                        ALTER TABLE commons_test.mig_full DROP COLUMN amount;
                        ${drop_index(commons_test, mig_full, mig_full_ix)};
                        """));

        assertEquals(3, run(target, scripts));

        assertEquals(List.of("1/1 SUCCEEDED", "2/1 SUCCEEDED", "3/1 SUCCEEDED"), attempts(target));
        assertEquals(Set.of("id not null", "title not null", "flag not null", "created null", "note null", "extra not null", "label not null"), nullableColumns());
        assertTrue(new SchemaMetadata(connection, SCHEMA).plainIndexesOf(new SchemaMetadata(connection, SCHEMA).stored("mig_full")).isEmpty(), "the index is dropped");
        String insert = "INSERT INTO commons_test.mig_full (id, title, extra) VALUES (?, ?, ?)";
        jdbc.sql(insert).params(2, "가".repeat(20), "y").update();
        assertThrows(DataAccessException.class, () -> jdbc.sql("INSERT INTO commons_test.mig_full (id, title, extra) VALUES (3, ?, 'y')").param("a".repeat(21)).update(),
                "the length of a column stays what it was");
        assertThrows(DataAccessException.class, () -> jdbc.sql("INSERT INTO commons_test.mig_full (id, title, extra) VALUES (4, 'a', ?)").param("a".repeat(11)).update());
        assertThrows(DataAccessException.class, () -> jdbc.sql("INSERT INTO commons_test.mig_full (id, title, extra) VALUES (1, 'a', 'b')").update(), "the key stays");
        // The text default with a quote in it is kept by every change of the table, which may copy the column's definition from the catalog.
        assertEquals(List.of("first true x it's", "가".repeat(20) + " true y it's"), jdbc.sql("SELECT title, flag, extra, label FROM commons_test.mig_full ORDER BY id")
                .query((row, _) -> row.getString(1) + " " + row.getBoolean(2) + " " + row.getString(3) + " " + row.getString(4)).list());

        assertEquals(0, run(target, scripts));
        assertEquals(List.of("1/1 SUCCEEDED", "2/1 SUCCEEDED", "3/1 SUCCEEDED"), attempts(target));
    }

    /** On Db2 the column is removed by making the table anew, whose identity column has to go on where the old one was. */
    @Test
    void theNumberOfARemovedRowIsNotGivenOutAgainAfterAColumnIsDropped() throws SQLException {
        List<MigrationScript> scripts = List.of(
                script(1, """
                        CREATE TABLE commons_test.mig_number (id ${bigint} ${identity} NOT NULL PRIMARY KEY, name VARCHAR(20) NOT NULL, gone INTEGER);
                        INSERT INTO commons_test.mig_number (name) VALUES ('a');
                        INSERT INTO commons_test.mig_number (name) VALUES ('b');
                        INSERT INTO commons_test.mig_number (name) VALUES ('c');
                        DELETE FROM commons_test.mig_number WHERE name = 'c';
                        """),
                script(2, "ALTER TABLE commons_test.mig_number DROP COLUMN gone;"));

        assertEquals(2, run(target("mig_number_history"), scripts));
        jdbc.sql("INSERT INTO commons_test.mig_number (name) VALUES ('d')").update();

        assertEquals(List.of("a", "b", "d"), jdbc.sql("SELECT name FROM commons_test.mig_number ORDER BY id").query(String.class).list());
        long given = jdbc.sql("SELECT id FROM commons_test.mig_number WHERE name = 'd'").query(Long.class).single();
        assertTrue(given > 3, "the number of the removed row is not given out again: " + given);
    }

    /** A statement that fails because of the database's state succeeds in the next run; the statements done before it are not done twice. */
    @Test
    void aRunThatStoppedGoesOnAfterTheLastFinishedStatement() throws SQLException {
        MigrationTarget target = target("mig_resume_history");
        List<MigrationScript> scripts = List.of(script(1, """
                CREATE TABLE commons_test.mig_resume (amount INTEGER NOT NULL);
                INSERT INTO commons_test.mig_resume (amount) VALUES (1);
                INSERT INTO commons_test.mig_resume_late (amount) VALUES (9);
                INSERT INTO commons_test.mig_resume (amount) VALUES (2);
                """));

        assertEquals(MigrationCode.FAILED, assertThrows(MigrationException.class, () -> run(target, scripts)).code());
        assertEquals(List.of("1/1 FAILED"), attempts(target));

        jdbc.sql("CREATE TABLE commons_test.mig_resume_late (amount INTEGER NOT NULL)").update();
        assertEquals(1, run(target, scripts));

        assertEquals(List.of("1/1 FAILED", "1/2 SUCCEEDED"), attempts(target));
        assertEquals(List.of(1, 2), jdbc.sql("SELECT amount FROM commons_test.mig_resume ORDER BY amount").query(Integer.class).list());
        assertEquals(List.of(9), jdbc.sql("SELECT amount FROM commons_test.mig_resume_late").query(Integer.class).list());
    }

    /**
     * The first runner is held in its attempt, before or after the statements of the script, until the database says the second one waits for it. Where DDL is part of the
     * transaction the second one waits for the claimed row; elsewhere for the run lock, which the statements do not release. The script is applied once either way.
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aSecondRunnerWaitsForTheFirstAndTheScriptIsAppliedOnce(boolean heldAfterTheStatements) throws Exception {
        MigrationTarget target = target("mig_twice_history");
        List<MigrationScript> scripts = List.of(script(1, """
                CREATE TABLE commons_test.mig_twice (amount INTEGER NOT NULL);
                INSERT INTO commons_test.mig_twice (amount) VALUES (1);
                """));
        CountDownLatch claimed = new CountDownLatch(1);
        CountDownLatch mayGoOn = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2); Connection first = lease.owner().getConnection(); Connection lock = lease.owner().getConnection()) {
            long holder = lease.lockWaits().backendOf(lease.product().ddl().ddlCommitsImmediately() ? lock : first);
            // The question for the id began a transaction; the runner begins its own.
            first.rollback();
            lock.rollback();
            HistoryMigrator firstRunner = Migrators.over(Migrators.sharing(first, new SingleConnectionDataSource(lock, true)), Migrators.OPTIONS);
            Future<Integer> firstRun = pool.submit(() -> firstRunner.migrate(target, scripts, (_, script) -> {
                if (heldAfterTheStatements) {
                    script.run();
                }
                claimed.countDown();
                try {
                    assertTrue(mayGoOn.await(LIMIT.toSeconds(), TimeUnit.SECONDS), "the test did not let the first runner go on");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
                if (!heldAfterTheStatements) {
                    script.run();
                }
            }).size());
            Future<Integer> secondRun;
            try {
                assertTrue(claimed.await(LIMIT.toSeconds(), TimeUnit.SECONDS), "the first runner did not claim the script");
                secondRun = pool.submit(() -> run(target, scripts));
                lease.lockWaits().awaitBlockedBy(holder, 1, LIMIT);
                assertFalse(secondRun.isDone());
            } finally {
                mayGoOn.countDown();
            }

            assertEquals(1, firstRun.get(LIMIT.toSeconds(), TimeUnit.SECONDS));
            assertEquals(0, secondRun.get(LIMIT.toSeconds(), TimeUnit.SECONDS));
        }
        assertEquals(List.of("1/1 SUCCEEDED"), attempts(target));
        assertEquals(List.of(1), jdbc.sql("SELECT amount FROM commons_test.mig_twice").query(Integer.class).list());
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0004")
    void setNotNullPreservesPersonTextLongTextAndBinaryColumnTypes() throws SQLException {
        MigrationTarget target = target("mig_types_nn_history");
        String binaryType = switch (lease.product()) {
            case POSTGRESQL -> "BYTEA";
            case ORACLE -> "RAW(16)";
            case DB2 -> "VARCHAR(16) FOR BIT DATA";
            case H2, SQLSERVER, MARIADB, MYSQL -> "VARBINARY(16)";
        };
        List<MigrationScript> scripts = List.of(
                script(1, """
                        CREATE TABLE commons_test.mig_types_nn (
                            id ${bigint} NOT NULL PRIMARY KEY,
                            person_col ${nvarchar(20)},
                            long_col ${clob},
                            bin_col %s);
                        """.formatted(binaryType)),
                script(2, """
                        ALTER TABLE commons_test.mig_types_nn ALTER COLUMN person_col SET NOT NULL;
                        ALTER TABLE commons_test.mig_types_nn ALTER COLUMN long_col SET NOT NULL;
                        ALTER TABLE commons_test.mig_types_nn ALTER COLUMN bin_col SET NOT NULL;
                        """));

        assertEquals(1, run(target, List.of(scripts.getFirst())));
        byte[] payload = new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
        jdbc.sql("INSERT INTO commons_test.mig_types_nn (id, person_col, long_col, bin_col) VALUES (1, ?, ?, ?)")
                .params("가".repeat(20), "L".repeat(5000), payload).update();

        assertEquals(1, run(target, scripts));

        assertThrows(DataAccessException.class, () -> jdbc.sql("INSERT INTO commons_test.mig_types_nn (id, person_col, long_col, bin_col) VALUES (2, NULL, 'x', ?)")
                .param(payload).update());
        assertThrows(DataAccessException.class, () -> jdbc.sql("INSERT INTO commons_test.mig_types_nn (id, person_col, long_col, bin_col) VALUES (3, 'x', NULL, ?)")
                .param(payload).update());
        assertThrows(DataAccessException.class, () -> jdbc.sql("INSERT INTO commons_test.mig_types_nn (id, person_col, long_col, bin_col) VALUES (4, 'x', 'y', NULL)").update());
        assertEquals("가".repeat(20), jdbc.sql("SELECT person_col FROM commons_test.mig_types_nn WHERE id = 1").query(String.class).single());
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0019")
    void aHistoryTableThatIsThereIsReadAndGoneOnWithAsItIs() throws SQLException {
        MigrationTarget target = target("mig_old_history");
        ScriptTranslator translator = new ScriptTranslator(lease.product());
        MigrationScript first = script(1, "CREATE TABLE commons_test.mig_old (amount INTEGER NOT NULL);");
        MigrationScript second = script(2, "INSERT INTO commons_test.mig_old (amount) VALUES (2);");
        String earlier = Digests.sha256Hex("an earlier text");
        jdbc.sql(translator.translate("CREATE TABLE commons_test.mig_old (amount INTEGER NOT NULL)")).update();
        jdbc.sql(translator.translate("CREATE TABLE commons_test.mig_old_history (version BIGINT NOT NULL, attempt INTEGER NOT NULL, script VARCHAR(255) NOT NULL, "
                + "digest CHAR(64) NOT NULL, applied_at TIMESTAMP NOT NULL, outcome VARCHAR(10) NOT NULL, CONSTRAINT pk_mig_old_history PRIMARY KEY (version, attempt), "
                + "CONSTRAINT ck_mig_old_history_outcome CHECK (outcome IN ('SUCCEEDED', 'FAILED')))")).update();
        for (Object[] row : List.of(new Object[] {1, "FAILED"}, new Object[] {2, "SUCCEEDED"})) {
            jdbc.sql("INSERT INTO commons_test.mig_old_history (version, attempt, script, digest, applied_at, outcome) VALUES (1, ?, 'V1__change.sql', ?, ?, ?)")
                    .params(row[0], earlier, LocalDateTime.of(2026, 5, 1, 10, 0, 0), row[1]).update();
        }

        try (Connection own = lease.owner().getConnection()) {
            HistoryMigrator old = Migrators.over(Migrators.sharing(own, lease.owner()), Migrators.OPTIONS.withAcceptedDigests(List.of(new AcceptedDigest(1, "V1__change.sql", earlier, false))));
            assertEquals(MigrationCode.PENDING, assertThrows(MigrationException.class, () -> old.verify(target, List.of(first, second))).code());
            assertEquals(List.of(second), old.migrate(target, List.of(first, second)));
            old.verify(target, List.of(first, second));
        }
        assertEquals(List.of("1/1 FAILED", "1/2 SUCCEEDED", "2/1 SUCCEEDED"), attempts(target));
        assertEquals(List.of(2), jdbc.sql("SELECT amount FROM commons_test.mig_old").query(Integer.class).list());
    }

    @Test
    void identityTableSetNotNullPreservesSequenceAndResumesIdempotently() throws SQLException {
        MigrationTarget target = target("mig_ident_nn_history");
        List<MigrationScript> scripts = List.of(
                script(1, """
                        CREATE TABLE commons_test.mig_ident_nn (id ${bigint} ${identity} NOT NULL PRIMARY KEY, note ${varchar(20)});
                        INSERT INTO commons_test.mig_ident_nn (note) VALUES ('a');
                        INSERT INTO commons_test.mig_ident_nn (note) VALUES ('b');
                        DELETE FROM commons_test.mig_ident_nn WHERE note = 'b';
                        """),
                script(2, """
                        ALTER TABLE commons_test.mig_ident_nn ALTER COLUMN note SET NOT NULL;
                        ALTER TABLE commons_test.mig_ident_nn ALTER COLUMN note SET NOT NULL;
                        """));

        assertEquals(2, run(target, scripts));
        jdbc.sql("INSERT INTO commons_test.mig_ident_nn (note) VALUES ('c')").update();
        long nextId = jdbc.sql("SELECT id FROM commons_test.mig_ident_nn WHERE note = 'c'").query(Long.class).single();
        assertTrue(nextId > 2, "removed identity number must not be reused: " + nextId);
        assertThrows(DataAccessException.class, () -> jdbc.sql("INSERT INTO commons_test.mig_ident_nn (note) VALUES (NULL)").update());
    }

    /** The name, type, size and digits of each column, as the catalog has them. */
    private List<String> columnTypes(String table) throws SQLException {
        var metadata = connection.getMetaData();
        String name = new SchemaMetadata(connection, SCHEMA).stored(table);
        String schema = new SchemaMetadata(connection, SCHEMA).stored(SCHEMA);
        boolean schemas = metadata.supportsSchemasInTableDefinitions();
        List<String> columns = new java.util.ArrayList<>();
        try (var rows = metadata.getColumns(schemas ? connection.getCatalog() : schema, schemas ? SchemaMetadata.pattern(metadata, schema) : null,
                SchemaMetadata.pattern(metadata, name), "%")) {
            while (rows.next()) {
                if (name.equals(rows.getString("TABLE_NAME"))) {
                    columns.add(rows.getString("COLUMN_NAME").toLowerCase(Locale.ROOT) + " " + rows.getString("TYPE_NAME") + " " + rows.getInt("COLUMN_SIZE") + " "
                            + rows.getInt("DECIMAL_DIGITS"));
                }
            }
        }
        columns.sort(java.util.Comparator.naturalOrder());
        return columns;
    }

    // TODO-CASE setting NOT NULL leaves the type and the digits of every column of times as they were
    @Test
    void setNotNullKeepsTheTypesOfTheColumnsOfTimes() throws SQLException {
        String definitions = switch (lease.product()) {
            case POSTGRESQL -> "a TIMESTAMP(6), b TIMESTAMP(0), c TIME(6)";
            case H2 -> "a TIMESTAMP(9), b TIMESTAMP(0), c TIME(6)";
            case ORACLE -> "a TIMESTAMP(9), b TIMESTAMP(0)";
            case DB2 -> "a TIMESTAMP(12), b TIMESTAMP(0), c TIME";
            case SQLSERVER -> "a DATETIME2(7), b DATETIME, c SMALLDATETIME, d TIME(0), e DATETIMEOFFSET(3)";
            case MARIADB, MYSQL -> "a DATETIME(6), b DATETIME, c TIMESTAMP(6) NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6), d TIME(6)";
        };
        MigrationTarget target = target("mig_times_history");
        StringBuilder changes = new StringBuilder();
        for (String definition : definitions.split(", ")) {
            changes.append("ALTER TABLE commons_test.mig_times ALTER COLUMN ").append(definition, 0, definition.indexOf(' ')).append(" SET NOT NULL;\n");
        }
        List<MigrationScript> scripts = List.of(script(1, "CREATE TABLE commons_test.mig_times (" + definitions + ");"), script(2, changes.toString()));

        assertEquals(1, run(target, List.of(scripts.getFirst())));
        List<String> before = columnTypes("mig_times");
        assertEquals(1, run(target, scripts));

        assertEquals(before, columnTypes("mig_times"));
        if (lease.product() == DatabaseProduct.MYSQL || lease.product() == DatabaseProduct.MARIADB) {
            assertEquals(1, jdbc.sql("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = 'commons_test' AND TABLE_NAME = 'mig_times' "
                    + "AND COLUMN_NAME = 'c' AND LOWER(EXTRA) LIKE '%on update %'").query(Integer.class).single(), "the column is still set at a change of its row");
        }
    }

    /** What the catalog says of each column, but for whether it takes null. */
    private List<String> definitions(String table) {
        return jdbc.sql("SELECT CONCAT_WS('|', COLUMN_NAME, COLUMN_TYPE, CHARACTER_SET_NAME, COLLATION_NAME, COLUMN_DEFAULT, EXTRA, COLUMN_COMMENT) "
                + "FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = 'commons_test' AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION").param(table).query(String.class).list();
    }

    // TODO-CASE setting NOT NULL on MariaDB and MySQL keeps the type, character set, collation, default, comment and other clauses of the column
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void setNotNullKeepsWhatTheColumnWasDefinedWith(boolean backslashIsALetter) throws SQLException {
        assumeTrue(lease.product() == DatabaseProduct.MYSQL || lease.product() == DatabaseProduct.MARIADB, "only MariaDB and MySQL restate a column to change it");
        String originalMode = jdbc.sql("SELECT @@SESSION.sql_mode").query(String.class).single();
        jdbc.sql("CREATE TABLE commons_test.mig_kept ("
                + "name VARCHAR(20) CHARACTER SET latin1 COLLATE latin1_general_cs DEFAULT 'x' COMMENT 'it''s NOT NULL \\ here', "
                + "kind ENUM('a','b') COMMENT 'the kind', body TEXT COMMENT '한글', amount INT UNSIGNED, "
                + "hidden INT DEFAULT 7 INVISIBLE" + (lease.product() == DatabaseProduct.MARIADB ? ", positive INT COMMENT 'p' CHECK (positive > 0)" : "") + ")").update();
        if (backslashIsALetter) {
            jdbc.sql("SET SESSION sql_mode = CONCAT(@@SESSION.sql_mode, ',NO_BACKSLASH_ESCAPES')").update();
        }
        try {
            List<String> before = definitions("mig_kept");
            List<String> columns = new java.util.ArrayList<>(List.of("name", "kind", "body", "amount", "hidden"));
            if (lease.product() == DatabaseProduct.MARIADB) {
                columns.add("positive");
            }
            StringBuilder changes = new StringBuilder();
            columns.forEach(column -> changes.append("ALTER TABLE commons_test.mig_kept ALTER COLUMN ").append(column).append(" SET NOT NULL;\n"));

            assertEquals(1, Migrators.over(Migrators.sharing(connection, lease.owner()), Migrators.OPTIONS)
                    .migrate(target("mig_kept_history"), List.of(script(1, changes.toString()))).size());

            assertEquals(before, definitions("mig_kept"));
            assertEquals(0, jdbc.sql("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = 'commons_test' AND TABLE_NAME = 'mig_kept' "
                    + "AND IS_NULLABLE = 'YES'").query(Integer.class).single());
            if (lease.product() == DatabaseProduct.MARIADB) {
                assertThrows(DataAccessException.class, () -> jdbc.sql("INSERT INTO commons_test.mig_kept (name, kind, body, amount, hidden, positive) "
                        + "VALUES ('a', 'a', 'b', 1, 1, -1)").update(), "the check of the column is still there");
            }
        } finally {
            jdbc.sql("SET SESSION sql_mode = ?").param(originalMode).update();
        }
    }

    // TODO-CASE a last statement of several lines without its semicolon runs on the database of the run
    @Test
    void anUnterminatedStatementOfSeveralLinesApplies() throws SQLException {
        MigrationTarget target = target("mig_open_history");
        List<MigrationScript> scripts = List.of(script(1,
                "CREATE TABLE commons_test.mig_open (amount INTEGER NOT NULL);\nINSERT INTO commons_test.mig_open (amount)\nVALUES (1)\n-- no semicolon"));

        assertEquals(1, run(target, scripts));

        assertEquals(List.of(1), jdbc.sql("SELECT amount FROM commons_test.mig_open").query(Integer.class).list());
    }

    @Test
    void mysqlNoBackslashEscapesPreservesLiteralBackslashDefaultDuringSetNotNull() throws SQLException {
        assumeTrue(lease.product() == DatabaseProduct.MYSQL || lease.product() == DatabaseProduct.MARIADB, "NO_BACKSLASH_ESCAPES is a mode of MariaDB and MySQL");
        MigrationTarget target = target("mig_nbe_history");
        String originalMode = jdbc.sql("SELECT @@SESSION.sql_mode").query(String.class).single();
        jdbc.sql("SET SESSION sql_mode = CONCAT(@@SESSION.sql_mode, ',NO_BACKSLASH_ESCAPES')").update();
        try {
            List<MigrationScript> scripts = List.of(
                    script(1, "CREATE TABLE commons_test.mig_nbe (id ${bigint} NOT NULL PRIMARY KEY, p ${varchar(20)} DEFAULT 'C:\\');"),
                    script(2, "ALTER TABLE commons_test.mig_nbe ALTER COLUMN p SET NOT NULL;"));
            assertEquals(2, Migrators.over(Migrators.sharing(connection, lease.owner()), Migrators.OPTIONS).migrate(target, scripts).size());
            jdbc.sql("INSERT INTO commons_test.mig_nbe (id) VALUES (1)").update();
            assertEquals("C:\\", jdbc.sql("SELECT p FROM commons_test.mig_nbe WHERE id = 1").query(String.class).single());
        } finally {
            jdbc.sql("SET SESSION sql_mode = ?").param(originalMode).update();
        }
    }
}
