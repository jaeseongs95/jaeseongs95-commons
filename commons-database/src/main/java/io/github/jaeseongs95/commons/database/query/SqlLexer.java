// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.query.SqlToken.Kind;
import io.github.jaeseongs95.commons.database.syntax.SqlDialect;

/**
 * Single-pass hand-written scanner for the closed ANSI SQL subset. Rejects comments, hints,
 * stacked statements, positional parameters, vendor quoting, backslash escapes, disallowed
 * operators, and non-whitespace control characters without echoing raw SQL input.
 */
final class SqlLexer {
    private static final Map<String, Kind> KEYWORDS = Map.ofEntries(
            Map.entry("SELECT", Kind.SELECT),
            Map.entry("DISTINCT", Kind.DISTINCT),
            Map.entry("FROM", Kind.FROM),
            Map.entry("WHERE", Kind.WHERE),
            Map.entry("GROUP", Kind.GROUP),
            Map.entry("BY", Kind.BY),
            Map.entry("HAVING", Kind.HAVING),
            Map.entry("ORDER", Kind.ORDER),
            Map.entry("ASC", Kind.ASC),
            Map.entry("DESC", Kind.DESC),
            Map.entry("NULLS", Kind.NULLS),
            Map.entry("FIRST", Kind.FIRST),
            Map.entry("LAST", Kind.LAST),
            Map.entry("UNION", Kind.UNION),
            Map.entry("ALL", Kind.ALL),
            Map.entry("AS", Kind.AS),
            Map.entry("ON", Kind.ON),
            Map.entry("INNER", Kind.INNER),
            Map.entry("LEFT", Kind.LEFT),
            Map.entry("JOIN", Kind.JOIN),
            Map.entry("OFFSET", Kind.OFFSET),
            Map.entry("ROWS", Kind.ROWS),
            Map.entry("FETCH", Kind.FETCH),
            Map.entry("ONLY", Kind.ONLY),
            Map.entry("FOR", Kind.FOR),
            Map.entry("UPDATE", Kind.UPDATE),
            Map.entry("INSERT", Kind.INSERT),
            Map.entry("INTO", Kind.INTO),
            Map.entry("VALUES", Kind.VALUES),
            Map.entry("SET", Kind.SET),
            Map.entry("DELETE", Kind.DELETE),
            Map.entry("CREATE", Kind.CREATE),
            Map.entry("DROP", Kind.DROP),
            Map.entry("UNIQUE", Kind.UNIQUE),
            Map.entry("INDEX", Kind.INDEX),
            Map.entry("AND", Kind.AND),
            Map.entry("OR", Kind.OR),
            Map.entry("NOT", Kind.NOT),
            Map.entry("IS", Kind.IS),
            Map.entry("NULL", Kind.NULL),
            Map.entry("TRUE", Kind.TRUE),
            Map.entry("FALSE", Kind.FALSE),
            Map.entry("IN", Kind.IN),
            Map.entry("BETWEEN", Kind.BETWEEN),
            Map.entry("LIKE", Kind.LIKE),
            Map.entry("ESCAPE", Kind.ESCAPE),
            Map.entry("CASE", Kind.CASE),
            Map.entry("WHEN", Kind.WHEN),
            Map.entry("THEN", Kind.THEN),
            Map.entry("ELSE", Kind.ELSE),
            Map.entry("END", Kind.END),
            Map.entry("COUNT", Kind.COUNT),
            Map.entry("SUM", Kind.SUM),
            Map.entry("MIN", Kind.MIN),
            Map.entry("MAX", Kind.MAX),
            Map.entry("AVG", Kind.AVG),
            Map.entry("COALESCE", Kind.COALESCE),
            Map.entry("LOWER", Kind.LOWER),
            Map.entry("UPPER", Kind.UPPER),
            Map.entry("OCTET_LENGTH", Kind.OCTET_LENGTH),
            Map.entry("SUBSTRING", Kind.SUBSTRING),
            Map.entry("POSITION", Kind.POSITION),
            Map.entry("EXTRACT", Kind.EXTRACT),
            Map.entry("CAST", Kind.CAST),
            Map.entry("YEAR", Kind.YEAR),
            Map.entry("MONTH", Kind.MONTH),
            Map.entry("DAY", Kind.DAY),
            Map.entry("HOUR", Kind.HOUR),
            Map.entry("MINUTE", Kind.MINUTE),
            Map.entry("BIGINT", Kind.BIGINT),
            Map.entry("VARCHAR", Kind.VARCHAR),
            Map.entry("TIMESTAMP", Kind.TIMESTAMP));

