// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.syntax;

import java.math.BigInteger;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

/**
 * Positive structural-grammar whitelist validator and safe renderer for {@link ColumnTypes}
 * override templates. Accepts only the thirteen column type keys (excluding {@code booleanLiteral}
 * and {@code identityClause}) and rejects any character outside ASCII {@code [A-Za-z0-9_(),{} ]}
 * (space {@code 0x20} only), comments, punctuation, unknown base types, disallowed modifiers,
 * out-of-parenthesis length units, and misplaced placeholders without ever echoing raw input in
 * exception messages.
 *
 * <p>Accepted grammar (consecutive spaces are collapsed to a single {@code ' '} after trimming):
 *
 * <pre>{@code
 * <TEMPLATE>      := <BASE_TYPE> [ '(' <ARGS> ')' ] [ <TAIL_MODIFIER> ]
 * <ARGS>          := ( <posInt | {length} | {precision}> [ <UNIT> ] | MAX )
 *                  | <posInt | {precision}> ',' <nonNegInt | {scale}>
 * <UNIT>          := CHAR | BYTE | OCTETS | CODEUNITS16 | CODEUNITS32
 * <TAIL_MODIFIER> := UNSIGNED | WITH TIME ZONE | WITHOUT TIME ZONE | WITH LOCAL TIME ZONE | FOR BIT DATA
 * }</pre>
 */
public final class ColumnTypeTemplates {
    private static final String KEY_BOOLEAN = "boolean";
    private static final String KEY_SMALLINT = "smallint";
    private static final String KEY_INTEGER = "integer";
    private static final String KEY_BIGINT = "bigint";
    private static final String KEY_DECIMAL = "decimal";
    private static final String KEY_CHAR = "char";
    private static final String KEY_VARCHAR = "varchar";
    private static final String KEY_NVARCHAR = "nvarchar";
    private static final String KEY_CLOB = "clob";
    private static final String KEY_DATE = "date";
    private static final String KEY_TIMESTAMP = "timestamp";
    private static final String KEY_VARBINARY = "varbinary";
    private static final String KEY_BLOB = "blob";

    private static final Map<String, String> KEYS = Map.ofEntries(
            Map.entry(KEY_BOOLEAN, KEY_BOOLEAN),
            Map.entry(KEY_SMALLINT, KEY_SMALLINT),
            Map.entry(KEY_INTEGER, KEY_INTEGER),
            Map.entry(KEY_BIGINT, KEY_BIGINT),
            Map.entry(KEY_DECIMAL, KEY_DECIMAL),
            Map.entry(KEY_CHAR, KEY_CHAR),
            Map.entry(KEY_VARCHAR, KEY_VARCHAR),
            Map.entry(KEY_NVARCHAR, KEY_NVARCHAR),
            Map.entry(KEY_CLOB, KEY_CLOB),
            Map.entry(KEY_DATE, KEY_DATE),
            Map.entry(KEY_TIMESTAMP, KEY_TIMESTAMP),
            Map.entry(KEY_VARBINARY, KEY_VARBINARY),
            Map.entry(KEY_BLOB, KEY_BLOB));

    private static final Set<String> FIXED_KEYS = Set.of(
            KEY_BOOLEAN, KEY_SMALLINT, KEY_INTEGER, KEY_BIGINT,
            KEY_CLOB, KEY_DATE, KEY_TIMESTAMP, KEY_BLOB);

    private static final Set<String> LENGTH_KEYS = Set.of(
            KEY_CHAR, KEY_VARCHAR, KEY_NVARCHAR, KEY_VARBINARY);

