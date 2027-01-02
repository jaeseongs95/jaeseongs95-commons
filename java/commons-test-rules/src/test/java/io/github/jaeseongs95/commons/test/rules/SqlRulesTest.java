// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaeseongs95.commons.test.rules.SqlText.Banned;
import io.github.jaeseongs95.commons.test.rules.SqlText.Group;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The SQL rules against planted violations and clean statements. */
@VeridgerKind("UNIT")
class SqlRulesTest {

    private static final Set<Group> EVERYTHING = Set.of(Group.values());
    private static final SqlRules.SchemaPolicy POLICY = new SqlRules.SchemaPolicy(Set.of("user", "order"), 30,
            Pattern.compile("VARCHAR\\(\\d+\\)|TEXT|INTEGER|BIGINT|TIMESTAMP|DECIMAL(\\(\\d+,\\d+\\))?"));

    private record Sample(Banned banned, String violation) {
    }

    static Stream<Sample> corpus() {
        return Stream.of(new Sample(Banned.LIMIT, "SELECT 1 FROM t LIMIT 5"),
                new Sample(Banned.ROWNUM, "SELECT 1 FROM t WHERE ROWNUM < 3"),
                new Sample(Banned.TOP, "SELECT TOP 3 x FROM t"),
                new Sample(Banned.ILIKE, "SELECT 1 FROM t WHERE a ILIKE b"),
                new Sample(Banned.REGEX_OPERATOR, "SELECT 1 FROM t WHERE a ~ b"),
                new Sample(Banned.CAST_OPERATOR, "SELECT a::text FROM t"),
                new Sample(Banned.RETURNING, "INSERT INTO t VALUES (1) RETURNING id"),
                new Sample(Banned.ON_CONFLICT, "INSERT INTO t VALUES (1) ON CONFLICT DO NOTHING"),
                new Sample(Banned.MERGE, "MERGE INTO t USING s ON t.a = s.a"),
                new Sample(Banned.ON_DUPLICATE_KEY, "INSERT INTO t VALUES (1) ON DUPLICATE KEY UPDATE a = 1"),
                new Sample(Banned.FOR_UPDATE_OR_SHARE, "SELECT 1 FROM t FOR UPDATE"),
                new Sample(Banned.JSON_FUNCTION, "SELECT json_agg(a) FROM t"),
                new Sample(Banned.ARRAY_FUNCTION, "SELECT unnest(a) FROM t"),
                new Sample(Banned.NOW_FUNCTION, "SELECT now() FROM t"),
                new Sample(Banned.UUID_FUNCTION, "SELECT gen_random_uuid() FROM t"),
                new Sample(Banned.ADVISORY_LOCK, "SELECT pg_advisory_lock(1) FROM t"),
                new Sample(Banned.SEQUENCE_CALL, "SELECT nextval(s) FROM t"),
                new Sample(Banned.NULLS_NOT_DISTINCT, "CREATE UNIQUE INDEX i ON t (a) NULLS NOT DISTINCT"),
                new Sample(Banned.PARTIAL_INDEX, "CREATE INDEX i ON t (a) WHERE a > 1"),
                new Sample(Banned.TIMESTAMP_LITERAL, "SELECT TIMESTAMP '1970-01-01 00:00:00' FROM t"),
                new Sample(Banned.SELECT_WITHOUT_FROM, "INSERT INTO t (a) SELECT :a WHERE NOT EXISTS (SELECT 1 FROM t)"),
                new Sample(Banned.TRIGGER, "CREATE TRIGGER x BEFORE UPDATE ON t"),
                new Sample(Banned.PROCEDURE, "CREATE PROCEDURE p() BEGIN END"),
                new Sample(Banned.FUNCTION, "CREATE FUNCTION f() RETURNS int"),
                new Sample(Banned.VIEW, "CREATE VIEW v AS SELECT 1 FROM t"),
                new Sample(Banned.SEQUENCE, "CREATE SEQUENCE s"),
                new Sample(Banned.EXTENSION, "CREATE EXTENSION pgcrypto"),
                new Sample(Banned.ROLE, "CREATE ROLE r"),
                new Sample(Banned.IDENTITY, "CREATE TABLE t (id BIGINT GENERATED ALWAYS AS IDENTITY)"),
                new Sample(Banned.DO_BLOCK, "DO $$ BEGIN END $$"),
                new Sample(Banned.SET_STATEMENT, "SET search_path = x"),
                new Sample(Banned.SET_STATEMENT, "SELECT 1 FROM t; SET search_path = x"),
                new Sample(Banned.ALTER_SESSION, "ALTER SESSION SET x = 1"),
                new Sample(Banned.PRAGMA, "PRAGMA foreign_keys = ON"),
                new Sample(Banned.COMMENT_ON, "COMMENT ON TABLE t IS 'x'"),
                new Sample(Banned.CURRENT_TIME_FUNCTION, "SELECT CURRENT_TIMESTAMP FROM t"));
    }

