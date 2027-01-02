// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.rules;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * SQL text for the static ANSI checks. {@link #stripped()} removes comments and string literals first, so a banned word
 * inside a comment, a literal or an identifier is not a finding; matching is word based and case-insensitive. A text is made of
 * parts, each on its own: a schema file is one part and a Java source has one for each of its strings, so that a quote or the
 * start of a comment in one string hides nothing of another.
 *
 * @param name  what the text is from, such as a file name
 * @param parts its parts
 */
public record SqlText(String name, List<String> parts) {

    private static final Pattern LINE_COMMENT = Pattern.compile("--[^\\n]*");
    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    /**
     * A literal, in which a quote is written twice: the quoted runs that follow each other with nothing in between. The engine
     * repeats once for each run, not for each character, so a long literal does not exhaust the stack.
     */
    private static final Pattern LITERAL = Pattern.compile("(?:'[^']*+')++");

    /**
     * The groups of bans. {@code UNUSED_STANDARD_SYNTAX} is in the SQL standard: it is banned because a portable schema does
     * without it, not because it belongs to one vendor.
     */
    public enum Group {
        /** Syntax of one database product. */
        VENDOR_SYNTAX,
        /** Syntax of the standard that a portable schema does without. */
        UNUSED_STANDARD_SYNTAX,
        /** Objects that are not a table or an index. */
        DDL_OBJECT,
        /** Statements that set the state of a session. */
        SESSION_STATEMENT,
        /** The time of the database server. */
        TIME_FUNCTION
    }

