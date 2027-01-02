// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Finds the statements of a source that write one of some tables, see {@link SqlRules#writesTo(String, Set, SqlRules.WriteCalls)}. The
 * patterns read the text that {@link #sqlText} makes of a Java source: its strings without their inner quotes and comments, joined
 * strings as one, string constants in place of their names, and one space for any white space.
 */
final class TableWrites {

    /**
     * A table name with an optional schema; the group is the name without the schema. It is no whole name when the text goes on
     * with a format mark, or when its literal is joined to an expression.
     */
    private static final String TABLE = "(?:[a-z_]\\w*+ ?\\. ?)?([a-z_]\\w*+)(?![%{$]| ?\\.|\" ?\\+)";
    /** What stands where a table is expected and is no name that the scan can read; the group is the expression. */
    private static final String UNREADABLE = "(?:\\w*+\" ?\\+ ?)?([\\w.]+(?![\\w.%{$])|\\S+)";
    /**
     * In lower case, "update" is also a word of messages and a name in Java: there a SET must follow it, or it starts a literal
     * that ends with the verb or its table, so the statement goes on elsewhere. A parenthesis may follow a verb without a space;
     * after a single lower-case word that is read as SQL only at the start of a literal, because it is a call in Java. The words
     * of a row lock, of a conflict clause and of a foreign key are no verb.
     */
    private static final Pattern MUTATING_VERB = Pattern.compile(
            "(?i)\\b((?<!\\bfor )(?<!\\bkey )(?<!\\bon )(?<!\\bdo )(?:(?-i:UPDATE)|update(?=[^;]*\\bset )"
                    + "|(?<=\" ?)update(?= (?:only )?(?:[\\w.]++(?: (?:as )?\\w++)?)? ?\"))"
                    + "|delete from|merge into|truncate(?: table)?)"
                    + "(?= |(?=\\()(?<=(?-i:UPDATE|TRUNCATE)|delete from|merge into|truncate table|\" ?update|\" ?truncate))");
    private static final Pattern TARGET = Pattern.compile("(?i)\\G ?(?:only\\b ?)?(?:\\( ?)?(?:" + TABLE + "|" + UNREADABLE + ")");
    private static final Pattern NEXT_TARGET = Pattern.compile("\\G ?\\*? ?\\)? ?,");
    private static final Pattern INSERT = Pattern.compile("(?i)\\binsert into (?:" + TABLE + "|" + UNREADABLE + ")");
    private static final Pattern BEFORE_INSERT = Pattern.compile("(?i)(?=\\binsert into )");
    private static final Pattern CONFLICT_UPDATE =
            Pattern.compile("(?i)\\bon conflict\\b.*?\\bdo update\\b|\\bon duplicate key update\\b");
    /** The rest of a statement, up to the semicolon outside the literals; it goes back into the stack once per literal only. */
    private static final Pattern STATEMENT_REST = Pattern.compile("[^\";]*+(?:\"[^\"]*+\"[^\";]*+)*+");
    /** {@code SqlMerge.into} a table; the first group is the variable that is given the builder, when there is one. */
    private static final Pattern MERGE_CALL = Pattern.compile("(?:(?<!\\w)(\\w++) ?= ?)?\\bSqlMerge\\.into ?\\( ?[^,;]+?, ?"
            + "(?:(?i:\"" + TABLE + "\")|([^,()]+))\\)");
    private static final Pattern UPSERT_RUN = Pattern.compile("\\. ?upsert ?\\(");
    private static final Pattern STRING_CONSTANT =
            Pattern.compile("\\b(?:static\\s+final|final\\s+static)\\s+String\\s+(\\w+)\\s*=\\s*\"([^\"]*)\"\\s*;");
    /** What follows a name that is given a value: an assignment or an append, up to the semicolon outside the literals. */
    private static final String ASSIGNED_OR_APPENDED = "\\s*(?:\\+?=(?!=)|\\.\\s*append\\s*\\()((?:\"[^\"]*\"|[^\";])*+);";
    private static final Pattern JAVA_ESCAPE = Pattern.compile("(?s)\\\\(?:u+([0-9a-fA-F]{4})|[0-7]{1,3}|.)");
    private static final Pattern LITERAL = Pattern.compile("\"[^\"]*\"");
    /** A literal, or a name that is neither qualified, called nor assigned. */
    private static final Pattern LITERAL_OR_NAME =
            Pattern.compile("\"[^\"]*\"|(?<![\\w.])[A-Za-z_]\\w*+(?!\\s*\\()(?!\\s*=[^=])");
    private static final Pattern CONCATENATION = Pattern.compile("\"\\s*\\+\\s*\"");
    private static final Pattern QUOTED_VALUE = Pattern.compile("'[^']*+'");
    /** A quoted value, a comment to the end of the line, or the start of a block comment. */
    private static final Pattern SQL_TEXT_OR_COMMENT = Pattern.compile("'[^']*'|--[^\\n\\r]*|/\\*");
    private static final Pattern COMMENT_MARK = Pattern.compile("/\\*|\\*/");
    private static final Pattern NOT_ON_TABLES = Pattern.compile("^(?:schema|sequence|database|function|all) ");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private final Set<String> tables;
    private final List<Pattern> upsertCalls;
    private final List<Pattern> insertCalls;

    TableWrites(Set<String> tables, SqlRules.WriteCalls calls) {
        this.tables = tables.stream().map(table -> table.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        this.upsertCalls = calls.upserts().stream().sorted().map(TableWrites::callOf).toList();
        this.insertCalls = calls.inserts().stream().sorted().map(TableWrites::callOf).toList();
    }

    /** The first argument of a call; the declaration of the method, whose first word is a type, is no call. */
    private static Pattern callOf(String name) {
        return Pattern.compile("\\b" + Pattern.quote(name) + " ?\\( ?(?i:\"" + TABLE + "\" ?[,)]|(?!String )([^,]+),)");
    }

    /** The writes of a Java source. */
    Set<SqlRules.Write> ofJava(String source) {
        return of(sqlText(source));
    }

    /** The writes of one statement of a SQL file, which has no comments. */
    Set<SqlRules.Write> ofStatement(String statement) {
        String values = QUOTED_VALUE.matcher(statement.replace("\"", "")).replaceAll("''");
        return of("\"" + WHITESPACE.matcher(values).replaceAll(" ") + "\"");
    }

    private Set<SqlRules.Write> of(String text) {
        Set<SqlRules.Write> writes = new LinkedHashSet<>();
        Matcher matcher = MUTATING_VERB.matcher(text);
        while (matcher.find()) {
            String verb = matcher.group(1).split(" ")[0].toUpperCase(Locale.ROOT);
            Matcher target = TARGET.matcher(text);
            Matcher next = NEXT_TARGET.matcher(text);
            int at = matcher.end();
            while (target.find(at)) {
                add(writes, verb, target.group(1), target.group(2));
                // only TRUNCATE and DELETE take a list of tables; behind an expression, the comma of a DELETE is taken for one of the code
                boolean listed = "TRUNCATE".equals(verb) || "DELETE".equals(verb) && target.group(1) != null;
                if (!listed || !next.find(target.end())) {
                    break;
                }
                at = next.end();
            }
        }
        // an INSERT reaches to the next one: its conflict clause may be appended by a later statement of the code
        long quotes = 0;
        for (String insert : BEFORE_INSERT.split(text)) {
            // a part that starts inside a literal gets its opening quote back, so that the names behind it are read as code
            String code = quotes % 2 == 0 ? insert : "\"" + insert;
            quotes += insert.chars().filter(c -> c == '"').count();
            Matcher into = INSERT.matcher(insert);
            if (into.find()) {
                boolean updates = CONFLICT_UPDATE.matcher(insert + " " + namedValues(code, text)).find();
                add(writes, updates ? "UPSERT" : "INSERT", into.group(1), into.group(2));
            }
        }
        addCalls(writes, "UPSERT", upsertCalls, text);
        addCalls(writes, "INSERT", insertCalls, text);
        Matcher merge = MERGE_CALL.matcher(text);
        while (merge.find()) {
            String variable = merge.group(1);
            boolean upsert = upsertFollows(text, merge.end()) || variable != null && upsertOn(variable, text);
            add(writes, upsert ? "UPSERT" : "INSERT", merge.group(2), merge.group(3));
        }
        return writes;
    }

    private void addCalls(Set<SqlRules.Write> writes, String verb, List<Pattern> calls, String text) {
        for (Pattern pattern : calls) {
            Matcher call = pattern.matcher(text);
            while (call.find()) {
                add(writes, verb, call.group(1), call.group(2));
            }
        }
    }

    /** Whether some statement calls {@code upsert} on the variable, directly or at the end of a chain of calls. */
    private static boolean upsertOn(String variable, String text) {
        return Pattern.compile("(?<!\\w)" + variable + "(?= ?\\.)").matcher(text).results()
                .anyMatch(use -> upsertFollows(text, use.end()));
    }

    /** Whether {@code upsert} is called between {@code from} and the end of its statement. */
    private static boolean upsertFollows(String text, int from) {
        Matcher rest = STATEMENT_REST.matcher(text).region(from, text.length());
        return rest.lookingAt() && UPSERT_RUN.matcher(text).region(from, rest.end()).find();
    }

    /** A table that cannot be read is always one of them: nothing shows that it may be written. */
    private void add(Set<SqlRules.Write> writes, String verb, @Nullable String table, @Nullable String expression) {
        if (table == null) {
            writes.add(new SqlRules.Write(verb, String.valueOf(expression).strip()));
        } else {
            String name = table.toLowerCase(Locale.ROOT);
            if (tables.contains(name)) {
                writes.add(new SqlRules.Write(verb, name));
            }
        }
    }

    private static String sqlText(String source) {
        String text = joinLiterals(CodingScan.LEXEME.matcher(source)
                .replaceAll(lexeme -> Matcher.quoteReplacement(readableLexeme(lexeme.group()))));
        String before;
        do {
            before = text;
            Map<String, String> constants = new HashMap<>();
            Matcher constant = STRING_CONSTANT.matcher(before);
            while (constant.find()) {
                constants.put(constant.group(1), "\"" + constant.group(2) + "\"");
            }
            text = joinLiterals(LITERAL_OR_NAME.matcher(before)
                    .replaceAll(part -> Matcher.quoteReplacement(constants.getOrDefault(part.group(), part.group()))));
        } while (!text.equals(before));
        String read = LITERAL.matcher(text).replaceAll(literal -> Matcher.quoteReplacement(
                QUOTED_VALUE.matcher(withoutSqlComments(literal.group())).replaceAll("''")));
        return WHITESPACE.matcher(read).replaceAll(" ");
    }

    /**
     * A comment becomes a space and a character becomes an empty one; a string keeps its text without the double quotes in it, so
     * its end is the next double quote.
     */
    private static String readableLexeme(String lexeme) {
        if (lexeme.startsWith("/")) {
            return " ";
        }
        if (lexeme.startsWith("'")) {
            // Bare SQL has its values here: what is quoted is no statement.
            return "''";
        }
        String text = JAVA_ESCAPE.matcher(lexeme).replaceAll(escape -> Matcher.quoteReplacement(escape.group(1) == null
                ? escape.group().translateEscapes() : Character.toString(Integer.parseInt(escape.group(1), 16))));
        return "\"" + text.replace("\"", "") + "\"";
    }

    private static String joinLiterals(String text) {
        return CONCATENATION.matcher(text).replaceAll("");
    }

    /** The SQL without its comments; a semicolon inside a quoted value becomes a space, so each one left ends a statement. */
    private static String withoutSqlComments(String sql) {
        StringBuilder kept = new StringBuilder();
        Matcher part = SQL_TEXT_OR_COMMENT.matcher(sql);
        int from = 0;
        while (part.find(from)) {
            kept.append(sql, from, part.start());
            from = part.end();
            if (part.group().startsWith("'")) {
                kept.append(part.group().replace(';', ' '));
            } else if (part.group().startsWith("-")) {
                kept.append(' ');
            } else {
                int end = blockCommentEnd(sql, from);
                kept.append(end < 0 ? part.group() : " ");
                from = end < 0 ? from : end;
            }
        }
        return kept.append(sql.substring(from)).toString();
    }

    /** The place behind the block comment that is open at {@code from}, or -1; block comments may be nested. */
    private static int blockCommentEnd(String sql, int from) {
        Matcher mark = COMMENT_MARK.matcher(sql);
        int depth = 1;
        for (boolean found = mark.find(from); found; found = mark.find()) {
            depth += mark.group().startsWith("/") ? 1 : -1;
            if (depth == 0) {
                return mark.end();
            }
        }
        return -1;
    }

    /**
     * What the source gives to the names that stand behind an INSERT, however they are declared and wherever: a conflict clause
     * may wait in a local variable.
     */
    private static String namedValues(String insert, String text) {
        StringBuilder values = new StringBuilder();
        Set<String> read = new HashSet<>();
        for (String name : namesIn(insert)) {
            if (read.add(name)) {
                values.append(valueOf(name, text, read));
            }
        }
        return values.toString();
    }

    /**
     * All that the source gives to the name, in the order of the source. A name inside such a value is replaced by its own value
     * in its place, so that the words of a statement keep their order; each name is replaced once. A value that is an INSERT of
     * its own is read as its own statement.
     */
    private static String valueOf(String name, String text, Set<String> read) {
        StringBuilder values = new StringBuilder();
        Matcher value = Pattern.compile("(?<![\\w.])" + name + ASSIGNED_OR_APPENDED).matcher(text);
        while (value.find()) {
            String given = value.group(1);
            if (!INSERT.matcher(given).find()) {
                values.append(LITERAL_OR_NAME.matcher(given).replaceAll(part -> Matcher.quoteReplacement(
                        part.group().startsWith("\"") || !read.add(part.group())
                                ? part.group() : valueOf(part.group(), text, read))));
            }
        }
        return values.toString();
    }

    private static List<String> namesIn(String code) {
        return LITERAL_OR_NAME.matcher(code).results().map(MatchResult::group).filter(part -> !part.startsWith("\"")).toList();
    }

    /** See {@link SqlRules#appendOnlyTables}. */
    static Set<String> appendOnlyTables(String grantsSql) {
        Set<String> granted = new LinkedHashSet<>();
        Set<String> changeable = new LinkedHashSet<>();
        for (String statement : withoutSqlComments(grantsSql).split(";")) {
            String grant = WHITESPACE.matcher(statement.strip()).replaceAll(" ").toLowerCase(Locale.ROOT);
            int on = grant.indexOf(" on ");
            int to = grant.indexOf(" to ", Math.max(on, 0));
            if (!grant.startsWith("grant ") || on < 0 || to < 0) {
                continue;
            }
            String named = grant.substring(on + " on ".length(), to).replaceFirst("^table ", "");
            if (NOT_ON_TABLES.matcher(named).find()) {
                continue;
            }
            String privileges = grant.substring("grant ".length(), on).toUpperCase(Locale.ROOT);
            boolean changes = privileges.contains("UPDATE") || privileges.contains("DELETE") || privileges.startsWith("ALL");
            for (String name : named.split(",")) {
                String table = name.substring(name.lastIndexOf('.') + 1).strip();
                granted.add(table);
                if (changes) {
                    changeable.add(table);
                }
            }
        }
        granted.removeAll(changeable);
        return Set.copyOf(granted);
    }
}