    // TODO-CASE a banned construct is reported in any case, over several lines and in a Java string
    @ParameterizedTest
    @MethodSource("corpus")
    void aRealUseIsFound(Sample sample) {
        assertThat(new SqlText("x", sample.violation()).findings(EVERYTHING)).contains(sample.banned());
        assertThat(new SqlText("x", sample.violation().toLowerCase(Locale.ROOT)).findings(EVERYTHING)).contains(sample.banned());
        assertThat(new SqlText("x", sample.violation().replace(" ", "\n  ")).findings(EVERYTHING)).contains(sample.banned());
        for (String literal : List.of("\"" + sample.violation() + "\"", "\"\"\"\n    " + sample.violation() + "\n    \"\"\"")) {
            assertThat(new SqlText("x", new JavaSource("class X { String sql = " + literal + "; }").strings())
                    .findings(EVERYTHING)).as(literal).contains(sample.banned());
        }
    }

    // TODO-CASE the same text in a comment or a literal is not reported
    @ParameterizedTest
    @MethodSource("corpus")
    void commentsAndLiteralsAreNotRead(Sample sample) {
        String quoted = sample.violation().replace("'", "''");
        assertThat(new SqlText("x", "-- " + sample.violation() + "\nSELECT 1 FROM t").findings(EVERYTHING))
                .doesNotContain(sample.banned());
        assertThat(new SqlText("x", "/* " + sample.violation() + " */ SELECT 1 FROM t").findings(EVERYTHING))
                .doesNotContain(sample.banned());
        assertThat(new SqlText("x", "SELECT '" + quoted + "' FROM t").findings(EVERYTHING)).doesNotContain(sample.banned());
    }

    // TODO-CASE every ban has a sample
    @ParameterizedTest
    @EnumSource(Banned.class)
    void everyBanHasASample(Banned banned) {
        assertThat(corpus().map(Sample::banned)).contains(banned);
    }

    // TODO-CASE clean statements have no finding, and standard forms are not vendor syntax
    @Test
    void cleanAndStandardStatementsPass() {
        for (String clean : List.of("SELECT limit_value, stop_value FROM desktop WHERE topic = 'top'",
                "SELECT id FROM defect WHERE created_at < :c ORDER BY id",
                "UPDATE project SET next_defect_no = next_defect_no + 1 WHERE code = :c",
                "UPDATE project\nSET next_defect_no = 1\nWHERE code = :c",
                "SELECT note FROM merge_log WHERE returning_flag = 'RETURNING'",
                "WITH RECURSIVE r (id) AS (SELECT t.id FROM t UNION ALL SELECT t.id FROM t JOIN r ON t.up = r.id) "
                        + "SELECT r.id FROM r",
                "SELECT t.a FROM t WHERE (t.a, t.b) > (:a, :b)")) {
            assertThat(new SqlText("x", clean).findings(EVERYTHING)).as(clean).isEmpty();
        }
        assertThat(new SqlText("x", "MERGE INTO t USING s ON t.a = s.a").findings(Group.VENDOR_SYNTAX)).isEmpty();
        assertThat(Stream.of(Banned.values()).filter(banned -> banned.group() == Group.UNUSED_STANDARD_SYNTAX))
                .containsExactly(Banned.MERGE, Banned.NULLS_NOT_DISTINCT, Banned.TIMESTAMP_LITERAL);
    }