    /** One banned construct with the pattern that finds it. */
    public enum Banned {
        /** {@code LIMIT}. */
        LIMIT(Group.VENDOR_SYNTAX, "\\bLIMIT\\b"),
        /** {@code ROWNUM}. */
        ROWNUM(Group.VENDOR_SYNTAX, "\\bROWNUM\\b"),
        /** {@code TOP}. */
        TOP(Group.VENDOR_SYNTAX, "\\bTOP\\b"),
        /** {@code ILIKE}. */
        ILIKE(Group.VENDOR_SYNTAX, "\\bILIKE\\b"),
        /** {@code REGEX_OPERATOR}. */
        REGEX_OPERATOR(Group.VENDOR_SYNTAX, "!~|~\\*?"),
        /** {@code CAST_OPERATOR}. */
        CAST_OPERATOR(Group.VENDOR_SYNTAX, "::"),
        /** {@code RETURNING}. */
        RETURNING(Group.VENDOR_SYNTAX, "\\bRETURNING\\b"),
        /** {@code ON_CONFLICT}. */
        ON_CONFLICT(Group.VENDOR_SYNTAX, "\\bON\\s+CONFLICT\\b"),
        /** {@code MERGE}. */
        MERGE(Group.UNUSED_STANDARD_SYNTAX, "\\bMERGE\\b"),
        /** {@code ON_DUPLICATE_KEY}. */
        ON_DUPLICATE_KEY(Group.VENDOR_SYNTAX, "\\bON\\s+DUPLICATE\\s+KEY\\b"),
        /** {@code FOR_UPDATE_OR_SHARE}. */
        FOR_UPDATE_OR_SHARE(Group.VENDOR_SYNTAX, "\\bFOR\\s+(UPDATE|SHARE)\\b"),
        /** {@code JSON_FUNCTION}. */
        JSON_FUNCTION(Group.VENDOR_SYNTAX, "\\bJSONB?\\b|\\bJSON_\\w+"),
        /** {@code ARRAY_FUNCTION}. */
        ARRAY_FUNCTION(Group.VENDOR_SYNTAX, "\\b(UNNEST|ARRAY_AGG|STRING_AGG)\\b"),
        /** {@code NOW_FUNCTION}. */
        NOW_FUNCTION(Group.VENDOR_SYNTAX, "\\bNOW\\s*\\("),
        /** {@code UUID_FUNCTION}. */
        UUID_FUNCTION(Group.VENDOR_SYNTAX, "\\bGEN_RANDOM_UUID\\b"),
        /** {@code ADVISORY_LOCK}. */
        ADVISORY_LOCK(Group.VENDOR_SYNTAX, "\\bPG_ADVISORY\\w*"),
        /** {@code SEQUENCE_CALL}. */
        SEQUENCE_CALL(Group.VENDOR_SYNTAX, "\\b(NEXTVAL|CURRVAL)\\b|\\bNEXT\\s+VALUE\\s+FOR\\b"),
        /** {@code NULLS_NOT_DISTINCT}. */
        NULLS_NOT_DISTINCT(Group.UNUSED_STANDARD_SYNTAX, "\\bNULLS\\s+NOT\\s+DISTINCT\\b"),
        /** {@code PARTIAL_INDEX}. */
        PARTIAL_INDEX(Group.VENDOR_SYNTAX, "\\bCREATE\\s+(UNIQUE\\s+)?INDEX\\b[^;]*\\bWHERE\\b"),
        /** {@code TIMESTAMP_LITERAL}. */
        TIMESTAMP_LITERAL(Group.UNUSED_STANDARD_SYNTAX, "\\b(?:TIMESTAMP|DATE|TIME)\\s*''"),
        /** {@code SELECT_WITHOUT_FROM}. */
        SELECT_WITHOUT_FROM(Group.VENDOR_SYNTAX, "(?s)\\bSELECT\\b(?:(?!\\bFROM\\b|\\bSELECT\\b|;).)*?\\bWHERE\\b"),
        /** {@code TRIGGER}. */
        TRIGGER(Group.DDL_OBJECT, "\\bCREATE\\s+(OR\\s+REPLACE\\s+)?TRIGGER\\b"),
        /** {@code PROCEDURE}. */
        PROCEDURE(Group.DDL_OBJECT, "\\bCREATE\\s+(OR\\s+REPLACE\\s+)?PROCEDURE\\b"),
        /** {@code FUNCTION}. */
        FUNCTION(Group.DDL_OBJECT, "\\bCREATE\\s+(OR\\s+REPLACE\\s+)?FUNCTION\\b"),
        /** {@code VIEW}. */
        VIEW(Group.DDL_OBJECT, "\\bCREATE\\s+(OR\\s+REPLACE\\s+)?VIEW\\b"),
        /** {@code SEQUENCE}. */
        SEQUENCE(Group.DDL_OBJECT, "\\bCREATE\\s+SEQUENCE\\b"),
        /** {@code EXTENSION}. */
        EXTENSION(Group.DDL_OBJECT, "\\bCREATE\\s+EXTENSION\\b"),
        /** {@code ROLE}. */
        ROLE(Group.DDL_OBJECT, "\\bCREATE\\s+ROLE\\b"),
        /** {@code IDENTITY}. */
        IDENTITY(Group.DDL_OBJECT, "\\b(IDENTITY|GENERATED|SERIAL|BIGSERIAL|AUTO_INCREMENT)\\b"),
        /** {@code DO_BLOCK}. */
        DO_BLOCK(Group.DDL_OBJECT, "\\bDO\\s+\\$"),
        /* SET as the first word of a statement: the SET clause of an UPDATE may start a line, but no statement */
        /** {@code SET_STATEMENT}. */
        SET_STATEMENT(Group.SESSION_STATEMENT, "(?:\\A|;)\\s*+SET\\b"),
        /** {@code ALTER_SESSION}. */
        ALTER_SESSION(Group.SESSION_STATEMENT, "\\bALTER\\s+SESSION\\b"),
        /** {@code PRAGMA}. */
        PRAGMA(Group.SESSION_STATEMENT, "\\bPRAGMA\\b"),
        /** {@code COMMENT_ON}. */
        COMMENT_ON(Group.SESSION_STATEMENT, "\\bCOMMENT\\s+ON\\b"),
        /** {@code CURRENT_TIME_FUNCTION}. */
        CURRENT_TIME_FUNCTION(Group.TIME_FUNCTION,
                "\\b(CURRENT_TIMESTAMP|LOCALTIMESTAMP|CURRENT_DATE|CURRENT_TIME|LOCALTIME|SYSDATE|GETDATE)\\b");

