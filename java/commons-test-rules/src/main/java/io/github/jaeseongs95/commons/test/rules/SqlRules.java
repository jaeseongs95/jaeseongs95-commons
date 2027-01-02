// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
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

    private static final String NAME = "(?:[a-z_]\\w*+\\s*+\\.\\s*+)?+\"?+([a-z_]\\w*+)\"?+";
    /**
     * A write: the verb and what it names. The words of a row lock, of a conflict clause and of a foreign key are no verb; a lower
     * case {@code update} needs its {@code SET}, because it is also a word of messages.
     */
    private static final Pattern WRITE = Pattern.compile("(?i)(?<!\\bFOR )(?<!\\bON )(?<!\\bDO )(?<!\\bKEY )\\b"
            + "(INSERT INTO|DELETE FROM|MERGE INTO|TRUNCATE(?: TABLE)?|(?-i:UPDATE)|update(?=[^;]*\\bset\\b))"
            + "(?![\\w.])\\s*+(?:ONLY\\b\\s*+)?+(?:\\(\\s*+)?+(?:" + NAME + "(?![%{$\\w])|(?=[\\w.]*+(?:$|%)))");
    private static final Pattern NEXT_TABLE = Pattern.compile("(?i)\\G\\s*+\\*?+\\s*+\\)?+\\s*+,\\s*+(?:ONLY\\b\\s*+)?+(?:\\(\\s*+)?+" + NAME);
    private static final Pattern CONFLICT_UPDATE = Pattern.compile("(?is)\\bON\\s+CONFLICT\\b.*?\\bDO\\s+UPDATE\\b");
    private static final Pattern LITERAL_OR_COMMENT = Pattern.compile("(?:'[^']*+')++|--[^\\n]*|/\\*(?s:.*?)\\*/");

    /**
     * The statements that write one of the tables: an {@code INSERT}, {@code UPDATE}, {@code DELETE}, {@code MERGE} or
     * {@code TRUNCATE}. A write whose table is not in the text, because it is joined or formatted in at run time, is one of them:
     * nothing shows that its table may be written. Table names are compared without case, and a name that only begins like one of
     * the tables is another table. A {@code SELECT} writes nothing.
     *
     * @param statements the statements
     * @param tables     the table names without schema
     * @return the statements that write one of them
     */
    public static List<SqlStatement> writesTo(List<SqlStatement> statements, Set<String> tables) {
        return matching(statements, tables, verb -> true);
    }

    /**
     * As {@link #writesTo}, but only the statements that change a row that exists: {@code UPDATE}, {@code DELETE},
     * {@code MERGE}, {@code TRUNCATE}, and an {@code INSERT} that updates on a conflict. This is what a table that is only
     * appended to may not have.
     *
     * @param statements the statements
     * @param tables     the table names without schema
     * @return the statements that change a row of one of them
     */
    public static List<SqlStatement> changesTo(List<SqlStatement> statements, Set<String> tables) {
        return matching(statements, tables, verb -> !"INSERT".equals(verb));
    }

    private static List<SqlStatement> matching(List<SqlStatement> statements, Set<String> tables, Predicate<String> verbs) {
        Set<String> wanted = tables.stream().map(table -> table.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        return statements.stream().filter(statement -> writes(statement.text(), wanted, verbs)).toList();
    }

    private static boolean writes(String statement, Set<String> tables, Predicate<String> verbs) {
        String text = LITERAL_OR_COMMENT.matcher(statement)
                .replaceAll(found -> found.group().startsWith("'") ? "''" : " ").replaceAll("\\s+", " ");
        Matcher write = WRITE.matcher(text);
        while (write.find()) {
            String verb = write.group(1).split(" ")[0].toUpperCase(Locale.ROOT);
            if ("INSERT".equals(verb) && CONFLICT_UPDATE.matcher(text).find()) {
                verb = "UPSERT";
            }
            String table = write.group(2);
            if (verbs.test(verb) && (table == null || tables.contains(table.toLowerCase(Locale.ROOT)))) {
                return true;
            }
            if ("TRUNCATE".equals(verb) && table != null) {
                Matcher next = NEXT_TABLE.matcher(text).region(write.end(), text.length());
                while (next.find()) {
                    if (verbs.test(verb) && tables.contains(next.group(1).toLowerCase(Locale.ROOT))) {
                        return true;
                    }
                }
            }
        }
        return false;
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