    private final @Untainted String sql;
    private final int length;
    private int pos;

    private SqlLexer(@Untainted String sql) {
        this.sql = sql;
        this.length = sql.length();
    }

    static List<SqlToken> tokenize(@Untainted String sql) {
        return new SqlLexer(sql).scanAll();
    }

    private List<SqlToken> scanAll() {
        List<SqlToken> tokens = new ArrayList<>();
        while (pos < length) {
            char c = sql.charAt(pos);
            if (isAllowedWhitespace(c)) {
                pos++;
                continue;
            }
            if (Character.isISOControl(c)) {
                throw new IllegalArgumentException("Disallowed control character at offset " + pos + ".");
            }
            if (isIdentStart(c)) {
                tokens.add(scanWordOrTimestamp());
                continue;
            }
            if (isAsciiDigit(c)) {
                tokens.add(scanNumber());
                continue;
            }
            switch (c) {
                case '\'' -> {
                    int start = pos;
                    @Untainted String value = scanStringLiteral();
                    tokens.add(new SqlToken(Kind.STRING, value, start));
                }
                case ':' -> tokens.add(scanParam());
                case '(' -> tokens.add(singleChar(Kind.LPAREN, "("));
                case ')' -> tokens.add(singleChar(Kind.RPAREN, ")"));
                case ',' -> tokens.add(singleChar(Kind.COMMA, ","));
                case '.' -> tokens.add(singleChar(Kind.DOT, "."));
                case '+' -> tokens.add(singleChar(Kind.PLUS, "+"));
                case '-' -> {
                    if (peek(1) == '-') {
                        throw new IllegalArgumentException("SQL comments are not allowed at offset " + pos + ".");
                    }
                    tokens.add(singleChar(Kind.MINUS, "-"));
                }
                case '*' -> {
                    if (peek(1) == '/') {
                        throw new IllegalArgumentException("SQL comments are not allowed at offset " + pos + ".");
                    }
                    tokens.add(singleChar(Kind.STAR, "*"));
                }
                case '/' -> {
                    if (peek(1) == '*') {
                        throw new IllegalArgumentException("SQL comments are not allowed at offset " + pos + ".");
                    }
                    tokens.add(singleChar(Kind.SLASH, "/"));
                }
                case '=' -> tokens.add(singleChar(Kind.EQ, "="));
                case '<' -> tokens.add(scanLessThan());
                case '>' -> tokens.add(scanGreaterThan());
                case '#' -> throw new IllegalArgumentException("SQL comments are not allowed at offset " + pos + ".");
                case ';' -> throw new IllegalArgumentException("Multiple SQL statements are not allowed at offset " + pos + ".");
                case '?' -> throw new IllegalArgumentException("Positional parameters are not allowed at offset " + pos + ".");
                case '`', '[', ']', '"', '$', '\\' ->
                        throw new IllegalArgumentException("Disallowed quoting or escape character at offset " + pos + ".");
                case '!', '&', '|', '^', '~', '%', '@' ->
                        throw new IllegalArgumentException("Disallowed operator or symbol at offset " + pos + ".");
                default -> throw new IllegalArgumentException("Unexpected character at offset " + pos + ".");
            }
        }
        tokens.add(new SqlToken(Kind.EOF, "", length));
        return tokens;
    }

    private SqlToken singleChar(Kind kind, @Untainted String text) {
        int start = pos;
        pos++;
        return new SqlToken(kind, text, start);
    }