    private static final Map<String, @Untainted String> BASE_TYPES = Map.ofEntries(
            Map.entry("BOOLEAN", "BOOLEAN"),
            Map.entry("BOOL", "BOOL"),
            Map.entry("BIT", "BIT"),
            Map.entry("TINYINT", "TINYINT"),
            Map.entry("SMALLINT", "SMALLINT"),
            Map.entry("INT", "INT"),
            Map.entry("INTEGER", "INTEGER"),
            Map.entry("BIGINT", "BIGINT"),
            Map.entry("NUMBER", "NUMBER"),
            Map.entry("NUMERIC", "NUMERIC"),
            Map.entry("DECIMAL", "DECIMAL"),
            Map.entry("DEC", "DEC"),
            Map.entry("DOUBLE PRECISION", "DOUBLE PRECISION"),
            Map.entry("CHAR", "CHAR"),
            Map.entry("CHARACTER", "CHARACTER"),
            Map.entry("NCHAR", "NCHAR"),
            Map.entry("VARCHAR", "VARCHAR"),
            Map.entry("VARCHAR2", "VARCHAR2"),
            Map.entry("CHARACTER VARYING", "CHARACTER VARYING"),
            Map.entry("NVARCHAR", "NVARCHAR"),
            Map.entry("NVARCHAR2", "NVARCHAR2"),
            Map.entry("TEXT", "TEXT"),
            Map.entry("TINYTEXT", "TINYTEXT"),
            Map.entry("MEDIUMTEXT", "MEDIUMTEXT"),
            Map.entry("LONGTEXT", "LONGTEXT"),
            Map.entry("CLOB", "CLOB"),
            Map.entry("NCLOB", "NCLOB"),
            Map.entry("CHARACTER LARGE OBJECT", "CHARACTER LARGE OBJECT"),
            Map.entry("DATE", "DATE"),
            Map.entry("TIMESTAMP", "TIMESTAMP"),
            Map.entry("TIMESTAMPTZ", "TIMESTAMPTZ"),
            Map.entry("DATETIME", "DATETIME"),
            Map.entry("DATETIME2", "DATETIME2"),
            Map.entry("SMALLDATETIME", "SMALLDATETIME"),
            Map.entry("BINARY", "BINARY"),
            Map.entry("VARBINARY", "VARBINARY"),
            Map.entry("BYTEA", "BYTEA"),
            Map.entry("RAW", "RAW"),
            Map.entry("BLOB", "BLOB"),
            Map.entry("TINYBLOB", "TINYBLOB"),
            Map.entry("MEDIUMBLOB", "MEDIUMBLOB"),
            Map.entry("LONGBLOB", "LONGBLOB"),
            Map.entry("BINARY LARGE OBJECT", "BINARY LARGE OBJECT"),
            Map.entry("UUID", "UUID"),
            Map.entry("JSON", "JSON"),
            Map.entry("JSONB", "JSONB"));

    private static final Map<String, @Untainted String> UNITS = Map.of(
            "CHAR", "CHAR",
            "BYTE", "BYTE",
            "OCTETS", "OCTETS",
            "CODEUNITS16", "CODEUNITS16",
            "CODEUNITS32", "CODEUNITS32");

    private static final Map<String, @Untainted String> TAIL_MODIFIERS = Map.of(
            "UNSIGNED", "UNSIGNED",
            "WITH TIME ZONE", "WITH TIME ZONE",
            "WITHOUT TIME ZONE", "WITHOUT TIME ZONE",
            "WITH LOCAL TIME ZONE", "WITH LOCAL TIME ZONE",
            "FOR BIT DATA", "FOR BIT DATA");

    private static final String PLACEHOLDER_LENGTH = "{length}";
    private static final String PLACEHOLDER_PRECISION = "{precision}";
    private static final String PLACEHOLDER_SCALE = "{scale}";

    private ColumnTypeTemplates() {
    }

