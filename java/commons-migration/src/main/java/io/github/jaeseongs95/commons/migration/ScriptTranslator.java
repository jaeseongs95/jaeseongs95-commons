// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * Translates a migration script into the SQL spelling accepted by a target database. A script that has run is never edited (its digest is recorded in the history), so forms a
 * product rejects are rewritten here, and portable scripts use placeholders resolved strictly from {@link ColumnTypes} and {@link DdlSyntax}. This class knows no specific DBMS:
 * an ANSI phrase whose target spelling already matches the script is left untouched, and {@code NOT NULL DEFAULT x} is reordered to the standard {@code DEFAULT x NOT NULL}.
 * Foreign key referential actions such as {@code ON DELETE CASCADE} are preserved as written.
 *
 * <p>Supported placeholders (matched case-insensitively inside SQL code spans only):
 * <ul>
 *   <li>Data types (13): {@code ${boolean}}, {@code ${smallint}}, {@code ${integer}}, {@code ${bigint}}, {@code ${decimal(p, s)}}, {@code ${char(n)}}, {@code ${varchar(n)}},
 *       {@code ${nvarchar(n)}}, {@code ${clob}}, {@code ${date}}, {@code ${timestamp}}, {@code ${varbinary(n)}}, {@code ${blob}}</li>
 *   <li>Boolean literals and identity: {@code ${true}}, {@code ${false}}, {@code ${identity}}</li>
 *   <li>Functions/DDL (2): {@code ${empty_text(col)}}, {@code ${drop_index(schema, table, index)}}</li>
 * </ul>
 * Any unrecognized {@code ${...}} token remaining inside a SQL code span fails closed with {@link IllegalArgumentException}; tokens inside string literals, quoted identifiers,
 * and comments are never modified or rejected.
 *
 * <p>{@code DROP COLUMN} and {@code ALTER COLUMN .. SET NOT NULL} statements are left in the text because their target spelling can depend on live catalog metadata at execution
 * time ({@link #columnDrops}, {@link #notNulls}).
 */
public final class ScriptTranslator {
    /** One {@code ALTER TABLE t DROP COLUMN ...} statement of a translated script: where it starts, where it ends (after its semicolon), the table and the columns as written. */
    record ColumnDrop(int start, int end, @Untainted String table, List<@Untainted String> columns) implements TableChange {
    }

    /** One {@code ALTER TABLE t ALTER COLUMN c SET NOT NULL} statement of a translated script, placed as a {@link ColumnDrop} is. */
    record NotNull(int start, int end, @Untainted String table, @Untainted String column) implements TableChange {
    }

    /** A statement of a translated script that the runner spells at its turn. */
    sealed interface TableChange permits ColumnDrop, NotNull {
        int start();

        int end();

        @Untainted String table();
    }

    /** One statement of a script: from its first character that is no blank and no comment to its semicolon (not included), and its text without comments. */
    record Sentence(int start, int end, boolean terminated, @Untainted String code) {
    }

    /** The opening delimiter of a dollar quoted string; a tag is written as an unquoted identifier without a dollar sign. */
    private static final Pattern DOLLAR_DELIMITER = Pattern.compile("\\$(?:[\\p{L}_][\\p{L}\\p{M}\\p{N}_]*+)?+\\$");

    /**
     * Where the dollar quoted string that opens at {@code from} ends (after its closing delimiter), or -1 when none opens there. A dollar sign that follows a character of an
     * identifier is part of the identifier, and one whose delimiter is never closed is an ordinary character.
     */
    private static int dollarQuoteEnd(String sql, int from) {
        if (sql.charAt(from) != '$') {
            return -1;
        }
        if (from > 0) {
            char before = sql.charAt(from - 1);
            if (before == '_' || before == '$' || Character.isLetterOrDigit(before)) {
                return -1;
            }
        }
        Matcher opening = DOLLAR_DELIMITER.matcher(sql).region(from, sql.length());
        if (!opening.lookingAt()) {
            return -1;
        }
        int closing = sql.indexOf(opening.group(), opening.end());
        return closing < 0 ? -1 : closing + opening.group().length();
    }

    /** Whether the script has a dollar quoted string in its code. */
    static boolean hasDollarQuotes(String script, boolean dollarQuotes) {
        if (!dollarQuotes) {
            return false;
        }
        SqlSpans spans = SqlSpans.of(script, true);
        for (int at = script.indexOf('$'); at >= 0; at = script.indexOf('$', at + 1)) {
            if (spans.isInDollarOpening(script, at)) {
                return true;
            }
        }
        return false;
    }

    /** Single-pass SQL lexer classifying every character offset as code, string literal, quoted identifier, or comment. */
    private record SqlSpans(byte[] kind) {
        private static final byte CODE = 0;
        private static final byte STRING = 1;
        private static final byte IDENTIFIER = 2;
        private static final byte COMMENT = 3;
        private static final byte PLACEHOLDER_SPAN = 4;

        private static SqlSpans of(String sql, boolean dollarQuotes) {
            int length = sql.length();
            byte[] kind = new byte[length];
            int i = 0;
            while (i < length) {
                char c = sql.charAt(i);
                if (c == '-' && i + 1 < length && sql.charAt(i + 1) == '-') {
                    int end = sql.indexOf('\n', i + 2);
                    int stop = end < 0 ? length : end;
                    for (int j = i; j < stop; j++) {
                        kind[j] = COMMENT;
                    }
                    i = stop;
                } else if (c == '/' && i + 1 < length && sql.charAt(i + 1) == '*') {
                    int end = sql.indexOf("*/", i + 2);
                    int stop = end < 0 ? length : end + 2;
                    for (int j = i; j < stop; j++) {
                        kind[j] = COMMENT;
                    }
                    i = stop;
                } else if (c == '\'' || c == '"') {
                    byte spanKind = c == '\'' ? STRING : IDENTIFIER;
                    kind[i++] = spanKind;
                    while (i < length) {
                        char ch = sql.charAt(i);
                        kind[i++] = spanKind;
                        if (ch == c) {
                            if (i < length && sql.charAt(i) == c) {
                                kind[i++] = spanKind;
                            } else {
                                break;
                            }
                        }
                    }
                } else if (c == '$' && i + 1 < length && sql.charAt(i + 1) == '{') {
                    int end = sql.indexOf('}', i + 2);
                    int stop = end < 0 ? length : end + 1;
                    for (int j = i; j < stop; j++) {
                        kind[j] = PLACEHOLDER_SPAN;
                    }
                    i = stop;
                } else {
                    int stop = dollarQuotes ? dollarQuoteEnd(sql, i) : -1;
                    if (stop < 0) {
                        i++;
                    } else {
                        while (i < stop) {
                            kind[i++] = STRING;
                        }
                    }
                }
            }
            return new SqlSpans(kind);
        }

        boolean isOutsideCode(int index) {
            return index < 0 || index >= kind.length || kind[index] != CODE;
        }

        boolean isInLiteralOrComment(int index) {
            return index < 0 || index >= kind.length
                    || kind[index] == STRING || kind[index] == IDENTIFIER || kind[index] == COMMENT;
        }

        /** Whether a dollar quoted string opens at {@code index}: a literal begins there with a dollar sign. */
        boolean isInDollarOpening(String sql, int index) {
            return kind[index] == STRING && sql.charAt(index) == '$' && (index == 0 || kind[index - 1] != STRING) && dollarQuoteEnd(sql, index) >= 0;
        }

        boolean isFollowedByStringLiteral(String sql, int from) {
            int i = skipSpaceAndComments(sql, from);
            return i < kind.length && kind[i] == STRING;
        }

        boolean isFollowedByOpenParen(String sql, int from) {
            int i = skipSpaceAndComments(sql, from);
            return i < kind.length && kind[i] == CODE && sql.charAt(i) == '(';
        }

        boolean isFollowedByTimeZone(String sql, int from) {
            int i = skipSpaceAndComments(sql, from);
            int next = matchKeyword(sql, i, "WITH");
            boolean isWith = next >= 0;
            if (!isWith) {
                next = matchKeyword(sql, i, "WITHOUT");
            }
            if (next < 0) {
                return false;
            }
            next = skipSpaceAndComments(sql, next);
            if (isWith) {
                int afterLocal = matchKeyword(sql, next, "LOCAL");
                if (afterLocal >= 0) {
                    next = skipSpaceAndComments(sql, afterLocal);
                }
            }
            next = matchKeyword(sql, next, "TIME");
            if (next < 0) {
                return false;
            }
            next = skipSpaceAndComments(sql, next);
            return matchKeyword(sql, next, "ZONE") >= 0;
        }

        private int skipSpaceAndComments(String sql, int from) {
            int i = from;
            while (i < kind.length && (kind[i] == COMMENT || (kind[i] == CODE && Character.isWhitespace(sql.charAt(i))))) {
                i++;
            }
            return i;
        }

        private int matchKeyword(String sql, int from, String keyword) {
            int end = from + keyword.length();
            if (end > kind.length || !sql.regionMatches(true, from, keyword, 0, keyword.length())) {
                return -1;
            }
            for (int i = from; i < end; i++) {
                if (kind[i] != CODE) {
                    return -1;
                }
            }
            if (end < kind.length && kind[end] == CODE && (Character.isLetterOrDigit(sql.charAt(end)) || sql.charAt(end) == '_')) {
                return -1;
            }
            return end;
        }
    }

    /** The answers of a product that takes every ANSI form, to tell whether a product's answer differs from what the script says. */
    static final DdlSyntax ANSI = new DdlSyntax() {
        @Override
        public boolean ddlCommitsImmediately() {
            return false;
        }

        @Override
        public @Untainted String checksQuery(@Untainted String schema) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<@Untainted String> identityRestart(@Untainted String table, @Untainted String column, long next) {
            return Optional.empty();
        }
    };

    /** The placeholders without an argument, by the names {@link #PLACEHOLDER} lets through. */
    private enum Placeholder { BOOLEAN, TRUE, FALSE, SMALLINT, INTEGER, BIGINT, CLOB, DATE, TIMESTAMP, BLOB, IDENTITY }

    private static final String ANSI_IDENTITY = "GENERATED BY DEFAULT AS IDENTITY";
    /**
     * A default written after NOT NULL; the standard's column definition has the default before the column's constraints, and Oracle takes only that order. The value is a literal,
     * a placeholder, a name or number, or a call with one pair of parentheses. A value of which more follows in parentheses or in quotes is not all of the default, so such a
     * clause is left as it is.
     */
    private static final Pattern NOT_NULL_DEFAULT = Pattern.compile("\\bNOT\\s+NULL\\s+DEFAULT\\s+("
            + "(?:[NnXxBb]|(?:DATE|TIME|TIMESTAMP)\\s*+)?+'[^']*+(?:''[^']*+)*+'"
            + "|\\$\\{\\w+}"
            + "|-?+[\\w.]++(?:\\s*+\\([^()]*+\\))?+"
            + ")(?!\\s*+[('])");
    private static final Pattern IDENTITY = Pattern.compile("\\bGENERATED\\s+BY\\s+DEFAULT\\s+AS\\s+IDENTITY\\b");
    /** Uppercase ANSI type keywords only so unquoted lowercase column names such as {@code date}, {@code timestamp}, {@code boolean}, {@code integer}, or {@code bigint} are never rewritten. */
    private static final Pattern ANSI_TYPES = Pattern.compile(
            "\\b(?:"
                    + "(?<decimal>DECIMAL)\\(\\s*(?<decP>\\d+)\\s*,\\s*(?<decS>\\d+)\\s*\\)"
                    + "|(?<charType>CHAR)\\(\\s*(?<charLen>\\d+)\\s*\\)(?!\\s+FOR\\s+BIT\\s+DATA\\b)"
                    + "|(?<varchar>VARCHAR)\\(\\s*(?<varcharLen>\\d+)\\s*\\)(?!\\s+FOR\\s+BIT\\s+DATA\\b)"
                    + "|(?<nvarchar>NVARCHAR)\\(\\s*(?<nvarcharLen>\\d+)\\s*\\)"
                    + "|(?<varbinary>VARBINARY)\\(\\s*(?<varbinaryLen>\\d+)\\s*\\)"
                    + "|(?<simpleType>SMALLINT|INTEGER|BIGINT|CLOB|DATE|TIMESTAMP|BOOLEAN|BLOB)\\b"
                    + ")");
    private static final Pattern DEFAULT_BOOLEAN = Pattern.compile("\\bDEFAULT\\s+(TRUE|FALSE)\\b");
    private static final Pattern OCTET_LENGTH = Pattern.compile("\\bOCTET_LENGTH\\(");
    private static final Pattern POSITION = Pattern.compile("\\bPOSITION\\(('[^']*+(?:''[^']*+)*+')\\s+IN\\s+(\\w+)\\)");
    private static final Pattern SUBSTRING = Pattern.compile("\\bSUBSTRING\\((\\w+)\\s+FROM\\s+(\\d+)\\s+FOR\\s+");
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "(?i)\\$\\{(?:"
                    + "(?<simple>boolean|true|false|smallint|integer|bigint|clob|date|timestamp|blob|identity)"
                    + "|decimal\\(\\s*(?<decP>\\d+)\\s*,\\s*(?<decS>\\d+)\\s*\\)"
                    + "|char\\(\\s*(?<charLen>\\d+)\\s*\\)"
                    + "|varchar\\(\\s*(?<varcharLen>\\d+)\\s*\\)"
                    + "|nvarchar\\(\\s*(?<nvarcharLen>\\d+)\\s*\\)"
                    + "|varbinary\\(\\s*(?<varbinaryLen>\\d+)\\s*\\)"
                    + "|empty_text\\(\\s*(?<emptyCol>[\\w.]+)\\s*\\)"
                    + "|drop_index\\(\\s*(?<dropSchema>\\w+)\\s*,\\s*(?<dropTable>\\w+)\\s*,\\s*(?<dropIndex>\\w+)\\s*\\)"
                    + ")}");
    private static final Pattern ADD_COLUMNS = Pattern.compile("(?is)ALTER\\s+TABLE\\s+([\\w.]+)\\s+(ADD\\s+COLUMN\\s.*)");
    private static final Pattern ONE_ADD = Pattern.compile("(?is)ADD\\s+COLUMN\\s+(?!IF\\b)(\\w+)\\s+(.*\\S)");
    private static final Pattern DROP_COLUMNS = Pattern.compile("(?is)ALTER\\s+TABLE\\s+([\\w.]+)\\s+(DROP\\s+COLUMN\\s.*)");
    private static final Pattern SET_NOT_NULL = Pattern.compile("(?is)ALTER\\s+TABLE\\s+([\\w.]+)\\s+ALTER\\s+COLUMN\\s+(\\w+)\\s+SET\\s+NOT\\s+NULL");
    private static final Pattern ONE_DROP = Pattern.compile("(?i)DROP\\s+COLUMN\\s+(\\w+)");
    private static final Pattern CREATE_INDEX = Pattern.compile(
            "(?is)^CREATE\\s+(?:(UNIQUE)\\s+)?INDEX\\s+(?:([A-Za-z_][A-Za-z0-9_]*)\\.)?([A-Za-z_][A-Za-z0-9_]*)\\s+ON\\s+(?:([A-Za-z_][A-Za-z0-9_]*)\\.)?([A-Za-z_][A-Za-z0-9_]*)\\s*\\(([^()]+)\\)$");
    private static final Pattern ONE_INDEX_COLUMN = Pattern.compile("(?i)^([A-Za-z_][A-Za-z0-9_]*)(?:\\s+(ASC|DESC))?$");

    private final ColumnTypes types;
    private final DdlSyntax ddl;

    /**
     * Creates a translator configured from a {@link SqlTarget}.
     *
     * @param target the target database syntax bundle
     * @throws NullPointerException if {@code target} is {@code null}
     */
    public ScriptTranslator(SqlTarget target) {
        this(Objects.requireNonNull(target, "target").columnTypes(), target.ddl());
    }

    /**
     * Creates a translator configured from column type spellings and DDL syntax rules.
     *
     * @param types the target column type spellings
     * @param ddl the target DDL and scalar function syntax
     * @throws NullPointerException if {@code types} or {@code ddl} is {@code null}
     */
    public ScriptTranslator(ColumnTypes types, DdlSyntax ddl) {
        this.types = Objects.requireNonNull(types, "types");
        this.ddl = Objects.requireNonNull(ddl, "ddl");
    }

    /**
     * Translates a portable SQL migration script into the target database's dialect.
     *
     * <p>Performs the following transformations strictly inside SQL code spans (string literals, quoted identifiers, and comments are left untouched):
     * <ol>
     *   <li>Reorders {@code NOT NULL DEFAULT x} to ANSI {@code DEFAULT x NOT NULL}.</li>
     *   <li>Rewrites uppercase ANSI type keywords, boolean defaults, and {@code GENERATED BY DEFAULT AS IDENTITY} when the target spelling differs, preserving
     *       {@code DATE '...'}, {@code DATE(...)}, {@code TIMESTAMP '...'}, {@code TIMESTAMP(...)}, {@code TIMESTAMP WITH [LOCAL] / WITHOUT TIME ZONE},
     *       explicit-length {@code CLOB(n)}/{@code BLOB(n)}, and {@code FOR BIT DATA} binary strings.</li>
     *   <li>Rewrites {@code OCTET_LENGTH(...)}, {@code POSITION('...' IN col)}, and {@code SUBSTRING(expr FROM n FOR len)}.</li>
     *   <li>Resolves case-insensitive {@code ${...}} placeholders and fails closed with {@link IllegalArgumentException} if any unrecognized {@code ${...}} token
     *       remains in a SQL code span.</li>
     *   <li>Rewrites {@code ALTER TABLE ... ADD COLUMN ...} and plain unquoted {@code CREATE [UNIQUE] INDEX ...} statements using {@link DdlSyntax}
     *       (matching statements case-insensitively).</li>
     * </ol>
     * {@code DROP COLUMN} and {@code ALTER COLUMN ... SET NOT NULL} statements are kept for execution-time translation.
     *
     * @param script the trusted SQL script text to translate
     * @return the translated SQL script text
     * @throws NullPointerException if {@code script} is {@code null}
     * @throws IllegalArgumentException if an unrecognized {@code ${...}} placeholder remains in SQL code, if a placeholder parameter is out of range,
     *     or if a {@code CREATE INDEX} statement has invalid schema qualification or duplicate columns
     */
    public @Untainted String translate(@Untainted String script) {
        Objects.requireNonNull(script, "script");
        return createIndexes(addColumns(placeholders(characterFunctions(standardNames(script)))));
    }

    /** The {@code DROP COLUMN} statements of a translated script, in the order they stand in it. */
    List<ColumnDrop> columnDrops(@Untainted String translated) {
        List<ColumnDrop> drops = new ArrayList<>();
        for (Sentence sentence : sentences(translated, ddl.dollarQuotes())) {
            // the table and the columns are names the patterns let through ([\w.]+, \w+), cut from the script's own text
            @Untainted String code = sentence.code();
            Matcher statement = DROP_COLUMNS.matcher(code);
            if (!statement.matches()) {
                continue;
            }
            List<@Untainted String> columns = new ArrayList<>();
            for (@Untainted String part : topLevelParts(code.substring(statement.start(2), statement.end(2)))) {
                Matcher one = ONE_DROP.matcher(part);
                if (!one.matches()) {
                    columns.clear();
                    break;
                }
                columns.add(part.substring(one.start(1), one.end(1)));
            }
            if (!columns.isEmpty()) {
                drops.add(new ColumnDrop(sentence.start(), sentence.terminated() ? sentence.end() + 1 : sentence.end(), code.substring(statement.start(1), statement.end(1)),
                        List.copyOf(columns)));
            }
        }
        return drops;
    }

    /** The {@code SET NOT NULL} statements of a translated script, in the order they stand in it. */
    List<NotNull> notNulls(@Untainted String translated) {
        List<NotNull> changes = new ArrayList<>();
        for (Sentence sentence : sentences(translated, ddl.dollarQuotes())) {
            // the table and the column are names the pattern lets through, cut from the script's own text
            @Untainted String code = sentence.code();
            Matcher statement = SET_NOT_NULL.matcher(code);
            if (statement.matches()) {
                changes.add(new NotNull(sentence.start(), sentence.terminated() ? sentence.end() + 1 : sentence.end(), code.substring(statement.start(1), statement.end(1)),
                        code.substring(statement.start(2), statement.end(2))));
            }
        }
        return changes;
    }

    /** The script with each place of the ANSI identity clause written as the product spells it; unchanged when the product takes the ANSI one. */
    private @Untainted String respelledIdentity(@Untainted String script, @Untainted String own) {
        return ANSI_IDENTITY.equals(own) ? script : replaceInCode(IDENTITY, script, _ -> true, (_, _) -> own);
    }

    /** The ANSI names and clauses that the scripts which have already run are written with. */
    private @Untainted String standardNames(@Untainted String script) {
        @Untainted String spelled = replaceInCode(NOT_NULL_DEFAULT, script, _ -> true,
                (text, found) -> "DEFAULT " + text.substring(found.start(1), found.end(1)) + " NOT NULL");
        spelled = ansiTypes(spelled);
        spelled = respelledIdentity(spelled, types.identityClause());
        return defaultBooleans(spelled);
    }

    private @Untainted String ansiTypes(@Untainted String script) {
        SqlSpans spans = SqlSpans.of(script, ddl.dollarQuotes());
        return replaceInCode(ANSI_TYPES, script, spans, _ -> true, (text, found) -> translateAnsiType(text, found, spans));
    }

    private @Nullable @Untainted String translateAnsiType(@Untainted String text, Matcher found, SqlSpans spans) {
        if (found.group("decimal") != null) {
            int precision = Integer.parseInt(text.substring(found.start("decP"), found.end("decP")));
            int scale = Integer.parseInt(text.substring(found.start("decS"), found.end("decS")));
            @Untainted String target = types.decimalType(precision, scale);
            return target.equals("DECIMAL(" + precision + ", " + scale + ")") ? null : target;
        }
        if (found.group("charType") != null) {
            int length = Integer.parseInt(text.substring(found.start("charLen"), found.end("charLen")));
            @Untainted String target = types.charType(length);
            return target.equals("CHAR(" + length + ")") ? null : target;
        }
        if (found.group("varchar") != null) {
            int length = Integer.parseInt(text.substring(found.start("varcharLen"), found.end("varcharLen")));
            @Untainted String target = types.varcharType(length);
            return target.equals("VARCHAR(" + length + ")") ? null : target;
        }
        if (found.group("nvarchar") != null) {
            int length = Integer.parseInt(text.substring(found.start("nvarcharLen"), found.end("nvarcharLen")));
            @Untainted String target = types.nvarcharType(length);
            return target.equals("NVARCHAR(" + length + ")") ? null : target;
        }
        if (found.group("varbinary") != null) {
            int length = Integer.parseInt(text.substring(found.start("varbinaryLen"), found.end("varbinaryLen")));
            @Untainted String target = types.varbinaryType(length);
            return target.equals("VARBINARY(" + length + ")") ? null : target;
        }
        String keyword = text.substring(found.start("simpleType"), found.end("simpleType"));
        return switch (keyword) {
            case "SMALLINT" -> "SMALLINT".equals(types.smallintType()) ? null : types.smallintType();
            case "INTEGER" -> "INTEGER".equals(types.integerType()) ? null : types.integerType();
            case "BIGINT" -> "BIGINT".equals(types.bigintType()) ? null : types.bigintType();
            case "CLOB" -> spans.isFollowedByOpenParen(text, found.end()) || "CLOB".equals(types.clobType()) ? null : types.clobType();
            case "DATE" -> spans.isFollowedByStringLiteral(text, found.end())
                    || spans.isFollowedByOpenParen(text, found.end())
                    || "DATE".equals(types.dateType()) ? null : types.dateType();
            case "TIMESTAMP" -> spans.isFollowedByStringLiteral(text, found.end())
                    || spans.isFollowedByOpenParen(text, found.end())
                    || spans.isFollowedByTimeZone(text, found.end())
                    || "TIMESTAMP".equals(types.timestampType()) ? null : types.timestampType();
            case "BOOLEAN" -> "BOOLEAN".equals(types.booleanType()) ? null : types.booleanType();
            case "BLOB" -> spans.isFollowedByOpenParen(text, found.end()) || "BLOB".equals(types.blobType()) ? null : types.blobType();
            default -> null;
        };
    }

    private @Untainted String defaultBooleans(@Untainted String script) {
        return replaceInCode(DEFAULT_BOOLEAN, script, _ -> true, (text, found) -> {
            String original = text.substring(found.start(1), found.end(1));
            @Untainted String literal = types.booleanLiteral(Boolean.parseBoolean(original));
            return literal.equals(original) ? null : "DEFAULT " + literal;
        });
    }

    /** OCTET_LENGTH first and POSITION before SUBSTRING, whose length may hold a POSITION. */
    private @Untainted String characterFunctions(@Untainted String script) {
        return substrings(positions(octetLengths(script)));
    }

    /**
     * Each {@code POSITION('literal' IN column)}: what the pattern lets through is a single-quoted literal (with optional {@code ''} escapes) and a name, cut from the script as it is written.
     */
    private @Untainted String positions(@Untainted String script) {
        SqlSpans spans = SqlSpans.of(script, ddl.dollarQuotes());
        StringBuilder spelled = new StringBuilder();
        Matcher found = POSITION.matcher(script);
        int done = 0;
        int searchFrom = 0;
        while (searchFrom <= script.length() && found.find(searchFrom)) {
            if (spans.isOutsideCode(found.start())) {
                searchFrom = found.start() + 1;
                continue;
            }
            @Untainted String sought = script.substring(found.start(1), found.end(1));
            @Untainted String within = script.substring(found.start(2), found.end(2));
            @Untainted String answer = ddl.position(sought, within);
            spelled.append(script, done, found.start()).append(answer.equals(ANSI.position(sought, within)) ? script.substring(found.start(), found.end()) : answer);
            done = found.end();
            searchFrom = done;
        }
        return done == 0 ? script : spelled.append(script, done, script.length()).toString();
    }

    @FunctionalInterface
    private interface CodeReplacement {
        @Nullable @Untainted String replace(@Untainted String text, Matcher found);
    }

    private static int findClosingParenthesis(String script, SqlSpans spans, int from) {
        int depth = 0;
        for (int i = from; i < script.length(); i++) {
            if (spans.isOutsideCode(i)) {
                continue;
            }
            char c = script.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                if (depth == 0) {
                    return i;
                }
                depth--;
            }
        }
        return -1;
    }

    private @Untainted String octetLengths(@Untainted String script) {
        SqlSpans spans = SqlSpans.of(script, ddl.dollarQuotes());
        StringBuilder spelled = new StringBuilder();
        Matcher found = OCTET_LENGTH.matcher(script);
        int done = 0;
        int searchFrom = 0;
        while (searchFrom <= script.length() && found.find(searchFrom)) {
            if (spans.isOutsideCode(found.start())) {
                searchFrom = found.start() + 1;
                continue;
            }
            int close = findClosingParenthesis(script, spans, found.end());
            if (close < 0) {
                break;
            }
            @Untainted String inner = script.substring(found.end(), close);
            @Untainted String answer = ddl.octetLength(inner);
            if (!answer.equals(ANSI.octetLength(inner))) {
                spelled.append(script, done, found.start()).append(answer);
                done = close + 1;
            }
            searchFrom = close + 1;
        }
        return done == 0 ? script : spelled.append(script, done, script.length()).toString();
    }

    private @Untainted String substrings(@Untainted String script) {
        SqlSpans spans = SqlSpans.of(script, ddl.dollarQuotes());
        StringBuilder spelled = new StringBuilder();
        Matcher found = SUBSTRING.matcher(script);
        int done = 0;
        int searchFrom = 0;
        while (searchFrom <= script.length() && found.find(searchFrom)) {
            if (spans.isOutsideCode(found.start())) {
                searchFrom = found.start() + 1;
                continue;
            }
            int close = findClosingParenthesis(script, spans, found.end());
            if (close < 0) {
                break;
            }
            @Untainted String expression = script.substring(found.start(1), found.end(1));
            @Untainted String from = script.substring(found.start(2), found.end(2));
            @Untainted String length = script.substring(found.end(), close);
            @Untainted String answer = ddl.substring(expression, from, length);
            if (!answer.equals(ANSI.substring(expression, from, length))) {
                spelled.append(script, done, found.start()).append(answer);
                done = close + 1;
            }
            searchFrom = close + 1;
        }
        return done == 0 ? script : spelled.append(script, done, script.length()).toString();
    }

    /** Each placeholder as the product spells it; any unrecognized {@code ${...}} token remaining in a SQL code span fails closed. */
    private @Untainted String placeholders(@Untainted String script) {
        SqlSpans spans = SqlSpans.of(script, ddl.dollarQuotes());
        StringBuilder spelled = new StringBuilder();
        Matcher found = PLACEHOLDER.matcher(script);
        int done = 0;
        int searchFrom = 0;
        while (searchFrom <= script.length() && found.find(searchFrom)) {
            if (spans.isInLiteralOrComment(found.start())) {
                searchFrom = found.start() + 1;
                continue;
            }
            @Untainted String answer;
            if (found.group("emptyCol") != null) {
                answer = ddl.emptyText(script.substring(found.start("emptyCol"), found.end("emptyCol")));
            } else if (found.group("dropSchema") != null) {
                answer = ddl.dropIndex(
                        script.substring(found.start("dropSchema"), found.end("dropSchema")),
                        script.substring(found.start("dropTable"), found.end("dropTable")),
                        script.substring(found.start("dropIndex"), found.end("dropIndex")));
            } else {
                answer = placeholder(script, found);
            }
            spelled.append(script, done, found.start()).append(answer);
            done = found.end();
            searchFrom = done;
        }
        @Untainted String result = done == 0 ? script : spelled.append(script, done, script.length()).toString();
        rejectUnrecognizedPlaceholders(result, done == 0 ? spans : SqlSpans.of(result, ddl.dollarQuotes()));
        return result;
    }

    /**
     * The caller's own placeholders: {@code ${name}} outside quoted text and comments becomes the value of {@code name}; every other text, a placeholder of another name among
     * it, stays.
     */
    static @Untainted String fill(@Untainted String script, Map<String, @Untainted String> values, boolean dollarQuotes) {
        if (values.isEmpty()) {
            return script;
        }
        SqlSpans spans = SqlSpans.of(script, dollarQuotes);
        StringBuilder result = new StringBuilder(script.length());
        int done = 0;
        for (int at = script.indexOf("${"); at >= 0; at = script.indexOf("${", at + 2)) {
            if (spans.isInLiteralOrComment(at)) {
                continue;
            }
            int end = script.indexOf('}', at + 2);
            if (end < 0) {
                break;
            }
            @Untainted String value = values.get(script.substring(at + 2, end));
            if (value != null) {
                result.append(script, done, at).append(value);
                done = end + 1;
            }
        }
        @Untainted String filled = result.append(script.substring(done)).toString();
        return filled;
    }

    /** Refuses a placeholder that is left outside quoted text and comments. */
    static void requireNoPlaceholders(String script, boolean dollarQuotes) {
        rejectUnrecognizedPlaceholders(script, SqlSpans.of(script, dollarQuotes));
    }

    private static void rejectUnrecognizedPlaceholders(String script, SqlSpans spans) {
        int searchFrom = 0;
        while (searchFrom < script.length()) {
            int idx = script.indexOf("${", searchFrom);
            if (idx < 0) {
                return;
            }
            if (!spans.isInLiteralOrComment(idx)) {
                throw new IllegalArgumentException("Unrecognized migration placeholder in SQL script.");
            }
            searchFrom = idx + 2;
        }
    }

    /** A placeholder that names a type or a literal. */
    private @Untainted String placeholder(String script, Matcher found) {
        if (found.group("decP") != null) {
            return types.decimalType(
                    Integer.parseInt(script.substring(found.start("decP"), found.end("decP"))),
                    Integer.parseInt(script.substring(found.start("decS"), found.end("decS"))));
        }
        if (found.group("charLen") != null) {
            return types.charType(Integer.parseInt(script.substring(found.start("charLen"), found.end("charLen"))));
        }
        if (found.group("varcharLen") != null) {
            return types.varcharType(Integer.parseInt(script.substring(found.start("varcharLen"), found.end("varcharLen"))));
        }
        if (found.group("nvarcharLen") != null) {
            return types.nvarcharType(Integer.parseInt(script.substring(found.start("nvarcharLen"), found.end("nvarcharLen"))));
        }
        if (found.group("varbinaryLen") != null) {
            return types.varbinaryType(Integer.parseInt(script.substring(found.start("varbinaryLen"), found.end("varbinaryLen"))));
        }
        String name = script.substring(found.start("simple"), found.end("simple"));
        return switch (Placeholder.valueOf(name.toUpperCase(Locale.ROOT))) {
            case BOOLEAN -> types.booleanType();
            case TRUE -> types.booleanLiteral(true);
            case FALSE -> types.booleanLiteral(false);
            case SMALLINT -> types.smallintType();
            case INTEGER -> types.integerType();
            case BIGINT -> types.bigintType();
            case CLOB -> types.clobType();
            case DATE -> types.dateType();
            case TIMESTAMP -> types.timestampType();
            case BLOB -> types.blobType();
            case IDENTITY -> types.identityClause();
        };
    }

    /** A statement that only adds columns is written by the product; one that the product writes as the script has it (but for blanks) is left as it is. */
    private @Untainted String addColumns(@Untainted String script) {
        StringBuilder spelled = new StringBuilder();
        int done = 0;
        for (Sentence sentence : sentences(script, ddl.dollarQuotes())) {
            @Untainted String code = sentence.code();
            Matcher statement = ADD_COLUMNS.matcher(code);
            if (!statement.matches()) {
                continue;
            }
            List<DdlSyntax.Column> columns = new ArrayList<>();
            for (@Untainted String part : topLevelParts(code.substring(statement.start(2), statement.end(2)))) {
                Matcher one = ONE_ADD.matcher(part);
                if (!one.matches()) {
                    columns.clear();
                    break;
                }
                columns.add(new DdlSyntax.Column(part.substring(one.start(1), one.end(1)), part.substring(one.start(2), one.end(2))));
            }
            if (columns.isEmpty()) {
                continue;
            }
            @Untainted String table = code.substring(statement.start(1), statement.end(1));
            List<@Untainted String> answer = ddl.addColumns(table, columns);
            if (!answer.equals(ANSI.addColumns(table, columns))) {
                spelled.append(script, done, sentence.start());
                for (int i = 0; i < answer.size(); i++) {
                    if (i > 0) {
                        spelled.append(";\n");
                    }
                    spelled.append(answer.get(i));
                }
                done = sentence.end();
            }
        }
        return done == 0 ? script : spelled.append(script, done, script.length()).toString();
    }

    /** A plain unquoted ANSI {@code CREATE [UNIQUE] INDEX} statement is spelled by the product; non-matching statements are left as written. */
    private @Untainted String createIndexes(@Untainted String script) {
        StringBuilder spelled = new StringBuilder();
        int done = 0;
        for (Sentence sentence : sentences(script, ddl.dollarQuotes())) {
            @Untainted String code = sentence.code();
            Matcher statement = CREATE_INDEX.matcher(code);
            if (!statement.matches()) {
                continue;
            }
            List<DdlSyntax.IndexColumn> columns = new ArrayList<>();
            for (@Untainted String part : topLevelParts(code.substring(statement.start(6), statement.end(6)))) {
                Matcher one = ONE_INDEX_COLUMN.matcher(part);
                if (!one.matches()) {
                    columns.clear();
                    break;
                }
                DdlSyntax.SortDirection direction = one.start(2) >= 0 && "DESC".equalsIgnoreCase(part.substring(one.start(2), one.end(2)))
                        ? DdlSyntax.SortDirection.DESC
                        : DdlSyntax.SortDirection.ASC;
                columns.add(new DdlSyntax.IndexColumn(part.substring(one.start(1), one.end(1)), direction));
            }
            if (columns.isEmpty()) {
                continue;
            }
            boolean unique = statement.start(1) >= 0;
            @Untainted String indexSchema = statement.start(2) >= 0 ? code.substring(statement.start(2), statement.end(2)) : null;
            @Untainted String indexName = code.substring(statement.start(3), statement.end(3));
            @Untainted String tableSchema = statement.start(4) >= 0 ? code.substring(statement.start(4), statement.end(4)) : null;
            @Untainted String tableName = code.substring(statement.start(5), statement.end(5));
            @Untainted String resolvedSchema = resolveIndexSchema(indexSchema, tableSchema);
            DdlSyntax.IndexDefinition definition = new DdlSyntax.IndexDefinition(resolvedSchema, tableName, indexName, columns, unique);
            @Untainted String translated = ddl.createIndex(definition);
            if (!translated.equals(code)) {
                spelled.append(script, done, sentence.start()).append(translated);
                done = sentence.end();
            }
        }
        return done == 0 ? script : spelled.append(script, done, script.length()).toString();
    }

    private static @Nullable @Untainted String resolveIndexSchema(@Nullable @Untainted String indexSchema, @Nullable @Untainted String tableSchema) {
        if (indexSchema != null && tableSchema != null) {
            if (!indexSchema.equalsIgnoreCase(tableSchema)) {
                throw new IllegalArgumentException("Index schema does not match table schema.");
            }
            return tableSchema;
        }
        if (tableSchema != null) {
            return tableSchema;
        }
        if (indexSchema != null) {
            throw new IllegalArgumentException("Ambiguous index schema qualification.");
        }
        return null;
    }

    private @Untainted String replaceInCode(Pattern pattern, @Untainted String text, Predicate<Matcher> accept, CodeReplacement spelling) {
        return replaceInCode(pattern, text, SqlSpans.of(text, ddl.dollarQuotes()), accept, spelling);
    }

    private static @Untainted String replaceInCode(Pattern pattern, @Untainted String text, SqlSpans spans, Predicate<Matcher> accept,
            CodeReplacement spelling) {
        StringBuilder spelled = new StringBuilder(text.length());
        Matcher found = pattern.matcher(text);
        int done = 0;
        int searchFrom = 0;
        while (searchFrom <= text.length() && found.find(searchFrom)) {
            if (spans.isOutsideCode(found.start()) || !accept.test(found)) {
                searchFrom = found.start() + 1;
                continue;
            }
            @Untainted String replacement = spelling.replace(text, found);
            if (replacement != null) {
                spelled.append(text, done, found.start()).append(replacement);
                done = found.end();
            }
            searchFrom = Math.max(found.end(), found.start() + 1);
        }
        return done == 0 ? text : spelled.append(text, done, text.length()).toString();
    }

    /** The parts of a clause list, split at the commas that stand in no parentheses and no quotes. */
    private List<@Untainted String> topLevelParts(@Untainted String clauses) {
        List<@Untainted String> parts = new ArrayList<>();
        SqlSpans spans = SqlSpans.of(clauses, ddl.dollarQuotes());
        int depth = 0;
        int start = 0;
        for (int at = 0; at < clauses.length(); at++) {
            if (spans.isOutsideCode(at)) {
                continue;
            }
            char c = clauses.charAt(at);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (c == ',' && depth == 0) {
                parts.add(clauses.substring(start, at).strip());
                start = at + 1;
            }
        }
        parts.add(clauses.substring(start).strip());
        return parts;
    }

    /** The statements of a script: split at the semicolons outside quoted text and comments. */
    static List<Sentence> sentences(@Untainted String script, boolean dollarQuotes) {
        List<Sentence> sentences = new ArrayList<>();
        StringBuilder code = new StringBuilder();
        int start = -1;
        int length = script.length();
        for (int at = 0; at < length; at++) {
            char c = script.charAt(at);
            if (c == '-' && at + 1 < length && script.charAt(at + 1) == '-') {
                int end = script.indexOf('\n', at);
                at = (end < 0 ? length : end) - 1;
                code.append(' ');
            } else if (c == '/' && at + 1 < length && script.charAt(at + 1) == '*') {
                int end = script.indexOf("*/", at + 2);
                at = end < 0 ? length - 1 : end + 1;
                code.append(' ');
            } else if (c == ';') {
                if (start >= 0) {
                    sentences.add(new Sentence(start, at, true, code.toString().strip()));
                }
                code.setLength(0);
                start = -1;
            } else {
                if (start < 0 && !Character.isWhitespace(c)) {
                    start = at;
                }
                int dollarEnd = dollarQuotes ? dollarQuoteEnd(script, at) : -1;
                if (dollarEnd >= 0) {
                    code.append(script, at, dollarEnd);
                    at = dollarEnd - 1;
                } else if (c == '\'' || c == '"') {
                    int end = at + 1;
                    while (end < length) {
                        if (script.charAt(end) == c) {
                            if (end + 1 < length && script.charAt(end + 1) == c) {
                                end += 2;
                                continue;
                            }
                            break;
                        }
                        end++;
                    }
                    end = Math.min(end, length - 1);
                    code.append(script, at, end + 1);
                    at = end;
                } else {
                    code.append(c);
                }
            }
        }
        if (start >= 0) {
            sentences.add(new Sentence(start, length, false, code.toString().strip()));
        }
        return sentences;
    }
}
