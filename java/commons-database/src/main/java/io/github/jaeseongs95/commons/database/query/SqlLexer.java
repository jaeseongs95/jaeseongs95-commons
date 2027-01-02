// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.query;

import java.util.ArrayList;
import java.util.HashMap;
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
    private static final Map<String, Kind> KEYWORDS = buildKeywords();

    private static Map<String, Kind> buildKeywords() {
        Map<String, Kind> map = new HashMap<>(100);
        map.put("SELECT", Kind.SELECT);
        map.put("DISTINCT", Kind.DISTINCT);
        map.put("FROM", Kind.FROM);
        map.put("WHERE", Kind.WHERE);
        map.put("GROUP", Kind.GROUP);
        map.put("BY", Kind.BY);
        map.put("HAVING", Kind.HAVING);
        map.put("ORDER", Kind.ORDER);
        map.put("ASC", Kind.ASC);
        map.put("DESC", Kind.DESC);
        map.put("NULLS", Kind.NULLS);
        map.put("FIRST", Kind.FIRST);
        map.put("LAST", Kind.LAST);
        map.put("UNION", Kind.UNION);
        map.put("ALL", Kind.ALL);
        map.put("AS", Kind.AS);
        map.put("ON", Kind.ON);
        map.put("INNER", Kind.INNER);
        map.put("LEFT", Kind.LEFT);
        map.put("JOIN", Kind.JOIN);
        map.put("OFFSET", Kind.OFFSET);
        map.put("ROWS", Kind.ROWS);
        map.put("FETCH", Kind.FETCH);
        map.put("ONLY", Kind.ONLY);
        map.put("FOR", Kind.FOR);
        map.put("UPDATE", Kind.UPDATE);
        map.put("INSERT", Kind.INSERT);
        map.put("INTO", Kind.INTO);
        map.put("VALUES", Kind.VALUES);
        map.put("SET", Kind.SET);
        map.put("DELETE", Kind.DELETE);
        map.put("CREATE", Kind.CREATE);
        map.put("DROP", Kind.DROP);
        map.put("UNIQUE", Kind.UNIQUE);
        map.put("INDEX", Kind.INDEX);
        map.put("AND", Kind.AND);
        map.put("OR", Kind.OR);
        map.put("NOT", Kind.NOT);
        map.put("IS", Kind.IS);
        map.put("NULL", Kind.NULL);
        map.put("TRUE", Kind.TRUE);
        map.put("FALSE", Kind.FALSE);
        map.put("IN", Kind.IN);
        map.put("BETWEEN", Kind.BETWEEN);
        map.put("LIKE", Kind.LIKE);
        map.put("ESCAPE", Kind.ESCAPE);
        map.put("CASE", Kind.CASE);
        map.put("WHEN", Kind.WHEN);
        map.put("THEN", Kind.THEN);
        map.put("ELSE", Kind.ELSE);
        map.put("END", Kind.END);
        map.put("COUNT", Kind.COUNT);
        map.put("SUM", Kind.SUM);
        map.put("MIN", Kind.MIN);
        map.put("MAX", Kind.MAX);
        map.put("AVG", Kind.AVG);
        map.put("COALESCE", Kind.COALESCE);
        map.put("LOWER", Kind.LOWER);
        map.put("UPPER", Kind.UPPER);
        map.put("OCTET_LENGTH", Kind.OCTET_LENGTH);
        map.put("SUBSTRING", Kind.SUBSTRING);
        map.put("POSITION", Kind.POSITION);
        map.put("EXTRACT", Kind.EXTRACT);
        map.put("CAST", Kind.CAST);
        map.put("YEAR", Kind.YEAR);
        map.put("MONTH", Kind.MONTH);
        map.put("DAY", Kind.DAY);
        map.put("HOUR", Kind.HOUR);
        map.put("MINUTE", Kind.MINUTE);
        map.put("SMALLINT", Kind.SMALLINT);
        map.put("INTEGER", Kind.INTEGER);
        map.put("BIGINT", Kind.BIGINT);
        map.put("DECIMAL", Kind.DECIMAL);
        map.put("VARCHAR", Kind.VARCHAR);
        map.put("DATE", Kind.DATE);
        map.put("TIMESTAMP", Kind.TIMESTAMP);
        return Map.copyOf(map);
    }

    private final @Untainted String sql;
    private final int length;
    private @Untainted int pos;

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
                tokens.add(scanWordOrTemporal());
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
                    if (peekNext() == '-') {
                        throw new IllegalArgumentException("SQL comments are not allowed at offset " + pos + ".");
                    }
                    tokens.add(singleChar(Kind.MINUS, "-"));
                }
                case '*' -> {
                    if (peekNext() == '/') {
                        throw new IllegalArgumentException("SQL comments are not allowed at offset " + pos + ".");
                    }
                    tokens.add(singleChar(Kind.STAR, "*"));
                }
                case '/' -> {
                    if (peekNext() == '*') {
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
        char next = peekNext();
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
        if (peekNext() == '=') {
            pos += 2;
            return new SqlToken(Kind.GTE, ">=", start);
        }
        pos++;
        return new SqlToken(Kind.GT, ">", start);
    }

    private SqlToken scanWordOrTemporal() {
        @Untainted int start = pos;
        do {
            pos++;
        } while (pos < length && isIdentPart(sql.charAt(pos)));
        @Untainted String word = sql.substring(start, pos);
        Kind kind = KEYWORDS.get(word.toUpperCase(Locale.ROOT));
        if (kind == null) {
            return new SqlToken(Kind.IDENT, word, start);
        }
        if (kind == Kind.TIMESTAMP || kind == Kind.DATE) {
            int look = pos;
            while (look < length && isAllowedWhitespace(sql.charAt(look))) {
                look++;
            }
            if (look < length && sql.charAt(look) == '\'') {
                pos = look;
                @Untainted String literal = scanStringLiteral();
                if (kind == Kind.DATE) {
                    @Untainted String validated = SqlDialect.validateIsoDate(literal);
                    return new SqlToken(Kind.DATE_LITERAL, validated, start);
                }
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
        @Untainted int nameStart = pos;
        do {
            pos++;
        } while (pos < length && isIdentPart(sql.charAt(pos)));
        @Untainted String name = sql.substring(nameStart, pos);
        return new SqlToken(Kind.PARAM, name, start);
    }

    private SqlToken scanNumber() {
        @Untainted int start = pos;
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
            if (Character.isISOControl(c)) {
                throw new IllegalArgumentException("Disallowed control character in string literal at offset " + pos + ".");
            }
            if (c == '\'') {
                if (peekNext() == '\'') {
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

    private char peekNext() {
        int index = pos + 1;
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