    // TODO-CASE a value pasted into a statement is found and what the author wrote is not
    @Test
    void valuesAreBindParameters() {
        for (String planted : List.of("\"WHERE id = \" + id", "\"WHERE id = '\" + id + \"'\"",
                "\"WHERE a = 1 \" + \"AND id <> \" + id", "\"WHERE id LIKE \" + id", "\"WHERE id IN (\" + id + \")\"",
                "\"WHERE id = %s\".formatted(id)", "String.format(\"FROM %s WHERE a = %s AND id = '%s'\", table, A, id)",
                "(\"FROM %s \" + JOIN + \"WHERE id = %s\").formatted(T, id)", "IDS.formatted(id)",
                "\"\"\"\n    SELECT a FROM t\n    WHERE id = %s\n    \"\"\".formatted(id)",
                "new StringBuilder(\"SELECT a\").append(\" WHERE id = \").append(id).append(\" AND b = :b\")",
                "sql.append(\" AND id IN (\").append(id).append(\")\")")) {
            assertThat(pasted(planted)).as(planted).containsExactly("id");
        }
        for (String clean : List.of("\"WHERE state = \" + ACTIVE", "\"WHERE state = \" + Parameters.of(state)",
                "\"WHERE state = '%s'\".formatted(State.ACTIVE.name())", "\"SELECT \" + column + \" FROM \" + table",
                "\"WHERE a.id = \" + table + \".id\"",
                "\"FROM %s WHERE %s = :id AND a.id = %s.id\".formatted(table, column, table)",
                "\"WHERE id = :id\" /* = */ + ORDER", "sql.append(\" WHERE \").append(column).append(\" = :id\")",
                "sql.append(\"WHERE a.id = \").append(table).append(\".id\")")) {
            assertThat(pasted(clean)).as(clean).isEmpty();
        }
        assertThat(pasted("\"WHERE state = \" + Parameters.of(state)", new String[0])).hasSize(1);
    }

    private static List<String> pasted(String expression) {
        return pasted(expression, new String[] {"Parameters"});
    }

    private static List<String> pasted(String expression, String[] classes) {
        return new JavaSource("class X { static final String IDS = \"x.id IN (%s)\"; String sql = " + expression + "; }")
                .pastedValues(classes);
    }

