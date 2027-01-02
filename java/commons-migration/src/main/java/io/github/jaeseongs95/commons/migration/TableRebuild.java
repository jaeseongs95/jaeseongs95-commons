// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

/**
 * The definitions a table is made or changed again from: its columns, primary key and indexes as the catalog says them, each checked before it is written into a statement.
 */
final class TableRebuild {
    /** One catalog column together with whether it is an identity/auto-increment column. */
    record TableColumn(DdlSyntax.Column column, boolean identity) {
    }

    private static final Set<String> ALLOWED_BASE_TYPE_NAMES = Set.of(
            "BIGINT", "INT8", "INT", "INTEGER", "INT4", "SMALLINT", "INT2", "TINYINT", "MEDIUMINT",
            "SERIAL", "BIGSERIAL", "SMALLSERIAL", "SERIAL2", "SERIAL4", "SERIAL8",
            "DECIMAL", "NUMERIC", "DEC", "FIXED", "NUMBER", "FLOAT", "FLOAT4", "FLOAT8",
            "DOUBLE", "DOUBLE PRECISION", "REAL", "DECFLOAT", "MONEY", "SMALLMONEY", "BINARY_FLOAT", "BINARY_DOUBLE",
            "CHAR", "CHARACTER", "NCHAR", "NATIONAL CHAR", "NATIONAL CHARACTER",
            "VARCHAR", "VARCHAR2", "CHARACTER VARYING", "CHAR VARYING", "NVARCHAR", "NVARCHAR2",
            "NATIONAL CHAR VARYING", "NATIONAL CHARACTER VARYING", "LONG VARCHAR",
            "TEXT", "TINYTEXT", "MEDIUMTEXT", "LONGTEXT", "CLOB", "NCLOB", "NTEXT", "LONG", "LONG RAW",
            "BPCHAR", "NAME", "CITEXT", "SYSNAME", "UNIQUEIDENTIFIER", "UUID", "GUID",
            "BIT", "BIT VARYING", "VARBIT", "BOOL", "BOOLEAN",
            "BINARY", "BINARY LARGE OBJECT", "VARBINARY", "BLOB", "TINYBLOB", "MEDIUMBLOB", "LONGBLOB", "BYTEA", "RAW", "IMAGE",
            "GRAPHIC", "VARGRAPHIC", "DBCLOB", "ROWID", "UROWID",
            "DATE", "TIME", "DATETIME", "DATETIME2", "SMALLDATETIME", "DATETIMEOFFSET", "TIMESTAMP", "TIMESTAMPTZ", "TIMETZ",
            "INTERVAL", "YEAR", "JSON", "JSONB", "XML", "XMLTYPE", "INET", "CIDR", "MACADDR", "MACADDR8",
            "OID", "REGCLASS", "REGTYPE", "TSVECTOR", "TSQUERY", "GEOMETRY", "GEOGRAPHY", "HSTORE",
            "POINT", "LINESTRING", "POLYGON", "MULTIPOINT", "MULTILINESTRING", "MULTIPOLYGON", "GEOMETRYCOLLECTION", "GEOMCOLLECTION", "INET4", "INET6");
    private static final Set<String> ALLOWED_LENGTH_UNITS = Set.of(
            "MAX", "CHAR", "BYTE", "OCTETS", "CODEUNITS16", "CODEUNITS32");
    private static final Set<String> ALLOWED_INTERVAL_UNITS = Set.of(
            "YEAR", "MONTH", "DAY", "HOUR", "MINUTE", "SECOND");
    private static final Pattern SAFE_TYPE_PRECISION = Pattern.compile("^[0-9]+$");
    private static final Pattern SAFE_TYPE_LENGTH_UNIT = Pattern.compile("^[0-9]+\\s+([A-Za-z0-9_]+)$");
    private static final Pattern SAFE_ENUM_SET_TYPE = Pattern.compile("^(?i)(ENUM|SET)\\s*\\((.*)\\)$");
    private static final Pattern SAFE_INTERVAL_TYPE = Pattern.compile(
            "(?i)^INTERVAL\\s+(YEAR|MONTH|DAY|HOUR|MINUTE|SECOND)(?:\\s*\\(\\s*[0-9]{1,2}\\s*\\))?(?:\\s+TO\\s+(YEAR|MONTH|DAY|HOUR|MINUTE|SECOND)(?:\\s*\\(\\s*[0-9]{1,2}\\s*\\))?)?$");
    private static final Pattern NUMERIC_LITERAL = Pattern.compile("^[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?$");
    private static final Set<String> SAFE_DEFAULT_CONSTANTS = Set.of("TRUE", "FALSE", "UNKNOWN", "NULL");
    private static final Pattern SAFE_DEFAULT_FUNCTION = Pattern.compile(
            "(?i)^(?:"
                    + "CURRENT[_ ]TIMESTAMP(?:\\(\\s*[0-9]{0,2}\\s*\\))?"
                    + "|CURRENT[_ ]DATE(?:\\(\\s*\\))?"
                    + "|CURRENT[_ ]TIME(?:\\(\\s*[0-9]{0,2}\\s*\\))?"
                    + "|LOCALTIMESTAMP(?:\\(\\s*[0-9]{0,2}\\s*\\))?"
                    + "|LOCALTIME(?:\\(\\s*[0-9]{0,2}\\s*\\))?"
                    + "|SYSDATE"
                    + "|SYSTIMESTAMP"
                    + "|CURRENT[_ ]USER"
                    + "|SESSION_USER"
                    + "|USER"
                    + "|NOW\\(\\s*[0-9]{0,2}\\s*\\)"
                    + "|GETDATE\\(\\s*\\)"
                    + "|GETUTCDATE\\(\\s*\\)"
                    + "|SYSUTCDATETIME\\(\\s*\\)"
                    + "|SYSDATETIME\\(\\s*\\)"
                    + "|SYSDATETIMEOFFSET\\(\\s*\\)"
                    + "|UTC_TIMESTAMP(?:\\(\\s*[0-9]{0,2}\\s*\\))?"
                    + "|NEWID\\(\\s*\\)"
                    + "|NEWSEQUENTIALID\\(\\s*\\)"
                    + "|GEN_RANDOM_UUID\\(\\s*\\)"
                    + "|UUID\\(\\s*\\)"
                    + "|SYS_GUID\\(\\s*\\)"
                    + "|RANDOM_UUID\\(\\s*\\)"
                    + ")$");
    private static final Pattern NAME_OF_THE_CATALOG = Pattern.compile("[A-Za-z0-9_]+");
    private static final Pattern ON_UPDATE = Pattern.compile(
            "(?i)\\bon update (?:CURRENT_TIMESTAMP|NOW|LOCALTIMESTAMP|LOCALTIME)(?:\\(\\s*([0-6]?)\\s*\\))?");
    /** {@code microsoft.sql.Types.DATETIMEOFFSET}, which the SQL Server driver reports instead of a JDBC type. */
    private static final int SQL_SERVER_DATETIMEOFFSET = -155;
    private static final Pattern TYPED_TEMPORAL_PREFIX = Pattern.compile("(?i)^(DATE|TIME|TIMESTAMP)\\s+(?=')");
    private static final Pattern POSTGRES_NEXTVAL = Pattern.compile("(?i)^nextval\\('[A-Za-z0-9_.$\"]+'(?:::(?:regclass|text))?\\)$");