        private final Group group;
        private final Pattern pattern;

        Banned(Group group, String regex) {
            this.group = group;
            this.pattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
        }

        /**
         * The group of this ban.
         *
         * @return the group
         */
        public Group group() {
            return group;
        }

        boolean foundIn(String stripped) {
            return pattern.matcher(stripped).find();
        }
    }

    private static final String NEXT_PART = ";\n";

    /**
     * A text of one part.
     *
     * @param name what the text is from
     * @param text the SQL
     */
    public SqlText(String name, String text) {
        this(name, List.of(text));
    }

    /**
     * The parts as they are written, one after the other with a {@code ;} between them.
     *
     * @return the text
     */
    public String raw() {
        return String.join(NEXT_PART, parts);
    }

    /**
     * The text without comments and string literals (a literal becomes an empty one).
     *
     * @return the text
     */
    public String stripped() {
        return parts.stream().map(SqlText::stripped).collect(Collectors.joining(NEXT_PART));
    }

    private static String stripped(String raw) {
        String noBlock = BLOCK_COMMENT.matcher(raw).replaceAll(" ");
        return LITERAL.matcher(LINE_COMMENT.matcher(noBlock).replaceAll(" ")).replaceAll("''");
    }

    /**
     * The bans of {@code groups} that this text violates.
     *
     * @param groups the groups to look for
     * @return the bans that are found
     */
    public Set<Banned> findings(Set<Group> groups) {
        String text = stripped();
        return Arrays.stream(Banned.values()).filter(b -> groups.contains(b.group())).filter(b -> b.foundIn(text))
                .collect(() -> EnumSet.noneOf(Banned.class), EnumSet::add, EnumSet::addAll);
    }

    /**
     * As {@link #findings(Set)}.
     *
     * @param groups the groups to look for
     * @return the bans that are found
     */
    public Set<Banned> findings(Group... groups) {
        return findings(Set.copyOf(List.of(groups)));
    }

    /** A literal or a comment of a SQL file. */
    private static final Pattern LITERAL_OR_COMMENT = Pattern.compile("(?:'[^']*+')++|--[^\\n]*|/\\*(?s:.*?)\\*/");

    /**
     * The statements under the roots: of a Java file every string that is written in it, strings that are joined as one (read by
     * {@link JavaSource}, a {@code static final String} of the same file filled in), and of a SQL file every statement without
     * its comments. Not every string of a Java file is SQL; the rules that take the statements look for the forms of SQL.
     *
     * @param roots folders or single files
     * @return the statements with their files and lines
     * @throws IllegalArgumentException when the roots hold no Java or SQL file
     * @throws UncheckedIOException     when a file cannot be read
     */
    public static List<SqlStatement> statements(List<Path> roots) {
        List<SqlStatement> statements = new ArrayList<>();
        for (Path file : SourceFiles.required(SourceFiles.under(roots, ".java", ".sql"), roots)) {
            String text = read(file);
            if (file.toString().endsWith(".sql")) {
                ofSql(file, text, statements);
            } else {
                JavaSource.literals(text).forEach(literal -> statements
                        .add(new SqlStatement(file, Math.toIntExact(literal.line()), literal.text())));
            }
        }
        return statements;
    }

    /** Splits at each semicolon that is outside literals and comments. */
    private static void ofSql(Path file, String sql, List<SqlStatement> statements) {
        String code = LITERAL_OR_COMMENT.matcher(sql).replaceAll(match -> Matcher.quoteReplacement(
                match.group().startsWith("'") ? match.group().replace(';', ' ') : match.group().replaceAll("[^\\n]", " ")));
        int from = 0;
        while (from < code.length()) {
            int semicolon = code.indexOf(';', from);
            int end = semicolon < 0 ? code.length() : semicolon;
            int first = from;
            while (first < end && Character.isWhitespace(code.charAt(first))) {
                first++;
            }
            if (first < end) {
                statements.add(new SqlStatement(file, Math.toIntExact(SourceFiles.lineOf(code, first)),
                        code.substring(first, end).strip()));
            }
            from = end + 1;
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