    /**
     * Validates and normalizes an override key to one of the thirteen supported lowercase names.
     * Raw invalid keys are never echoed in exception messages.
     *
     * @param key the candidate override key
     * @return the canonical lowercase override key
     * @throws IllegalArgumentException if {@code key} is {@code null}, blank, or not one of the
     *     thirteen supported column type keys
     */
    public static String normalizeKey(@Nullable String key) {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("Unknown column type override key.");
        }
        String canonical = KEYS.get(key.toLowerCase(Locale.ROOT));
        if (canonical == null) {
            throw new IllegalArgumentException("Unknown column type override key.");
        }
        return canonical;
    }

    /**
     * Returns the immutable set of the thirteen supported override keys.
     *
     * @return the supported column type keys
     */
    public static Set<String> allowedKeys() {
        return KEYS.keySet();
    }

    /**
     * Validates {@code template} against the positive structural grammar whitelist and the
     * placeholder rules for {@code key}, returning a canonicalized SQL type template constructed
     * strictly from whitelisted constants and digit tokens. Raw invalid input is never echoed in
     * exception messages.
     *
     * @param key one of the thirteen supported column type keys
     * @param template the candidate SQL column type template
     * @return the canonicalized {@code @Untainted} SQL type template
     * @throws IllegalArgumentException if {@code key} or {@code template} is {@code null} or
     *     violates the whitelist grammar
     */
    public static @Untainted String validate(@Nullable String key, @Nullable String template) {
        String normalizedKey = normalizeKey(key);
        return parse(normalizedKey, template).canonical();
    }

    /**
     * Renders a validated fixed-type template (zero placeholders allowed).
     *
     * @param key one of the eight fixed column type keys
     * @param template the candidate SQL type template
     * @return the rendered {@code @Untainted} SQL type spelling
     * @throws IllegalArgumentException if {@code key} is not a fixed type key or {@code template}
     *     is invalid
     */
    public static @Untainted String renderFixed(@Nullable String key, @Nullable String template) {
        String normalizedKey = normalizeKey(key);
        if (!FIXED_KEYS.contains(normalizedKey)) {
            throw new IllegalArgumentException("Override key is not a fixed column type.");
        }
        return parse(normalizedKey, template).canonical();
    }

    /**
     * Renders a validated single-length template, substituting {@code {length}} when present.
     *
     * @param key one of {@code char}, {@code varchar}, {@code nvarchar}, or {@code varbinary}
     * @param template the candidate SQL type template
     * @param length positive length to substitute (must be at least 1)
     * @return the rendered {@code @Untainted} SQL type spelling
     * @throws IllegalArgumentException if {@code length < 1}, {@code key} is not a length type
     *     key, or {@code template} is invalid
     */
    public static @Untainted String renderLength(@Nullable String key, @Nullable String template, @Untainted int length) {
        ColumnTypes.requirePositiveLength(length);
        String normalizedKey = normalizeKey(key);
        if (!LENGTH_KEYS.contains(normalizedKey)) {
            throw new IllegalArgumentException("Override key is not a length column type.");
        }
        ParsedTemplate parsed = parse(normalizedKey, template);
        return parsed.render(length, null, null);
    }

    /**
     * Renders a validated {@code decimal} template, substituting {@code {precision}} and
     * {@code {scale}} when present.
     *
     * @param template the candidate SQL type template for {@code decimal}
     * @param precision total decimal digits (must be at least 1)
     * @param scale fractional decimal digits (must satisfy {@code 0 <= scale <= precision})
     * @return the rendered {@code @Untainted} SQL type spelling
     * @throws IllegalArgumentException if precision/scale bounds are violated or {@code template}
     *     is invalid
     */
    public static @Untainted String renderDecimal(@Nullable String template, @Untainted int precision, @Untainted int scale) {
        ColumnTypes.requireDecimalPrecisionAndScale(precision, scale);
        ParsedTemplate parsed = parse(KEY_DECIMAL, template);
        return parsed.render(null, precision, scale);
    }

    private static ParsedTemplate parse(String key, @Nullable String raw) {
        return parseTemplate(key, raw);
    }

    static ParsedTemplate parseTemplate(String key, @Nullable String raw) {
        String normalized = normalizeCharacters(key, raw);
        int open = normalized.indexOf('(');
        int close = normalized.indexOf(')');
        if (open != normalized.lastIndexOf('(') || close != normalized.lastIndexOf(')')) {
            throw invalid(key);
        }
        if ((open < 0) != (close < 0) || (open >= 0 && close <= open)) {
            throw invalid(key);
        }

        @Untainted String baseType;
        Args args;
        @Untainted String tail;

        if (open < 0) {
            BaseAndTail split = splitBaseAndTail(key, normalized);
            baseType = split.baseType();
            args = null;
            tail = split.tail();
        } else {
            String basePart = trimSpaces(normalized.substring(0, open));
            baseType = BASE_TYPES.get(basePart.toUpperCase(Locale.ROOT));
            if (baseType == null) {
                throw invalid(key);
            }
            String argsPart = trimSpaces(normalized.substring(open + 1, close));
            if (argsPart.isEmpty()) {
                throw invalid(key);
            }
            args = parseArgs(key, argsPart);
            String tailPart = trimSpaces(normalized.substring(close + 1));
            if (tailPart.isEmpty()) {
                tail = null;
            } else {
                tail = TAIL_MODIFIERS.get(tailPart.toUpperCase(Locale.ROOT));
                if (tail == null) {
                    throw invalid(key);
                }
            }
        }

        if (args != null) {
            validatePlaceholders(key, args);
        }
        return new ParsedTemplate(baseType, args, tail);
    }

    private static String normalizeCharacters(String key, @Nullable String raw) {
        if (raw == null || raw.isEmpty()) {
            throw invalid(key);
        }
        StringBuilder out = new StringBuilder(raw.length());
        boolean lastWasSpace = true; // trim leading spaces
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (!isAllowedChar(c)) {
                throw invalid(key);
            }
            if (c == ' ') {
                if (!lastWasSpace) {
                    out.append(' ');
                    lastWasSpace = true;
                }
            } else {
                out.append(c);
                lastWasSpace = false;
            }
        }
        int end = out.length();
        while (end > 0 && out.charAt(end - 1) == ' ') {
            end--;
        }
        if (end == 0) {
            throw invalid(key);
        }
        return out.substring(0, end);
    }

    private static boolean isAllowedChar(char c) {
        return (c >= 'A' && c <= 'Z')
                || (c >= 'a' && c <= 'z')
                || (c >= '0' && c <= '9')
                || c == '_'
                || c == '('
                || c == ')'
                || c == ','
                || c == '{'
                || c == '}'
                || c == ' ';
    }

    private static String trimSpaces(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && s.charAt(start) == ' ') {
            start++;
        }
        while (end > start && s.charAt(end - 1) == ' ') {
            end--;
        }
        return s.substring(start, end);
    }

    private static BaseAndTail splitBaseAndTail(String key, String normalized) {
        String upper = normalized.toUpperCase(Locale.ROOT);
        @Untainted String exact = BASE_TYPES.get(upper);
        if (exact != null) {
            return new BaseAndTail(exact, null);
        }
        for (Map.Entry<String, @Untainted String> entry : TAIL_MODIFIERS.entrySet()) {
            String suffix = " " + entry.getKey();
            if (upper.endsWith(suffix)) {
                String prefix = trimSpaces(upper.substring(0, upper.length() - suffix.length()));
                @Untainted String base = BASE_TYPES.get(prefix);
                if (base != null) {
                    return new BaseAndTail(base, entry.getValue());
                }
            }
        }
        throw invalid(key);
    }

    private static Args parseArgs(String key, String argsPart) {
        String[] segments = argsPart.split(",", -1);
        if (segments.length == 1) {
            String first = trimSpaces(segments[0]);
            if (first.isEmpty()) {
                throw invalid(key);
            }
            if ("MAX".equalsIgnoreCase(first)) {
                return new Args.Max();
            }
            String[] parts = first.split(" ", -1);
            if (parts.length > 2) {
                throw invalid(key);
            }
            ArgValue value = parseArg1Value(key, parts[0]);
            @Untainted String unit = null;
            if (parts.length == 2) {
                unit = UNITS.get(parts[1].toUpperCase(Locale.ROOT));
                if (unit == null) {
                    throw invalid(key);
                }
            }
            return new Args.Single(value, unit);
        }
        if (segments.length == 2) {
            String first = trimSpaces(segments[0]);
            String second = trimSpaces(segments[1]);
            if (first.isEmpty() || second.isEmpty()) {
                throw invalid(key);
            }
            ArgValue precision = parsePrecisionArg(key, first);
            ArgValue scale = parseScaleArg(key, second);
            if (precision instanceof ArgValue.Digits(var total) && scale instanceof ArgValue.Digits(var fraction)
                    && new BigInteger(fraction).compareTo(new BigInteger(total)) > 0) {
                throw invalid(key);
            }
            return new Args.Pair(precision, scale);
        }
        throw invalid(key);
    }

    private static ArgValue parseArg1Value(String key, String token) {
        if (PLACEHOLDER_LENGTH.equals(token)) {
            return new ArgValue.LengthPlaceholder();
        }
        if (PLACEHOLDER_PRECISION.equals(token)) {
            return new ArgValue.PrecisionPlaceholder();
        }
        return new ArgValue.Digits(validatePositiveInt(key, token));
    }

    private static ArgValue parsePrecisionArg(String key, String token) {
        if (PLACEHOLDER_PRECISION.equals(token)) {
            return new ArgValue.PrecisionPlaceholder();
        }
        return new ArgValue.Digits(validatePositiveInt(key, token));
    }

    private static ArgValue parseScaleArg(String key, String token) {
        if (PLACEHOLDER_SCALE.equals(token)) {
            return new ArgValue.ScalePlaceholder();
        }
        return new ArgValue.Digits(validateNonNegativeInt(key, token));
    }

    private static @Untainted String validatePositiveInt(String key, String token) {
        if (token.isEmpty() || token.charAt(0) < '1' || token.charAt(0) > '9') {
            throw invalid(key);
        }
        return copyDigits(key, token);
    }

    private static @Untainted String validateNonNegativeInt(String key, String token) {
        if (token.isEmpty()) {
            throw invalid(key);
        }
        if ("0".equals(token)) {
            return "0";
        }
        if (token.charAt(0) < '1' || token.charAt(0) > '9') {
            throw invalid(key);
        }
        return copyDigits(key, token);
    }

    private static @Untainted String copyDigits(String key, String token) {
        // As with the type names, what goes into the SQL is this class's own text for each part of what was given, never that text itself.
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < token.length(); i++) {
            @Untainted String digit = switch (token.charAt(i)) {
                case '0' -> "0";
                case '1' -> "1";
                case '2' -> "2";
                case '3' -> "3";
                case '4' -> "4";
                case '5' -> "5";
                case '6' -> "6";
                case '7' -> "7";
                case '8' -> "8";
                case '9' -> "9";
                default -> throw invalid(key);
            };
            digits.append(digit);
        }
        return digits.toString();
    }

    private static void validatePlaceholders(String key, Args args) {
        if (FIXED_KEYS.contains(key)) {
            if (args.hasAnyPlaceholder()) {
                throw invalid(key);
            }
            return;
        }
        if (LENGTH_KEYS.contains(key)) {
            // A length type has one argument: a pair would pass here and fail only in the DDL.
            if (args instanceof Args.Pair || args.hasPrecisionPlaceholder() || args.hasScalePlaceholder()) {
                throw invalid(key);
            }
            return;
        }
        if (KEY_DECIMAL.equals(key)) {
            if (args.hasLengthPlaceholder()) {
                throw invalid(key);
            }
            return;
        }
        throw invalid(key);
    }

    private static IllegalArgumentException invalid(String key) {
        return new IllegalArgumentException("Invalid column type template for key '" + key + "'.");
    }

    private record BaseAndTail(@Untainted String baseType, @Nullable @Untainted String tail) {
    }

    private sealed interface ArgValue permits ArgValue.Digits, ArgValue.LengthPlaceholder,
            ArgValue.PrecisionPlaceholder, ArgValue.ScalePlaceholder {
        @Untainted String render(@Nullable @Untainted Integer length, @Nullable @Untainted Integer precision, @Nullable @Untainted Integer scale);

        @Untainted String canonical();

        record Digits(@Untainted String value) implements ArgValue {
            @Override
            public @Untainted String render(@Nullable @Untainted Integer length, @Nullable @Untainted Integer precision, @Nullable @Untainted Integer scale) {
                return value;
            }

            @Override
            public @Untainted String canonical() {
                return value;
            }
        }

        record LengthPlaceholder() implements ArgValue {
            @Override
            public @Untainted String render(@Nullable @Untainted Integer length, @Nullable @Untainted Integer precision, @Nullable @Untainted Integer scale) {
                return Integer.toString(length != null ? length : 0);
            }

            @Override
            public @Untainted String canonical() {
                return PLACEHOLDER_LENGTH;
            }
        }

        record PrecisionPlaceholder() implements ArgValue {
            @Override
            public @Untainted String render(@Nullable @Untainted Integer length, @Nullable @Untainted Integer precision, @Nullable @Untainted Integer scale) {
                return Integer.toString(precision != null ? precision : 0);
            }

            @Override
            public @Untainted String canonical() {
                return PLACEHOLDER_PRECISION;
            }
        }

        record ScalePlaceholder() implements ArgValue {
            @Override
            public @Untainted String render(@Nullable @Untainted Integer length, @Nullable @Untainted Integer precision, @Nullable @Untainted Integer scale) {
                return Integer.toString(scale != null ? scale : 0);
            }

            @Override
            public @Untainted String canonical() {
                return PLACEHOLDER_SCALE;
            }
        }
    }

    private sealed interface Args permits Args.Max, Args.Single, Args.Pair {
        boolean hasLengthPlaceholder();

        boolean hasPrecisionPlaceholder();

        boolean hasScalePlaceholder();

        default boolean hasAnyPlaceholder() {
            return hasLengthPlaceholder() || hasPrecisionPlaceholder() || hasScalePlaceholder();
        }

        @Untainted String canonical();

        @Untainted String render(@Nullable @Untainted Integer length, @Nullable @Untainted Integer precision, @Nullable @Untainted Integer scale);

        record Max() implements Args {
            @Override
            public boolean hasLengthPlaceholder() {
                return false;
            }

            @Override
            public boolean hasPrecisionPlaceholder() {
                return false;
            }

            @Override
            public boolean hasScalePlaceholder() {
                return false;
            }

            @Override
            public @Untainted String canonical() {
                return "MAX";
            }

            @Override
            public @Untainted String render(@Nullable @Untainted Integer length, @Nullable @Untainted Integer precision, @Nullable @Untainted Integer scale) {
                return "MAX";
            }
        }

        record Single(ArgValue value, @Nullable @Untainted String unit) implements Args {
            @Override
            public boolean hasLengthPlaceholder() {
                return value instanceof ArgValue.LengthPlaceholder;
            }

            @Override
            public boolean hasPrecisionPlaceholder() {
                return value instanceof ArgValue.PrecisionPlaceholder;
            }

            @Override
            public boolean hasScalePlaceholder() {
                return value instanceof ArgValue.ScalePlaceholder;
            }

            @Override
            public @Untainted String canonical() {
                return unit == null ? value.canonical() : value.canonical() + " " + unit;
            }

            @Override
            public @Untainted String render(@Nullable @Untainted Integer length, @Nullable @Untainted Integer precision, @Nullable @Untainted Integer scale) {
                @Untainted String rendered = value.render(length, precision, scale);
                return unit == null ? rendered : rendered + " " + unit;
            }
        }

        record Pair(ArgValue first, ArgValue second) implements Args {
            @Override
            public boolean hasLengthPlaceholder() {
                return first instanceof ArgValue.LengthPlaceholder || second instanceof ArgValue.LengthPlaceholder;
            }

            @Override
            public boolean hasPrecisionPlaceholder() {
                return first instanceof ArgValue.PrecisionPlaceholder || second instanceof ArgValue.PrecisionPlaceholder;
            }

            @Override
            public boolean hasScalePlaceholder() {
                return first instanceof ArgValue.ScalePlaceholder || second instanceof ArgValue.ScalePlaceholder;
            }

            @Override
            public @Untainted String canonical() {
                return first.canonical() + ", " + second.canonical();
            }

            @Override
            public @Untainted String render(@Nullable @Untainted Integer length, @Nullable @Untainted Integer precision, @Nullable @Untainted Integer scale) {
                return first.render(length, precision, scale) + ", " + second.render(length, precision, scale);
            }
        }
    }

    record ParsedTemplate(@Untainted String baseType, @Nullable Args args, @Nullable @Untainted String tail) {
        @Untainted String canonical() {
            StringBuilder out = new StringBuilder(baseType);
            if (args != null) {
                out.append('(').append(args.canonical()).append(')');
            }
            if (tail != null) {
                out.append(' ').append(tail);
            }
            return out.toString();
        }

        @Untainted String render(@Nullable @Untainted Integer length, @Nullable @Untainted Integer precision, @Nullable @Untainted Integer scale) {
            StringBuilder out = new StringBuilder(baseType);
            if (args != null) {
                out.append('(').append(args.render(length, precision, scale)).append(')');
            }
            if (tail != null) {
                out.append(' ').append(tail);
            }
            return out.toString();
        }
    }
}