    private TableRebuild() {
    }

    private static void checkSafeTypeName(@Nullable String value) {
        if (value == null || value.isBlank() || containsIsoControl(value)) {
            throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
        }
        String text = value.strip().replaceAll("\\s+", " ");
        // Strip optional trailing array suffixes ("[]", "[][]").
        while (text.endsWith("[]")) {
            text = text.substring(0, text.length() - 2).strip();
        }
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
        }
        // INTERVAL <unit>[(p)] [TO <unit>[(s)]]
        Matcher interval = SAFE_INTERVAL_TYPE.matcher(text);
        if (interval.matches()) {
            String firstUnit = interval.group(1).toUpperCase(Locale.ROOT);
            String secondUnit = interval.group(2);
            if (ALLOWED_INTERVAL_UNITS.contains(firstUnit)
                    && (secondUnit == null || ALLOWED_INTERVAL_UNITS.contains(secondUnit.toUpperCase(Locale.ROOT)))) {
                return;
            }
            throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
        }
        // MySQL/MariaDB ENUM('a','b') / SET('x','y')
        Matcher enumSet = SAFE_ENUM_SET_TYPE.matcher(text);
        if (enumSet.matches()) {
            validateEnumLiteralList(enumSet.group(2));
            return;
        }
        // Parse: <base type words> [ ( <allowed length/precision args> ) ] [ <allowed trailing modifier> ]
        int openParen = text.indexOf('(');
        String basePart;
        String suffixPart;
        if (openParen >= 0) {
            int closeParen = text.indexOf(')', openParen + 1);
            if (closeParen < 0 || text.indexOf('(', openParen + 1) >= 0) {
                throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
            }
            basePart = text.substring(0, openParen).strip();
            String argsPart = text.substring(openParen + 1, closeParen).strip();
            suffixPart = text.substring(closeParen + 1).strip();
            validateTypeArguments(argsPart, suffixPart);
        } else {
            String[] split = extractBaseAndModifier(text);
            basePart = split[0];
            suffixPart = split[1];
        }
        if (!isAllowedBaseType(basePart) || !isAllowedTypeModifier(suffixPart)) {
            throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
        }
    }

    private static boolean isAllowedBaseType(String basePart) {
        String upper = basePart.toUpperCase(Locale.ROOT);
        if (ALLOWED_BASE_TYPE_NAMES.contains(upper)) {
            return true;
        }
        // PostgreSQL internal array aliases such as "_text", "_int4", "_varchar".
        return upper.length() > 1 && upper.charAt(0) == '_' && ALLOWED_BASE_TYPE_NAMES.contains(upper.substring(1));
    }

    private static String[] extractBaseAndModifier(String text) {
        String upper = text.toUpperCase(Locale.ROOT);
        for (String modifier : List.of(
                " WITH LOCAL TIME ZONE", " WITHOUT TIME ZONE", " WITH TIME ZONE",
                " FOR BIT DATA", " FOR SBCS DATA", " FOR MIXED DATA",
                " UNSIGNED ZEROFILL", " UNSIGNED", " SIGNED", " ZEROFILL", " IDENTITY")) {
            if (upper.endsWith(modifier)) {
                return new String[] {text.substring(0, text.length() - modifier.length()).strip(), modifier.strip()};
            }
        }
        return new String[] {text, ""};
    }

    private static boolean isAllowedTypeModifier(String modifier) {
        if (modifier.isEmpty()) {
            return true;
        }
        return switch (modifier.toUpperCase(Locale.ROOT)) {
            case "UNSIGNED", "SIGNED", "ZEROFILL", "UNSIGNED ZEROFILL",
                    "WITH TIME ZONE", "WITHOUT TIME ZONE", "WITH LOCAL TIME ZONE",
                    "FOR BIT DATA", "FOR SBCS DATA", "FOR MIXED DATA", "IDENTITY" -> true;
            default -> false;
        };
    }

    private static void validateTypeArguments(String argsPart, String suffixPart) {
        if (argsPart.isEmpty()) {
            // Only Db2 placeholder metadata like "VARCHAR () FOR BIT DATA" / "CHAR () FOR BIT DATA" uses empty parens.
            if (!"FOR BIT DATA".equalsIgnoreCase(suffixPart)
                    && !"FOR SBCS DATA".equalsIgnoreCase(suffixPart)
                    && !"FOR MIXED DATA".equalsIgnoreCase(suffixPart)) {
                throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
            }
            return;
        }
        String[] parts = argsPart.split(",", -1);
        if (parts.length > 2) {
            throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
        }
        for (int i = 0; i < parts.length; i++) {
            String atom = parts[i].strip();
            if (atom.isEmpty()) {
                throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
            }
            if (i == 0 && "MAX".equalsIgnoreCase(atom) && parts.length == 1) {
                return;
            }
            if (SAFE_TYPE_PRECISION.matcher(atom).matches()) {
                continue;
            }
            if (i == 0 && parts.length == 1) {
                Matcher withUnit = SAFE_TYPE_LENGTH_UNIT.matcher(atom);
                if (withUnit.matches() && ALLOWED_LENGTH_UNITS.contains(withUnit.group(1).toUpperCase(Locale.ROOT))) {
                    return;
                }
            }
            throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
        }
    }

    private static void validateEnumLiteralList(String body) {
        if (body.isBlank()) {
            throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
        }
        int i = 0;
        int len = body.length();
        boolean expectLiteral = true;
        while (i < len) {
            while (i < len && body.charAt(i) == ' ') {
                i++;
            }
            if (expectLiteral) {
                if (i >= len || body.charAt(i) != '\'') {
                    throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
                }
                i = consumeAnsiLiteral(body, i);
                expectLiteral = false;
            } else if (i < len) {
                if (body.charAt(i) != ',') {
                    throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
                }
                i++;
                expectLiteral = true;
            }
        }
        if (expectLiteral) {
            throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
        }
    }

    private static int consumeAnsiLiteral(String text, int quoteStart) {
        int i = quoteStart + 1;
        int length = text.length();
        while (i < length) {
            char ch = text.charAt(i);
            if (ch == '\\') {
                throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
            }
            if (ch == '\'') {
                if (i + 1 < length && text.charAt(i + 1) == '\'') {
                    i += 2;
                    continue;
                }
                return i + 1;
            }
            i++;
        }
        throw new IllegalArgumentException("Invalid SQL type name in database metadata.");
    }

    private static boolean containsIsoControl(String text) {
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (Character.isISOControl(cp)) {
                return true;
            }
            i += Character.charCount(cp);
        }
        return false;
    }

    static String normalizeSafeDefaultExpression(String expression, boolean backslashEscapes) {
        if (expression.isEmpty() || containsIsoControl(expression)) {
            throw new IllegalArgumentException("Invalid column default expression.");
        }
        verifyParenthesisBalance(expression, backslashEscapes);
        String inner = expression;
        int wrapped = 0;
        while (hasEnclosingParentheses(inner, backslashEscapes)) {
            inner = inner.substring(1, inner.length() - 1).strip();
            wrapped++;
        }
        if (inner.isEmpty()) {
            throw new IllegalArgumentException("Unsafe column default expression: " + expression);
        }
        String normalizedInner = validateInnerDefault(inner, expression, backslashEscapes);
        if (normalizedInner.equals(inner)) {
            return expression;
        }
        return "(".repeat(wrapped) + normalizedInner + ")".repeat(wrapped);
    }

    private static void verifyParenthesisBalance(String text, boolean backslashEscapes) {
        int depth = 0;
        boolean inLiteral = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inLiteral) {
                if (backslashEscapes && c == '\\') {
                    if (i + 1 >= text.length()) {
                        throw new IllegalArgumentException("Unterminated string literal in column default expression: " + text);
                    }
                    i++;
                } else if (c == '\'') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '\'') {
                        i++;
                    } else {
                        inLiteral = false;
                    }
                }
            } else if (c == '\'') {
                inLiteral = true;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth < 0) {
                    throw new IllegalArgumentException("Unbalanced parentheses in column default expression: " + text);
                }
            }
        }
        if (inLiteral || depth != 0) {
            throw new IllegalArgumentException("Malformed column default expression: " + text);
        }
    }

    private static boolean hasEnclosingParentheses(String text, boolean backslashEscapes) {
        if (text.length() < 2 || text.charAt(0) != '(' || text.charAt(text.length() - 1) != ')') {
            return false;
        }
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'') {
                i = endOfLiteral(text, i, backslashEscapes);
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return i == text.length() - 1;
                }
            }
        }
        return false;
    }

    private static String validateInnerDefault(String inner, String original, boolean backslashEscapes) {
        if (startsWithStringLiteral(inner)) {
            int quoteStart = inner.charAt(0) == '\'' ? 0 : 1;
            return parseLiteralWithOptionalCast(inner, quoteStart, original, backslashEscapes);
        }
        Matcher temporal = TYPED_TEMPORAL_PREFIX.matcher(inner);
        if (temporal.find()) {
            return parseLiteralWithOptionalCast(inner, temporal.end(), original, backslashEscapes);
        }
        if (POSTGRES_NEXTVAL.matcher(inner).matches()) {
            return inner;
        }
        int castAt = findCastOutsideLiteral(inner, backslashEscapes);
        String base = inner;
        int baseWrapped = 0;
        if (castAt >= 0) {
            base = inner.substring(0, castAt).strip();
            String castType = inner.substring(castAt + 2).strip();
            checkSafeTypeName(castType);
            while (hasEnclosingParentheses(base, backslashEscapes)) {
                base = base.substring(1, base.length() - 1).strip();
                baseWrapped++;
            }
            if (base.isEmpty()) {
                throw new IllegalArgumentException("Unsafe column default expression: " + original);
            }
            if (startsWithStringLiteral(base)) {
                int quoteStart = base.charAt(0) == '\'' ? 0 : 1;
                String normalizedBase = parseLiteralOnly(base, quoteStart, original, backslashEscapes);
                if (normalizedBase.equals(base)) {
                    return inner;
                }
                return "(".repeat(baseWrapped) + normalizedBase + ")".repeat(baseWrapped) + "::" + castType;
            }
        }
        if (NUMERIC_LITERAL.matcher(base).matches()
                || SAFE_DEFAULT_CONSTANTS.contains(base.toUpperCase(Locale.ROOT))
                || SAFE_DEFAULT_FUNCTION.matcher(base).matches()) {
            return inner;
        }
        throw new IllegalArgumentException("Unsafe column default expression: " + original);
    }

    private static int findCastOutsideLiteral(String text, boolean backslashEscapes) {
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'') {
                i = endOfLiteral(text, i, backslashEscapes);
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (depth == 0 && c == ':' && i + 1 < text.length() && text.charAt(i + 1) == ':') {
                return i;
            }
        }
        return -1;
    }

    private static int endOfLiteral(String text, int quoteStart, boolean backslashEscapes) {
        for (int i = quoteStart + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (backslashEscapes && c == '\\') {
                i++;
            } else if (c == '\'') {
                if (i + 1 < text.length() && text.charAt(i + 1) == '\'') {
                    i++;
                } else {
                    return i;
                }
            }
        }
        return text.length() - 1;
    }

    private static String parseLiteralOnly(String inner, int quoteStart, String original, boolean backslashEscapes) {
        String normalized = parseLiteralWithOptionalCast(inner, quoteStart, original, backslashEscapes);
        if (findCastOutsideLiteral(normalized, false) >= 0) {
            throw new IllegalArgumentException("Unsafe SQL token in column default expression: " + original);
        }
        return normalized;
    }

    private static boolean startsWithStringLiteral(String text) {
        if (text.charAt(0) == '\'') {
            return true;
        }
        if (text.length() >= 2 && text.charAt(1) == '\'') {
            char prefix = Character.toUpperCase(text.charAt(0));
            return prefix == 'N' || prefix == 'X' || prefix == 'B';
        }
        return false;
    }

    private static String parseLiteralWithOptionalCast(String inner, int quoteStart, String original, boolean backslashEscapes) {
        char prefix = quoteStart == 1 ? Character.toUpperCase(inner.charAt(0)) : '\0';
        boolean hexOrBit = prefix == 'X' || prefix == 'B';
        boolean allowBackslash = !hexOrBit && backslashEscapes;
        StringBuilder normalized = new StringBuilder(inner.length());
        normalized.append(inner, 0, quoteStart + 1);
        int closing = -1;
        for (int i = quoteStart + 1; i < inner.length(); i++) {
            char c = inner.charAt(i);
            if (allowBackslash && c == '\\') {
                if (i + 1 >= inner.length()) {
                    throw new IllegalArgumentException("Unterminated string literal in column default expression: " + original);
                }
                char next = inner.charAt(i + 1);
                if (next == '\'') {
                    normalized.append("''");
                } else {
                    normalized.append('\\').append(next);
                }
                i++;
            } else if (c == '\'') {
                if (!hexOrBit && i + 1 < inner.length() && inner.charAt(i + 1) == '\'') {
                    normalized.append("''");
                    i++;
                } else {
                    normalized.append('\'');
                    closing = i;
                    break;
                }
            } else {
                if (prefix == 'X' && !isAsciiHexDigit(c)) {
                    throw new IllegalArgumentException("Invalid hex literal in column default expression.");
                }
                if (prefix == 'B' && c != '0' && c != '1') {
                    throw new IllegalArgumentException("Invalid bit literal in column default expression.");
                }
                normalized.append(c);
            }
        }
        if (closing < 0) {
            throw new IllegalArgumentException("Unterminated string literal in column default expression: " + original);
        }
        if (prefix == 'B' && closing == quoteStart + 1) {
            throw new IllegalArgumentException("Empty bit literal in column default expression.");
        }
        String rest = inner.substring(closing + 1).strip();
        if (rest.isEmpty()) {
            return normalized.toString();
        }
        if (rest.startsWith("::")) {
            String castType = rest.substring(2).strip();
            checkSafeTypeName(castType);
            return normalized.append("::").append(castType).toString();
        }
        throw new IllegalArgumentException("Unsafe SQL token in column default expression: " + original);
    }

    /**
     * Single-pass inspection of a table's columns together with whether each column is an identity column.
     */
    static List<TableColumn> columnsOf(SchemaMetadata schema, String table, ColumnTypes types, @Nullable Map<String, String> defaults) throws SQLException {
        String stored = schema.stored(table);
        List<TableColumn> columns = new ArrayList<>();
        try (ResultSet rows = schema.metadata.getColumns(schema.catalog, schema.schemaPattern(), schema.pattern(stored), "%")) {
            while (rows.next()) {
                if (!stored.equals(rows.getString("TABLE_NAME"))) {
                    continue;
                }
                // The columns of the answer are read in their order: a driver may give the default as a stream that is gone once a later column was read.
                String name = rows.getString("COLUMN_NAME");
                if (name == null) {
                    continue;
                }
                SchemaMetadata.checkIdentifier(name, "column");
                String type = typeOf(rows, types, schema.metadata);
                StringBuilder definition = new StringBuilder(type);
                boolean noNulls = rows.getInt("NULLABLE") == DatabaseMetaData.columnNoNulls;
                String catalogDefault = rows.getString("COLUMN_DEF");
                String defaultValue = defaults != null ? defaults.get(name) : catalogDefault;
                boolean identity = generates(rows);
                if (identity) {
                    definition.append(' ').append(types.identityClause());
                } else if (hasDefault(defaultValue)) {
                    String normalized = normalizeSafeDefaultExpression(defaultValue.strip(), schema.backslashEscapes);
                    definition.append(" DEFAULT ").append(normalized);
                }
                if (noNulls) {
                    definition.append(" NOT NULL");
                }
                columns.add(new TableColumn(new DdlSyntax.Column(name, definition.toString(), type), identity));
            }
        }
        return columns;
    }

    /**
     * Whether a default given as SQL text is one: a text value is in single quotes, so the bare word NULL is no default (MariaDB answers it for a column that has none, as
     * {@code information_schema.COLUMNS} holds it since 10.2.7), and a NULL default is no default either.
     */
    private static boolean hasDefault(@Nullable String sql) {
        return sql != null && !sql.isBlank() && !"NULL".equalsIgnoreCase(sql.strip());
    }

    /** The answers of {@link DatabaseMetaData#getColumns} to whether a column is one the database counts up; an empty text says it does not know. */
    private enum AutoIncrement { YES, NO }

    private static boolean generates(ResultSet column) throws SQLException {
        return AutoIncrement.YES.name().equals(column.getString("IS_AUTOINCREMENT"));
    }

    /**
     * The statements that make the primary key and the indexes of a table again, for a table in {@code schemaName} (or unqualified when {@code null}); a key or an index that holds one
     * of the {@code dropped} columns is left out, as the column goes.
     */
    static List<@Untainted String> indexStatements(SchemaMetadata metadataOf, String table, @Nullable @Untainted String schemaName, DdlSyntax ddl,
            List<@Untainted String> dropped) throws SQLException {
        Objects.requireNonNull(ddl, "ddl");
        Objects.requireNonNull(dropped, "dropped");
        @Untainted String safeTable = SchemaMetadata.requireIdentifier(table, "table");
        if (schemaName != null) {
            SchemaMetadata.checkIdentifier(schemaName, "schema");
        }
        @Untainted String stored = metadataOf.storedUntainted(safeTable);
        @Untainted String qualified = schemaName != null ? schemaName + "." + stored : stored;
        List<@Untainted String> statements = new ArrayList<>();
        Map<Short, String> key = new TreeMap<>();
        String keyName = null;
        try (ResultSet rows = metadataOf.metadata.getPrimaryKeys(metadataOf.catalog, metadataOf.schema, stored)) {
            while (rows.next()) {
                String columnName = rows.getString("COLUMN_NAME");
                if (columnName == null) {
                    continue;
                }
                SchemaMetadata.checkIdentifier(columnName, "column");
                short keySeq = rows.getShort("KEY_SEQ");
                if (keySeq <= 0 || key.containsKey(keySeq)) {
                    throw new IllegalArgumentException("Invalid primary key column sequence in database metadata.");
                }
                key.put(keySeq, columnName);
                String pkName = rows.getString("PK_NAME");
                if (pkName != null) {
                    SchemaMetadata.checkIdentifier(pkName, "primary key");
                }
                keyName = pkName;
            }
        }
        short expectedSeq = 1;
        for (short seq : key.keySet()) {
            if (seq != expectedSeq++) {
                throw new IllegalArgumentException("Non-contiguous primary key column sequence in database metadata.");
            }
        }
        if (!key.isEmpty() && key.values().stream().noneMatch(dropped::contains)) {
            String constraint = keyName == null ? "" : "CONSTRAINT " + keyName + " ";
            statements.add("ALTER TABLE " + qualified + " ADD " + constraint + "PRIMARY KEY (" + String.join(", ", key.values()) + ")");
        }
        Map<String, Map<Short, String[]>> indexes = new LinkedHashMap<>();
        Map<String, Boolean> unique = new LinkedHashMap<>();
        try (ResultSet rows = metadataOf.metadata.getIndexInfo(metadataOf.catalog, metadataOf.schema, stored, false, true)) {
            while (rows.next()) {
                boolean nonUnique = rows.getBoolean("NON_UNIQUE");
                String index = rows.getString("INDEX_NAME");
                short type = rows.getShort("TYPE");
                short ordinal = rows.getShort("ORDINAL_POSITION");
                String columnName = rows.getString("COLUMN_NAME");
                String ascOrDesc = rows.getString("ASC_OR_DESC");
                String filter = rows.getString("FILTER_CONDITION");
                if (type == DatabaseMetaData.tableIndexStatistic) {
                    continue;
                }
                if (filter != null && !filter.isBlank()) {
                    throw new IllegalArgumentException("Filtered indexes are not supported during table rebuild.");
                }
                if (index == null) {
                    continue;
                }
                if (columnName == null) {
                    throw new IllegalArgumentException("Expression or non-column index entries are not supported during table rebuild.");
                }
                SchemaMetadata.checkIdentifier(index, "index");
                SchemaMetadata.checkIdentifier(columnName, "column");
                if (ordinal <= 0) {
                    throw new IllegalArgumentException("Invalid index column ordinal position in database metadata.");
                }
                String direction;
                if (ascOrDesc == null || "A".equals(ascOrDesc)) {
                    direction = "A";
                } else if ("D".equals(ascOrDesc)) {
                    direction = "D";
                } else {
                    throw new IllegalArgumentException("Unsupported index sort direction in database metadata.");
                }
                Map<Short, String[]> indexParts = indexes.computeIfAbsent(index, _ -> new TreeMap<>());
                if (indexParts.containsKey(ordinal)) {
                    throw new IllegalArgumentException("Duplicate index column ordinal position in database metadata.");
                }
                indexParts.put(ordinal, new String[] {columnName, direction});
                boolean isUniqueRow = !nonUnique;
                Boolean previousUnique = unique.putIfAbsent(index, isUniqueRow);
                if (previousUnique != null && previousUnique != isUniqueRow) {
                    throw new IllegalArgumentException("Conflicting uniqueness metadata for index.");
                }
            }
        }
        List<String> keyColumns = List.copyOf(key.values());
        for (Map.Entry<String, Map<Short, String[]>> entry : indexes.entrySet()) {
            String index = entry.getKey();
            Map<Short, String[]> parts = entry.getValue();
            short expectedOrdinal = 1;
            for (short ord : parts.keySet()) {
                if (ord != expectedOrdinal++) {
                    throw new IllegalArgumentException("Non-contiguous index column ordinal position in database metadata.");
                }
            }
            List<String> names = parts.values().stream().map(part -> part[0]).toList();
            boolean isUnique = Boolean.TRUE.equals(unique.get(index));
            // The index that stands behind the primary key is made by the key itself.
            boolean behindKey = isUnique && names.equals(keyColumns);
            if (behindKey || names.stream().anyMatch(dropped::contains)) {
                continue;
            }
            List<DdlSyntax.IndexColumn> idxColumns = new ArrayList<>(parts.size());
            for (String[] part : parts.values()) {
                DdlSyntax.SortDirection dir = "D".equals(part[1]) ? DdlSyntax.SortDirection.DESC : DdlSyntax.SortDirection.ASC;
                idxColumns.add(new DdlSyntax.IndexColumn(part[0], dir));
            }
            DdlSyntax.IndexDefinition definition = new DdlSyntax.IndexDefinition(schemaName, stored, index, idxColumns, isUnique);
            statements.add(ddl.createIndex(definition));
        }
        return statements;
    }

    /**
     * What the catalog of a product that restates a column says of it ({@code DdlSyntax.columnRestatementQuery}): the declared type, the character set and collation of a text, the
     * {@code EXTRA} words, the comment as a literal, the condition of a check of the column alone and the spatial reference system.
     */
    record CatalogColumn(String type, @Nullable String characterSet, @Nullable String collation, String extra, @Nullable String comment, @Nullable String check,
            @Nullable Long spatialReference) {
    }

    /**
     * The column as a statement that restates it writes it, so that nothing of it is lost: the type as it is declared, with its character set and collation, the default of
     * {@code column}, the {@code ON UPDATE} clause, and after the nullability the other clauses. A generated column is refused: its expression would be lost.
     */
    static DdlSyntax.Column restated(DdlSyntax.Column column, CatalogColumn catalog) {
        String extra = catalog.extra().toUpperCase(Locale.ROOT);
        if (extra.contains("VIRTUAL GENERATED") || extra.contains("STORED GENERATED")) {
            throw new IllegalArgumentException("A generated column cannot be restated.");
        }
        checkSafeTypeName(catalog.type());
        StringBuilder type = new StringBuilder(catalog.type());
        if (catalog.characterSet() != null) {
            type.append(" CHARACTER SET ").append(catalogName(catalog.characterSet()));
        }
        if (catalog.collation() != null) {
            type.append(" COLLATE ").append(catalogName(catalog.collation()));
        }
        String before = Objects.requireNonNull(column.type(), "type");
        StringBuilder definition = new StringBuilder(type).append(column.definition().substring(before.length()));
        if (extra.contains("ON UPDATE ")) {
            definition.append(onUpdate(catalog.extra()));
        }
        StringBuilder trailing = new StringBuilder();
        if (extra.contains("INVISIBLE")) {
            trailing.append(" INVISIBLE");
        }
        if (catalog.spatialReference() != null) {
            trailing.append(" SRID ").append(catalog.spatialReference().longValue());
        }
        if (catalog.comment() != null) {
            trailing.append(" COMMENT ").append(catalog.comment());
        }
        if (catalog.check() != null) {
            trailing.append(" CHECK (").append(catalog.check()).append(')');
        }
        return new DdlSyntax.Column(column.name(), definition.toString(), type.toString(), trailing.toString());
    }

    private static String catalogName(String name) {
        if (!NAME_OF_THE_CATALOG.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid character set or collation name in database metadata.");
        }
        return name;
    }

    /** The {@code ON UPDATE} clause of a definition, from what the catalog says of the column; refused when it says something else. */
    static @Untainted String onUpdate(String catalog) {
        Matcher clause = ON_UPDATE.matcher(catalog);
        if (!clause.find()) {
            throw new IllegalArgumentException("Unsupported ON UPDATE clause in database metadata.");
        }
        String digits = clause.group(1);
        return digits == null || digits.isEmpty() ? " ON UPDATE CURRENT_TIMESTAMP" : " ON UPDATE CURRENT_TIMESTAMP(" + Integer.parseInt(digits) + ')';
    }

    /**
     * The type of a column of times as the catalog has it, with the digits the column keeps: the type a script would be given for a new column may keep fewer, or be another type.
     * The MariaDB driver gives no decimal digits, but a size that holds them.
     */
    private static String temporalType(ResultSet rows, String name, int size, DatabaseMetaData metadata) throws SQLException {
        checkSafeTypeName(name);
        String type = name.strip();
        if (type.indexOf('(') >= 0) {
            return type;
        }
        int space = type.indexOf(' ');
        String base = space < 0 ? type : type.substring(0, space);
        String rest = space < 0 ? "" : type.substring(space);
        String lower = base.toLowerCase(Locale.ROOT);
        String product = String.valueOf(metadata.getDatabaseProductName());
        // SQL Server's old types take no digits; MySQL's DATETIME does.
        if ("smalldatetime".equals(lower) || "datetime".equals(lower) && "Microsoft SQL Server".equals(product)) {
            return type;
        }
        int digits = rows.getInt("DECIMAL_DIGITS");
        if (rows.wasNull()) {
            // A time is "-838:59:59." and a date with a time "yyyy-mm-dd hh:mm:ss." before the first digit of a second's fraction.
            digits = Math.max(0, size - ("time".equals(lower) ? 11 : 20));
        }
        // Db2's TIME has no fraction and takes no number.
        if (digits == 0 && "time".equals(lower) && product.startsWith("DB2")) {
            return type;
        }
        return base + '(' + digits + ')' + rest;
    }

    private static String typeOf(ResultSet rows, ColumnTypes types, DatabaseMetaData metadata) throws SQLException {
        int type = rows.getInt("DATA_TYPE");
        String name = rows.getString("TYPE_NAME");
        int size = rows.getInt("COLUMN_SIZE");
        return switch (type) {
            case Types.VARCHAR -> size <= 0 || size >= Integer.MAX_VALUE / 2 ? types.clobType() : types.varcharType(size);
            case Types.NVARCHAR -> size <= 0 || size >= Integer.MAX_VALUE / 2 ? types.clobType() : types.nvarcharType(size);
            case Types.CLOB, Types.NCLOB, Types.LONGVARCHAR, Types.LONGNVARCHAR -> types.clobType();
            case Types.CHAR -> size > 0 ? types.charType(size) : "CHAR";
            case Types.NCHAR -> size > 0 ? "NCHAR(" + size + ')' : "NCHAR";
            case Types.BINARY -> binaryType(name, size);
            case Types.VARBINARY -> varbinaryType(name, size, types);
            case Types.BLOB, Types.LONGVARBINARY -> types.blobType();
            case Types.DECIMAL, Types.NUMERIC -> {
                int digits = rows.getInt("DECIMAL_DIGITS");
                if (name != null) {
                    checkSafeTypeName(name);
                    String[] split = extractBaseAndModifier(name.strip().replaceAll("\\s+", " "));
                    yield split[1].isEmpty()
                            ? split[0] + '(' + size + ", " + digits + ')'
                            : split[0] + '(' + size + ", " + digits + ") " + split[1];
                }
                yield "DECIMAL(" + size + ", " + digits + ')';
            }
            case Types.DATE -> types.dateType();
            case Types.TIMESTAMP -> name == null ? types.timestampType() : temporalType(rows, name, size, metadata);
            case Types.TIME, Types.TIME_WITH_TIMEZONE, Types.TIMESTAMP_WITH_TIMEZONE, SQL_SERVER_DATETIMEOFFSET -> temporalType(rows, name, size, metadata);
            case Types.BOOLEAN -> types.booleanType();
            default -> {
                checkSafeTypeName(name);
                yield name;
            }
        };
    }

    private static boolean isAsciiHexDigit(char c) {
        return (c >= '0' && c <= '9') || (c >= 'A' && c <= 'F') || (c >= 'a' && c <= 'f');
    }

    private static @Nullable String resolveBinaryTypePrefix(@Nullable String name, int size) {
        if ("bytea".equalsIgnoreCase(name)) {
            checkSafeTypeName(name);
            return name;
        }
        if (name != null && name.contains("()") && size > 0) {
            checkSafeTypeName(name);
            return name.replace("()", "(" + size + ')');
        }
        return null;
    }

    private static String binaryType(@Nullable String name, int size) {
        String prefix = resolveBinaryTypePrefix(name, size);
        if (prefix != null) {
            return prefix;
        }
        if (size > 0 && size < Integer.MAX_VALUE / 2) {
            return "BINARY(" + size + ')';
        }
        if (name != null) {
            checkSafeTypeName(name);
            return name;
        }
        return "BINARY";
    }

    private static String varbinaryType(@Nullable String name, int size, ColumnTypes types) {
        String prefix = resolveBinaryTypePrefix(name, size);
        if (prefix != null) {
            return prefix;
        }
        if (size <= 0 || size >= Integer.MAX_VALUE / 2) {
            return types.blobType();
        }
        return types.varbinaryType(size);
    }
}
