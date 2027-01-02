// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaeseongs95.commons.test.rules.SqlRules.Write;
import io.github.jaeseongs95.commons.test.rules.SqlText.Banned;
import io.github.jaeseongs95.commons.test.rules.SqlText.Group;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    private static final SqlRules.WriteCalls NO_CALLS = new SqlRules.WriteCalls(Set.of(), Set.of());
    private static final SqlRules.WriteCalls UPSERT_CALL = new SqlRules.WriteCalls(Set.of("generateUpsert"), Set.of());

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

    private static String literal(String sql) {
        return "sql(\"" + sql.replace("\"", "\\\"").replace("\n", "\\n") + "\");";
    }

    // TODO-CASE every form of a write of a named table is found, and a read, a row lock or another table is not
    @Test
    void writesOfATableAreFound() {
        for (String written : List.of("INSERT INTO history (a) VALUES (1)", "update public.history set a = 1", "DELETE FROM \"History\"",
                "MERGE INTO history h USING s ON h.a = s.a", "TRUNCATE TABLE other, history", "DELETE FROM other, history",
                "DELETE FROM %s WHERE id = :id", "UPDATE ")) {
            assertThat(SqlRules.writesTo(literal(written), Set.of("HISTORY"), NO_CALLS)).as(written).isNotEmpty();
        }
        for (String other : List.of("SELECT a FROM history FOR UPDATE", "INSERT INTO history_archive (a) VALUES (1)",
                "UPDATE project SET a = 'DELETE FROM history'", "-- DELETE FROM history\nSELECT 1 FROM t", "the update of history failed",
                "ALTER TABLE t ADD CONSTRAINT f FOREIGN KEY (a) REFERENCES history (a) ON UPDATE CASCADE")) {
            assertThat(SqlRules.writesTo(literal(other), Set.of("history"), NO_CALLS)).as(other).isEmpty();
        }
    }

    // TODO-CASE a change of an existing row is found and a plain insert is not
    @Test
    void changesOfATableAreFound() {
        for (String change : List.of("UPDATE history SET a = 1", "DELETE FROM history", "TRUNCATE history",
                "INSERT INTO history (a) VALUES (1) ON CONFLICT (a) DO UPDATE SET a = 2",
                "INSERT INTO history (a) VALUES (1) ON DUPLICATE KEY UPDATE a = 2")) {
            assertThat(SqlRules.changesTo(literal(change), Set.of("history"), NO_CALLS)).as(change).isNotEmpty();
        }
        assertThat(SqlRules.changesTo(literal("INSERT INTO history (a) VALUES (1)"), Set.of("history"), NO_CALLS)).isEmpty();
        assertThat(SqlRules.writesTo(literal("INSERT INTO history (a) VALUES (1)"), Set.of("history"), NO_CALLS))
                .containsExactly(new Write("INSERT", "history"));
    }

    // TODO-CASE an insert that SqlMerge makes is a write and no change
    @Test
    void anInsertOfSqlMergeIsAWrite() {
        String source = "SqlMerge.into(dialect, \"history\").key(\"id\", id).insertIfAbsent(template, bind);";

        assertThat(SqlRules.writesTo(source, Set.of("history"), NO_CALLS)).containsExactly(new Write("INSERT", "history"));
        assertThat(SqlRules.changesTo(source, Set.of("history"), NO_CALLS)).isEmpty();
    }

    // TODO-CASE a call that only inserts, and each builder of SqlMerge, is an insert of its table, and an upsert where one runs it
    @Test
    void insertsOfCallsAndBuildersAreWrites() {
        Set<String> tables = Set.of("history", "test_result");
        SqlRules.WriteCalls calls = new SqlRules.WriteCalls(Set.of("generateUpsert"), Set.of("generateInsertUnlessKey"));

        Map<String, Write> inserts = Map.ofEntries(
                Map.entry("b.generateInsertUnlessKey(\"history\", COLUMNS, KEY)", new Write("INSERT", "history")),
                Map.entry("b.generateInsertUnlessKey( \"ledger.History\", COLUMNS, KEY)", new Write("INSERT", "history")),
                Map.entry("b.generateInsertUnlessKey(\"history\")", new Write("INSERT", "history")),
                Map.entry("static final String T = \"history\"; void f() { b.generateInsertUnlessKey(T, COLUMNS, KEY); }",
                        new Write("INSERT", "history")),
                Map.entry("b.generateInsertUnlessKey(Tables.HISTORY, COLUMNS, KEY)", new Write("INSERT", "Tables.HISTORY")),
                Map.entry("SqlMerge.into(dialect, \"history\").key(\"id\", id)", new Write("INSERT", "history")),
                Map.entry("SqlMerge.insertAllIfAbsent(template, ids.stream().map(id -> SqlMerge.into(dialect, \"history\")"
                        + ".key(\"id\", id)).toList(), bind);", new Write("INSERT", "history")),
                Map.entry("SqlMerge m = SqlMerge.into(dialect, \"history\").key(\"id\", id); m.insertIfAbsent(template, bind);",
                        new Write("INSERT", "history")));
        assertThat(inserts).allSatisfy((source, insert) -> {
            assertThat(SqlRules.writesTo(source, tables, calls)).containsExactly(insert);
            assertThat(SqlRules.changesTo(source, tables, calls)).isEmpty();
        });
        assertThat(List.of("var m = SqlMerge.into(dialect, \"history\").key(\"id\", id); m.set(\"a\", \";\").upsert(template, bind);",
                "merge = SqlMerge.into(dialect, \"history\"); log(); merge.upsert(template, bind);",
                "SqlMerge.into(dialect, \"history\").set(\"a\", \"x;y\").upsert(template, bind);"))
                .allSatisfy(source -> assertThat(SqlRules.changesTo(source, tables, calls))
                        .containsExactly(new Write("UPSERT", "history")));
        assertThat(List.of("public Insert generateInsertUnlessKey(String table, List<String> columns) { return null; }",
                "b.generateInsertUnlessKey(\"task\", COLUMNS, KEY)"))
                .allSatisfy(source -> assertThat(SqlRules.writesTo(source, tables, calls)).isEmpty());
        assertThat(SqlRules.writesTo("b.generateInsertUnlessKey(\"history\", COLUMNS, KEY)", tables, NO_CALLS)).isEmpty();
    }

    // TODO-CASE every written form of a change of an append-only table is found, whatever stands between its words
    @Test
    void everyFormOfAChangeIsFound() {
        Set<String> appendOnly = Set.of("history", "test_result");
        String longColumns = "a_long_column_name, ".repeat(200);
        Map<String, Write> forms = Map.ofEntries(
                Map.entry("DELETE FROM ONLY history WHERE id = 1", new Write("DELETE", "history")),
                Map.entry("DELETE FROM ONLY (ledger.history)", new Write("DELETE", "history")),
                Map.entry("MERGE INTO ONLY history t USING s ON t.id = s.id", new Write("MERGE", "history")),
                Map.entry("TRUNCATE TABLE ONLY history", new Write("TRUNCATE", "history")),
                Map.entry("sql(\"DELETE FROM /*c*/ history\")", new Write("DELETE", "history")),
                Map.entry("sql(\"DELETE /* a ; b */ FROM ONLY /**/ ledger . history\")", new Write("DELETE", "history")),
                Map.entry("sql(\"UPDATE -- why\\n history SET note = 'x'\")", new Write("UPDATE", "history")),
                Map.entry("sql(\"\"\"\n    UPDATE -- why\n    \"history\" SET note = 'x'\n    \"\"\")", new Write("UPDATE", "history")),
                Map.entry("sql(\"DELETE FROM \"\n + \"history\")", new Write("DELETE", "history")),
                Map.entry("static final String T = \"history\"; void f() { sql(\"DELETE FROM \" + T + \" WHERE id = 1\"); }",
                        new Write("DELETE", "history")),
                Map.entry("sql(\"DELETE FROM \" + Tables.HISTORY)", new Write("DELETE", "Tables.HISTORY")),
                Map.entry("sql(\"INSERT INTO test_result (" + longColumns + "id) VALUES (';') ON CONFLICT (" + longColumns
                        + "id) DO UPDATE SET note = 'x'\")", new Write("UPSERT", "test_result")),
                Map.entry("static final String T = \"test_result\"; void f() { b.generateUpsert(T, COLUMNS, KEY, UPDATED); }",
                        new Write("UPSERT", "test_result")),
                Map.entry("b.generateUpsert(Tables.RESULT, COLUMNS, KEY, UPDATED)", new Write("UPSERT", "Tables.RESULT")),
                Map.entry("SqlMerge.into(dialect, \"test_result\").key(\"id\", id).set(\"a\", a).upsert(template, bind);",
                        new Write("UPSERT", "test_result")),
                Map.entry("b.generateUpsert(\"ledger.test_result\", COLUMNS, KEY, UPDATED)", new Write("UPSERT", "test_result")),
                Map.entry("DELETE FROM(history)", new Write("DELETE", "history")),
                Map.entry("UPDATE(history) SET x=1", new Write("UPDATE", "history")),
                Map.entry("sql(\"update(history) set x = 1\")", new Write("UPDATE", "history")),
                Map.entry("sb.append(\"update history h \"); sb.append(\"set x = 1\");", new Write("UPDATE", "history")),
                Map.entry("MERGE INTO(history) t USING s ON t.id = s.id", new Write("MERGE", "history")),
                Map.entry("sql(\"truncate(history)\")", new Write("TRUNCATE", "history")),
                Map.entry("sql(\"DELETE /* outer /* inner */ */ FROM history\")", new Write("DELETE", "history")));

        assertThat(forms).allSatisfy((source, change) ->
                assertThat(SqlRules.changesTo(source, appendOnly, UPSERT_CALL)).containsExactly(change));
    }

    // TODO-CASE a table of a list, behind any white space of Java, or in a clause appended later is found
    @Test
    void aTableIsFoundWhereverTheStatementHidesIt() {
        Set<String> appendOnly = Set.of("history");

        assertThat(List.of("TRUNCATE task, history", "TRUNCATE TABLE task, history", "TRUNCATE ONLY task, ledger.history",
                "TRUNCATE task *, ONLY (issue), history CASCADE", "TRUNCATE(task),history", "TRUNCATE TABLE(task),history"))
                .allSatisfy(source -> assertThat(SqlRules.changesTo(source, appendOnly, NO_CALLS))
                        .containsExactly(new Write("TRUNCATE", "history")));
        assertThat(List.of("sql(\"DELETE\\tFROM\\thistory\")", "sql(\"DELETE\\r\\nFROM\\r\\nhistory\")",
                "sql(\"DELETE\\fFROM\\fhistory\")", "sql(\"DELETE\\40FROM\\shistory\")", "sql(\"DELETE\\u0020FROM history\")",
                "sql(\"DELETE -- why\\r FROM history\")"))
                .allSatisfy(source -> assertThat(SqlRules.changesTo(source, appendOnly, NO_CALLS))
                        .containsExactly(new Write("DELETE", "history")));
        assertThat(SqlRules.changesTo("sql(\"UPDATE\\thistory SET x=1\")", appendOnly, NO_CALLS))
                .containsExactly(new Write("UPDATE", "history"));
        assertThat(SqlRules.changesTo("StringBuilder sb = new StringBuilder(\"INSERT INTO history (id) VALUES (1)\"); "
                + "sb.append(\" ON CONFLICT (id) DO UPDATE SET x = 1\");", appendOnly, NO_CALLS))
                .containsExactly(new Write("UPSERT", "history"));
        assertThat(List.of("String tail = \" ON CONFLICT (id) DO UPDATE SET x = 1\"; "
                        + "sql(\"INSERT INTO history (id) VALUES (1)\" + tail); log(\"done\");",
                "var head = \" ON CONFLICT (id) \"; var tail = head + \"DO UPDATE SET x = 1\"; "
                        + "sb.append(\"INSERT INTO history (id) VALUES (1)\").append(tail);"))
                .allSatisfy(source -> assertThat(SqlRules.changesTo(source, appendOnly, NO_CALLS))
                        .containsExactly(new Write("UPSERT", "history")));
    }

    // TODO-CASE a table that arrives through formatting, concatenation or an append is a change, because the scan cannot read it
    @Test
    void aTableThatCannotBeReadIsAChange() {
        assertThat(List.of("sql(\"DELETE FROM %s WHERE id = 1\".formatted(\"history\"))",
                "sql(String.format(\"DELETE FROM %s\", \"history\"))",
                "sql(\"DELETE FROM ledger.%s\".formatted(table))",
                "sql(\"DELETE FROM his%s\".formatted(\"tory\"))",
                "sql(\"DELETE FROM \" + (flag ? \"task\" : \"history\"))",
                "sql(\"DELETE FROM \" + (\"history\"))",
                "String q = \"DELETE FROM ONLY \" + (\"history\");",
                "sql(\"DELETE FROM his\" + end)",
                "sql(\"DELETE FROM ledger.\" + table)",
                "sb.append(\"DELETE FROM \").append(table);"))
                .allSatisfy(source -> assertThat(SqlRules.changesTo(source, Set.of("history"), NO_CALLS))
                        .singleElement().extracting(Write::verb).isEqualTo("DELETE"));
        assertThat(List.of("sql(\"UPDATE \").append(table)", "sql(\"update %s set x = 1\".formatted(table))",
                "StringBuilder sb = new StringBuilder(\"update \"); sb.append(\"history\"); sb.append(\" set x = 1\");"))
                .allSatisfy(source -> assertThat(SqlRules.changesTo(source, Set.of("history"), NO_CALLS))
                        .singleElement().extracting(Write::verb).isEqualTo("UPDATE"));
        assertThat(SqlRules.changesTo("sql(\"TRUNCATE task, \" + table)", Set.of("history"), NO_CALLS))
                .containsExactly(new Write("TRUNCATE", "table"));
    }

    // TODO-CASE a comment, a row lock, an insert alone, another table and the declaration of an upsert change nothing
    @Test
    void otherTextIsNoChange() {
        Set<String> appendOnly = Set.of("history", "test_result");

        assertThat(List.of("// DELETE FROM history\n/* UPDATE history */ sql(\"SELECT 1 /* UPDATE history */\")",
                "sql(\"SELECT id FROM task FOR UPDATE \" + suffix)",
                "sql(\"INSERT INTO history (id) VALUES (1)\"); sql(\"INSERT INTO task (id) VALUES (1) ON CONFLICT (id) DO UPDATE SET n = 1\")",
                "sql(\"INSERT INTO history (id) VALUES (1) ON CONFLICT (id) DO NOTHING\")",
                "static final String T = \"task\"; void f() { sql(\"DELETE FROM ONLY \" + T); b.generateUpsert(T, C, K, U); }",
                "LOG.info(\"staged the update {} of {}\", update + 1, name);",
                "throw new IllegalStateException(\"remove the other one and run the update again.\");",
                "public String generateUpsert(String table, List<String> columns) { return null; }",
                "repository.update(history); audit.add(truncate(history)); set.add(history);",
                "String tail = \" RETURNING id\"; sql(\"INSERT INTO history (id) VALUES (1)\" + tail);",
                "String tail = \" ON CONFLICT (id) DO UPDATE SET n = 1\"; sql(\"INSERT INTO task (id) VALUES (1)\" + tail);"))
                .allSatisfy(source -> assertThat(SqlRules.changesTo(source, appendOnly, UPSERT_CALL)).isEmpty());
    }

    // TODO-CASE a grant is read in every written form, and the tables without an update or delete grant are the appended-to ones
    @Test
    void everyFormOfAGrantIsRead() {
        assertThat(SqlRules.appendOnlyTables("""
                -- GRANT SELECT ON commented TO app;
                GRANT USAGE ON SCHEMA ledger TO app;
                GRANT SELECT, INSERT ON TABLE history TO app;
                grant select, insert
                    on table /* two */ ledger.owner_audit, test_result
                    to app;
                GRANT SELECT, INSERT, UPDATE ON TABLE task TO app;
                GRANT MAINTAIN ON TABLE task TO app;
                GRANT UPDATE (state) ON issue TO app;
                GRANT ALL PRIVILEGES ON TABLE spec TO app;
                """)).containsExactlyInAnyOrder("history", "owner_audit", "test_result");
    }

    // TODO-CASE each change of a statement on an append-only table is named with its verb, and a changeable table is not
    @Test
    void eachChangeIsNamed() {
        Set<String> appendOnly = Set.of("test_completion_waiver", "owner_audit", "history", "schema_history", "test_run_shard");
        Map<String, Write> changes = Map.ofEntries(
                Map.entry("UPDATE test_completion_waiver SET reason = 'x' WHERE history_id = 1", new Write("UPDATE", "test_completion_waiver")),
                Map.entry("DELETE FROM test_completion_waiver WHERE history_id = 1", new Write("DELETE", "test_completion_waiver")),
                Map.entry("UPDATE owner_audit SET actor = 'x'", new Write("UPDATE", "owner_audit")),
                Map.entry("DELETE FROM owner_audit WHERE id = 1", new Write("DELETE", "owner_audit")),
                Map.entry("UPDATE ONLY history SET note = 'x'", new Write("UPDATE", "history")),
                Map.entry("DELETE FROM schema_history WHERE version = 1", new Write("DELETE", "schema_history")),
                Map.entry("UPDATE ledger.test_run_shard SET shard_no = 1", new Write("UPDATE", "test_run_shard")),
                Map.entry("MERGE INTO ledger.owner_audit t USING s ON t.id = s.id WHEN MATCHED THEN UPDATE SET a = 1",
                        new Write("MERGE", "owner_audit")),
                Map.entry("TRUNCATE TABLE ledger.history", new Write("TRUNCATE", "history")),
                Map.entry("INSERT INTO ledger.test_run_shard (id) VALUES (1) ON CONFLICT (id) DO UPDATE SET shard_no = 1",
                        new Write("UPSERT", "test_run_shard")),
                Map.entry("sqlBuilder.generateUpsert(\"test_run_shard\", List.of(\"id\"), List.of(\"shard_no\"))",
                        new Write("UPSERT", "test_run_shard")));

        assertThat(changes).allSatisfy((source, change) ->
                assertThat(SqlRules.changesTo(source, appendOnly, UPSERT_CALL)).containsExactly(change));
        assertThat(SqlRules.changesTo("UPDATE common_code SET state = 'ACTIVE'", appendOnly, NO_CALLS)).isEmpty();
    }

    // TODO-CASE the changes of the Java and SQL files under the roots are reported by file, and a comment of a SQL file is not read
    @Test
    void changesOfFilesAreReportedByFile(@TempDir Path dir) throws IOException {
        Path java = Files.writeString(dir.resolve("Repository.java"),
                "class Repository { String sql = \"DELETE FROM history\"; String more = \"INSERT INTO history (a) VALUES (1)\"; }\n");
        Path sql = Files.writeString(dir.resolve("V2.sql"), "-- DELETE FROM history;\nUPDATE history SET a = 'x;y';\n");
        Files.writeString(dir.resolve("V1.sql"), "INSERT INTO history (a) VALUES ('DELETE FROM history');\n");

        assertThat(SqlRules.changesTo(List.of(dir), Set.of("history"), NO_CALLS)).containsOnly(
                Map.entry(java, List.of(new Write("DELETE", "history"))), Map.entry(sql, List.of(new Write("UPDATE", "history"))));
        assertThat(SqlRules.writesTo(List.of(dir), Set.of("history"), NO_CALLS)).hasSize(3);
        assertThatThrownBy(() -> SqlRules.writesTo(List.of(), Set.of("history"), NO_CALLS)).isInstanceOf(IllegalArgumentException.class);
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