    private SqlToken scanLessThan() {
        int start = pos;
        char next = peek(1);
        if (next == '>') {
            pos += 2;
            return new SqlToken(Kind.NEQ, "<>", start);
        }
        if (next == '=') {
            pos += 2;
            return new SqlToken(Kind.LTE, "<=", start);
        }
        pos++;
        return new SqlToken(Kind.LT, "<", start);
    }

    private SqlToken scanGreaterThan() {
        int start = pos;
        if (peek(1) == '=') {
            pos += 2;
            return new SqlToken(Kind.GTE, ">=", start);
        }
        pos++;
        return new SqlToken(Kind.GT, ">", start);
    }

    private SqlToken scanWordOrTimestamp() {
        int start = pos;
        pos++;
        while (pos < length && isIdentPart(sql.charAt(pos))) {
            pos++;
        }
        @Untainted String word = sql.substring(start, pos);
        Kind kind = KEYWORDS.get(word.toUpperCase(Locale.ROOT));
        if (kind == null) {
            return new SqlToken(Kind.IDENT, word, start);
        }
        if (kind == Kind.TIMESTAMP) {
            int look = pos;
            while (look < length && isAllowedWhitespace(sql.charAt(look))) {
                look++;
            }
            if (look < length && sql.charAt(look) == '\'') {
                pos = look;
                @Untainted String literal = scanStringLiteral();
                @Untainted String validated = SqlDialect.validateIsoTimestamp(literal);
                return new SqlToken(Kind.TIMESTAMP_LITERAL, validated, start);
            }
        }
        return new SqlToken(kind, word, start);
    }

    private SqlToken scanParam() {
        int start = pos;
        pos++;
        if (pos >= length || !isIdentStart(sql.charAt(pos))) {
            throw new IllegalArgumentException("Invalid named parameter at offset " + start + ".");
        }
        int nameStart = pos;
        pos++;
        while (pos < length && isIdentPart(sql.charAt(pos))) {
            pos++;
        }
        @Untainted String name = sql.substring(nameStart, pos);
        return new SqlToken(Kind.PARAM, name, start);
    }

    private SqlToken scanNumber() {
        int start = pos;
        while (pos < length && isAsciiDigit(sql.charAt(pos))) {
            pos++;
        }
        if (pos < length && sql.charAt(pos) == '.') {
            pos++;
            if (pos >= length || !isAsciiDigit(sql.charAt(pos))) {
                throw new IllegalArgumentException("Invalid numeric literal at offset " + start + ".");
            }
            while (pos < length && isAsciiDigit(sql.charAt(pos))) {
                pos++;
            }
            if (pos < length && sql.charAt(pos) == '.') {
                throw new IllegalArgumentException("Invalid numeric literal at offset " + start + ".");
            }
        }
        if (pos < length && isIdentStart(sql.charAt(pos))) {
            throw new IllegalArgumentException("Invalid numeric literal at offset " + start + ".");
        }
        return new SqlToken(Kind.NUMBER, sql.substring(start, pos), start);
    }

    private @Untainted String scanStringLiteral() {
        int start = pos;
        pos++; // consume opening quote
        StringBuilder value = new StringBuilder();
        while (pos < length) {
            char c = sql.charAt(pos);
            if (c == '\\') {
                throw new IllegalArgumentException("Backslash escape is not allowed in string literal at offset " + pos + ".");
            }
            if (Character.isISOControl(c) && !isAllowedWhitespace(c)) {
                throw new IllegalArgumentException("Disallowed control character in string literal at offset " + pos + ".");
            }
            if (c == '\'') {
                if (peek(1) == '\'') {
                    value.append('\'');
                    pos += 2;
                } else {
                    pos++; // consume closing quote
                    return value.toString();
                }
            } else {
                value.append(c);
                pos++;
            }
        }
        throw new IllegalArgumentException("Unterminated string literal at offset " + start + ".");
    }

    private char peek(int delta) {
        int index = pos + delta;
        return index < length ? sql.charAt(index) : '\0';
    }

    private static boolean isAllowedWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\r' || c == '\n';
    }

    private static boolean isIdentStart(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || c == '_';
    }

    private static boolean isIdentPart(char c) {
        return isIdentStart(c) || isAsciiDigit(c);
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
