// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Rules of the SQL that a build holds: which tables are written, what a portable schema file may hold, and that no value is
 * pasted into the text of a statement. The banned constructs of a portable schema are {@link SqlText.Banned}.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SqlRules {

    /**
     * What a schema may name and type.
     *
     * @param reservedNames names in lower case that no identifier may be
     * @param maxNameLength the longest identifier
     * @param columnType    what the type of a column, in upper case, has to match
     */
    public record SchemaPolicy(Set<String> reservedNames, int maxNameLength, Pattern columnType) {

        /** Keeps a copy of the names. */
        public SchemaPolicy {
            reservedNames = Set.copyOf(reservedNames);
        }
    }

    /**
     * One write of a table.
     *
     * @param verb  {@code INSERT}, {@code UPDATE}, {@code DELETE}, {@code MERGE}, {@code TRUNCATE}, or {@code UPSERT} for a
     *              statement that inserts a row or changes the one that is there
     * @param table the name of the table in lower case and without schema; where the name cannot be read, what stands in its place
     */
    public record Write(String verb, String table) {
    }

    /**
     * The methods of a build that make a write and take its table as their first argument. A declaration of such a method is no
     * call. Where the first argument is no name that the scan can read, the call is a write of the expression that stands there.
     *
     * @param upserts the names of the methods that insert a row or change the one that is there
     * @param inserts the names of the methods that only insert
     */
    public record WriteCalls(Set<String> upserts, Set<String> inserts) {

        /** Keeps a copy of the names. */
        public WriteCalls {
            upserts = Set.copyOf(upserts);
            inserts = Set.copyOf(inserts);
        }
    }

    /**
     * The writes of one of the tables in a Java source, or in a piece of it (bare SQL is read too; a double-quoted name only
     * inside a Java string). The statements are read however they are written: joined strings and text blocks, string constants of
     * the source, comments and any white space between the words, a list of tables of a {@code DELETE} or {@code TRUNCATE}, a
     * conflict clause that a later statement of the code appends, what {@code SqlMerge.into} a table makes and what a method of
     * {@code calls} makes. {@code SqlMerge.into} is an insert, whatever runs it later (also a batch of rows), and an upsert when
     * {@code upsert} follows it in its statement or is called on the variable that holds it. A write whose table the scan cannot read, because it is joined or formatted in at run time, is one
     * of them: nothing shows that its table may be written. Table names are compared without case. A {@code SELECT}, a row lock
     * and the words inside a quoted value write nothing.
     *
     * @param source the source
     * @param tables the table names without schema
     * @param calls  the methods of the build that make a write
     * @return the writes, each verb and table once
     */
    public static List<Write> writesTo(String source, Set<String> tables, WriteCalls calls) {
        return List.copyOf(new TableWrites(tables, calls).ofJava(source));
    }

    /**
     * As {@link #writesTo(String, Set, WriteCalls)}, but only the writes that change a row that exists: every verb but
     * {@code INSERT}. This is what a table that is only appended to may not have.
     *
     * @param source the source
     * @param tables the table names without schema
     * @param calls  the methods of the build that make a write
     * @return the changes, each verb and table once
     */
    public static List<Write> changesTo(String source, Set<String> tables, WriteCalls calls) {
        return changes(writesTo(source, tables, calls));
    }

    /**
     * The writes of one of the tables in the Java and SQL files under the roots, see {@link #writesTo(String, Set, WriteCalls)}. A
     * SQL file is read statement by statement.
     *
     * @param roots  folders or single files
     * @param tables the table names without schema
     * @param calls  the methods of the build that make a write
     * @return the writes of each file that has some
     * @throws IllegalArgumentException when the roots hold no Java or SQL file
     * @throws UncheckedIOException     when a file cannot be read
     */
    public static Map<Path, List<Write>> writesTo(List<Path> roots, Set<String> tables, WriteCalls calls) {
        TableWrites scan = new TableWrites(tables, calls);
        Map<Path, List<Write>> writes = new LinkedHashMap<>();
        for (Path file : SourceFiles.required(SourceFiles.under(roots, ".java", ".sql"), roots)) {
            Set<Write> found = new LinkedHashSet<>();
            if (file.toString().endsWith(".sql")) {
                SqlText.statements(List.of(file)).forEach(statement -> found.addAll(scan.ofStatement(statement.text())));
            } else {
                found.addAll(scan.ofJava(SourceFiles.read(file)));
            }
            if (!found.isEmpty()) {
                writes.put(file, List.copyOf(found));
            }
        }
        return writes;
    }

    /**
     * As {@link #writesTo(List, Set, WriteCalls)}, but only the writes that change a row that exists.
     *
     * @param roots  folders or single files
     * @param tables the table names without schema
     * @param calls  the methods of the build that make a write
     * @return the changes of each file that has some
     * @throws IllegalArgumentException when the roots hold no Java or SQL file
     * @throws UncheckedIOException     when a file cannot be read
     */
    public static Map<Path, List<Write>> changesTo(List<Path> roots, Set<String> tables, WriteCalls calls) {
        Map<Path, List<Write>> changed = new LinkedHashMap<>();
        writesTo(roots, tables, calls).forEach((file, writes) -> {
            List<Write> found = changes(writes);
            if (!found.isEmpty()) {
                changed.put(file, found);
            }
        });
        return changed;
    }

    private static List<Write> changes(List<Write> writes) {
        return writes.stream().filter(write -> !"INSERT".equals(write.verb())).toList();
    }

    /**
     * The tables that a file of grants gives without {@code UPDATE} and {@code DELETE}, all grants of a table taken together: the
     * tables that may only be appended to.
     *
     * @param grantsSql the SQL of the grants
     * @return the names of the tables in lower case and without schema
     */
    public static Set<String> appendOnlyTables(String grantsSql) {
        return TableWrites.appendOnlyTables(grantsSql);
    }

    private static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9_]*");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Set<String> STATEMENTS = Set.of("CREATE", "INSERT", "UPDATE", "DELETE", "ALTER", "DROP", "GRANT");
    private static final Set<String> CREATED = Set.of("TABLE", "INDEX", "UNIQUE");
    private static final Pattern DROP = Pattern.compile("(?i)DROP\\s+(?:TABLE|INDEX)\\s+([a-z][a-z0-9_]*)");
    private static final Pattern ALTER = Pattern.compile("(?is)ALTER\\s+TABLE\\s+(\\w+)\\s+"
            + "(ADD\\s+COLUMN|ALTER\\s+COLUMN|DROP\\s+COLUMN|ADD\\s+CONSTRAINT|DROP\\s+CONSTRAINT)\\s+(\\w+)\\s*(.*)");
    private static final Pattern ADDED_COLUMN = Pattern.compile("(?is)([A-Za-z]+(?:\\(\\d+(?:,\\d+)?\\))?)(\\s.*)?");
    private static final Pattern NEW_TYPE =
            Pattern.compile("(?i)SET\\s+DATA\\s+TYPE\\s+([A-Za-z]+(?:\\(\\d+(?:,\\d+)?\\))?)");
    private static final String NAMES = "\\s*\\(\\s*[a-z][a-z0-9_]*(\\s*,\\s*[a-z][a-z0-9_]*)*\\s*\\)";
    private static final Pattern PLAIN_CONSTRAINT = Pattern.compile("(?is)CHECK\\s*\\(.*\\)|UNIQUE" + NAMES
            + "|FOREIGN\\s+KEY" + NAMES + "\\s+REFERENCES\\s+[a-z][a-z0-9_]*" + NAMES);

    /**
     * What a file of a portable schema may not hold: a statement other than one that creates a table or an index, inserts,
     * updates or deletes rows, changes or drops plainly, or grants; a database object that is no table or index; a session
     * statement; a {@code DROP} with anything after the name; an {@code ALTER TABLE} that does more than add a column of a plain
     * type, give a column another, add a constraint of plain clauses or drop a column or a constraint; a name that is not in
     * lower case, is too long, quoted or reserved; a column type that the policy does not allow; a column of a key that may be
     * null; and an index that is not a plain list of columns. The syntax of one database product is found by
     * {@link SqlText#findings}.
     *
     * @param file   one schema file
     * @param policy the names and types that are allowed
     * @return one text per finding, which begins with the name of the file
     */
    public static List<String> schemaProblems(SqlText file, SchemaPolicy policy) {
        List<String> problems = new ArrayList<>();
        file.findings(SqlText.Group.DDL_OBJECT, SqlText.Group.SESSION_STATEMENT)
                .forEach(banned -> problems.add(banned.name()));
        String stripped = file.stripped();
        for (String statement : Stream.of(stripped.split(";")).map(String::strip).filter(one -> !one.isEmpty()).toList()) {
            String[] words = WHITESPACE.split(statement);
            String first = words[0].toUpperCase(Locale.ROOT);
            boolean allowed = STATEMENTS.contains(first) && switch (first) {
                case "CREATE" -> words.length > 1 && CREATED.contains(words[1].toUpperCase(Locale.ROOT));
                case "DROP" -> plainDrop(statement, policy);
                case "ALTER" -> plainAlter(statement, policy);
                default -> true;
            };
            if (!allowed) {
                problems.add("statement not allowed: " + WHITESPACE.matcher(statement).replaceAll(" "));
            }
        }
        if (stripped.contains("\"")) {
            problems.add("quoted identifier");
        }
        DdlModel model = DdlModel.parse(stripped);
        model.identifiers().stream().filter(name -> !plainName(name, policy))
                .forEach(name -> problems.add("name not allowed: " + name));
        for (DdlModel.Table table : model.tables()) {
            table.columns().stream().filter(column -> !policy.columnType().matcher(column.type()).matches())
                    .forEach(column -> problems.add("column type not allowed: " + table.name() + "." + column.name() + " "
                            + column.type()));
            table.constraints().stream().filter(key -> "PRIMARY KEY".equals(key.kind()) || "UNIQUE".equals(key.kind()))
                    .flatMap(key -> key.columns().stream())
                    .filter(name -> table.columns().stream()
                            .noneMatch(column -> column.name().equals(name) && column.notNull()))
                    .forEach(name -> problems.add("column of a key may be null: " + table.name() + "." + name));
        }
        model.indexes().forEach(index -> index.columns().stream()
                .filter(column -> !IDENTIFIER.matcher(column.replaceFirst(" DESC$", "")).matches())
                .forEach(column -> problems.add("index on more than columns: " + index.name() + " (" + column + ")")));
        return problems.stream().map(problem -> file.name() + ": " + problem).toList();
    }

    private static boolean plainName(String name, SchemaPolicy policy) {
        return IDENTIFIER.matcher(name).matches() && name.length() <= policy.maxNameLength()
                && !policy.reservedNames().contains(name);
    }

    private static boolean plainDrop(String statement, SchemaPolicy policy) {
        Matcher drop = DROP.matcher(statement);
        return drop.matches() && plainName(drop.group(1), policy);
    }

    private static boolean plainAlter(String statement, SchemaPolicy policy) {
        Matcher alter = ALTER.matcher(statement);
        if (!alter.matches() || !plainName(alter.group(1), policy) || !plainName(alter.group(3), policy)) {
            return false;
        }
        String rest = alter.group(4);
        return switch (WHITESPACE.matcher(alter.group(2)).replaceAll(" ").toUpperCase(Locale.ROOT)) {
            case "ADD COLUMN" -> plainType(ADDED_COLUMN.matcher(rest), policy);
            case "ALTER COLUMN" -> plainType(NEW_TYPE.matcher(rest), policy);
            case "ADD CONSTRAINT" -> PLAIN_CONSTRAINT.matcher(rest).matches();
            default -> rest.isEmpty();
        };
    }

    private static boolean plainType(Matcher definition, SchemaPolicy policy) {
        return definition.matches() && policy.columnType().matcher(definition.group(1).toUpperCase(Locale.ROOT)).matches();
    }

    /**
     * The expressions under the roots whose value becomes a part of the text of a statement where a bind parameter belongs, see
     * {@link JavaSource#pastedValues}. A build that allows some by name filters the answer.
     *
     * @param roots            folders or single files of Java sources
     * @param parameterClasses the simple names of classes whose static methods give only text that the author wrote
     * @return the expressions of each file that has some
     * @throws IllegalArgumentException when the roots hold no Java file
     * @throws UncheckedIOException     when a file cannot be read
     */
    public static Map<Path, List<String>> pastedValues(List<Path> roots, String... parameterClasses) {
        Map<Path, List<String>> pasted = new LinkedHashMap<>();
        for (Path file : SourceFiles.required(SourceFiles.under(roots, ".java"), roots)) {
            try {
                List<String> found = new JavaSource(Files.readString(file)).pastedValues(parameterClasses);
                if (!found.isEmpty()) {
                    pasted.put(file, found);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return pasted;
    }
}