    // TODO-CASE the pasted values of the files under the roots are reported by file
    @Test
    void pastedValuesOfFilesAreReportedByFile(@TempDir Path dir) throws IOException {
        Path planted = Files.writeString(dir.resolve("Planted.java"),
                "class Planted { String f(String id) { return \"WHERE id = \" + id; } }\n");
        Files.writeString(dir.resolve("Clean.java"), "class Clean { String sql = \"WHERE id = :id\"; }\n");

        assertThat(SqlRules.pastedValues(List.of(dir))).containsOnlyKeys(planted).containsValue(List.of("id"));
        assertThatThrownBy(() -> SqlRules.pastedValues(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    // TODO-CASE statements are read from Java strings, joined and with constants, and from SQL files, with their lines
    @Test
    void statementsAreReadWithTheirLines(@TempDir Path dir) throws IOException {
        Path java = Files.writeString(dir.resolve("Repository.java"), """
                class Repository {
                    static final String TABLE = "history";

                    String delete = "DELETE FROM "
                            + TABLE + " WHERE id = :id";
                }
                """);
        Path sql = Files.writeString(dir.resolve("V1.sql"), """
                -- DELETE FROM history;
                CREATE TABLE t (a TEXT);
                UPDATE t SET a = 'x;y';
                """);

        assertThat(SqlText.statements(List.of(java))).contains(
                new SqlStatement(java, 4, "DELETE FROM history WHERE id = :id"));
        assertThat(SqlText.statements(List.of(sql))).extracting(SqlStatement::line).containsExactly(2, 3);
        assertThatThrownBy(() -> SqlText.statements(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    private static List<SqlStatement> of(String... texts) {
        return Stream.of(texts).map(text -> new SqlStatement(Path.of("x.sql"), 1, text)).toList();
    }

    // TODO-CASE every form of a write of a named table is found, and a read, a row lock or another table is not
    @Test
    void writesOfATableAreFound() {
        List<SqlStatement> written = of("INSERT INTO history (a) VALUES (1)", "update public.history set a = 1",
                "DELETE FROM \"History\"", "MERGE INTO history h USING s ON h.a = s.a", "TRUNCATE TABLE other, history",
                "DELETE FROM %s WHERE id = :id", "UPDATE ");
        List<SqlStatement> others = of("SELECT a FROM history FOR UPDATE", "INSERT INTO history_archive (a) VALUES (1)",
                "UPDATE project SET a = 'DELETE FROM history'", "-- DELETE FROM history\nSELECT 1 FROM t",
                "the update of history failed");

        assertThat(SqlRules.writesTo(written, Set.of("HISTORY"))).containsExactlyElementsOf(written);
        assertThat(SqlRules.writesTo(others, Set.of("history"))).isEmpty();
    }

    // TODO-CASE a change of an existing row is found and a plain insert is not
    @Test
    void changesOfATableAreFound() {
        List<SqlStatement> changes = of("UPDATE history SET a = 1", "DELETE FROM history", "TRUNCATE history",
                "INSERT INTO history (a) VALUES (1) ON CONFLICT (a) DO UPDATE SET a = 2");

        assertThat(SqlRules.changesTo(changes, Set.of("history"))).containsExactlyElementsOf(changes);
        assertThat(SqlRules.changesTo(of("INSERT INTO history (a) VALUES (1)"), Set.of("history"))).isEmpty();
    }

    // TODO-CASE a plain schema file passes
    @Test
    void aPlainSchemaPasses() {
        SqlText schema = new SqlText("V1.sql", """
                CREATE TABLE t (id BIGINT NOT NULL, note VARCHAR(10), CONSTRAINT pk_t PRIMARY KEY (id));
                CREATE UNIQUE INDEX ix_t ON t (note DESC, id);
                INSERT INTO t (id) VALUES (1);
                ALTER TABLE t ADD COLUMN at TIMESTAMP;
                ALTER TABLE t ALTER COLUMN note SET DATA TYPE TEXT;
                ALTER TABLE t ADD CONSTRAINT uq_t UNIQUE (id, note);
                ALTER TABLE t DROP COLUMN at;
                DROP INDEX ix_t;
                GRANT SELECT ON t TO reader;
                """);

        assertThat(SqlRules.schemaProblems(schema, POLICY)).isEmpty();
    }

    // TODO-CASE clauses of one product, reserved or long names, other types, nullable keys and expression indexes are refused
    @Test
    void whatAPortableSchemaMayNotHoldIsReported() {
        for (String planted : List.of("DROP TABLE t CASCADE", "DROP TABLE IF EXISTS t", "DROP INDEX IF EXISTS ix_t",
                "DROP TABLE user", "DROP INDEX order", "ALTER TABLE t DROP COLUMN c CASCADE",
                "ALTER TABLE t DROP CONSTRAINT IF EXISTS c", "ALTER TABLE t ADD COLUMN IF NOT EXISTS c TEXT",
                "ALTER TABLE t ALTER COLUMN c SET DATA TYPE TEXT USING c", "ALTER TABLE t DROP COLUMN user",
                "ALTER TABLE t RENAME TO u", "SELECT a FROM t", "CREATE VIEW v AS SELECT a FROM t",
                "SET search_path = x", "CREATE TABLE \"T\" (id BIGINT)", "CREATE TABLE user (id BIGINT)",
                "CREATE TABLE a_name_that_is_longer_than_thirty (id BIGINT)", "CREATE TABLE t (id UUID)",
                "CREATE TABLE t (id BIGINT, CONSTRAINT pk_t PRIMARY KEY (id))", "CREATE INDEX ix_t ON t (lower(a))")) {
            assertThat(SqlRules.schemaProblems(new SqlText("V1.sql", planted), POLICY)).as(planted).isNotEmpty()
                    .allMatch(problem -> problem.startsWith("V1.sql: "));
        }
    }
}
