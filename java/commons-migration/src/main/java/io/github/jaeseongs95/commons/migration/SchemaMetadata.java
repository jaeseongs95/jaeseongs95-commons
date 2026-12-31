// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.io.Serial;
import java.sql.Connection;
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
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

/**
 * A schema as the driver's {@link DatabaseMetaData} answers for it, whatever the product: a product whose schema is its database (MariaDB, MySQL) has it as a catalog, and an unquoted name
 * is compared in the case the product stores it in.
 */
public final class SchemaMetadata {
    /** One catalog column together with whether it is an identity/auto-increment column. */
    record TableColumn(DdlSyntax.Column column, boolean identity) {
    }

    private static final Pattern IDENTIFIER = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");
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
            "OID", "REGCLASS", "REGTYPE", "TSVECTOR", "TSQUERY", "GEOMETRY", "GEOGRAPHY", "HSTORE");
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
    private static final Pattern TYPED_TEMPORAL_PREFIX = Pattern.compile("(?i)^(DATE|TIME|TIMESTAMP)\\s+(?=')");
    private static final Pattern POSTGRES_NEXTVAL = Pattern.compile("(?i)^nextval\\('[A-Za-z0-9_.$\"]+'(?:::(?:regclass|text))?\\)$");

    private final DatabaseMetaData metadata;
    private final @Nullable String catalog;
    /** Null when the product's schema is a catalog. */
    private final @Nullable String schema;
    /** The validated schema (or catalog, for catalog-based products) identifier in the product's stored case. */
    private final @Untainted String resolvedName;
    /** Whether the connected product treats backslash as an escape inside single-quoted default literals (MySQL and MariaDB only). */
    private final boolean backslashEscapes;
    /** Whether metadata LIKE patterns must leave backslash unescaped because the session disabled backslash escapes while the driver still reports "\". */
    private final boolean literalBackslashInPatterns;

    /**
     * Inspects metadata for the named schema.
     *
     * @param connection the open JDBC connection
     * @param name the schema as the scripts write it, without quotes
     * @throws SQLException if reading JDBC metadata fails
     * @throws IllegalArgumentException if {@code name} is not a valid unquoted SQL identifier
     */
    public SchemaMetadata(Connection connection, String name) throws SQLException {
        @Untainted String safeName = requireIdentifier(name, "schema");
        metadata = connection.getMetaData();
        boolean schemas = metadata.supportsSchemasInTableDefinitions();
        @Untainted String storedName = storedUntainted(safeName);
        catalog = schemas ? connection.getCatalog() : storedName;
        schema = schemas ? storedName : null;
        resolvedName = storedName;
        Optional<@Untainted String> query = defaultBackslashEscapesQuery(metadata.getDatabaseProductName());
        boolean dialectDefault = query.isPresent();
        backslashEscapes = dialectDefault && usesBackslashEscapesSession(connection, query.get());
        literalBackslashInPatterns = dialectDefault && !backslashEscapes && "\\".equals(metadata.getSearchStringEscape());
    }

    /**
     * Inspects metadata for the named schema using the product's {@link DdlSyntax}.
     *
     * @param connection the open JDBC connection
     * @param name the schema as the scripts write it, without quotes
     * @param ddl the database product's DDL syntax controlling literal escaping rules
     * @throws SQLException if reading JDBC metadata fails
     * @throws IllegalArgumentException if {@code name} is not a valid unquoted SQL identifier
     * @throws NullPointerException if {@code ddl} is {@code null}
     */
    public SchemaMetadata(Connection connection, String name, DdlSyntax ddl) throws SQLException {
        Objects.requireNonNull(ddl, "ddl");
        @Untainted String safeName = requireIdentifier(name, "schema");
        metadata = connection.getMetaData();
        boolean schemas = metadata.supportsSchemasInTableDefinitions();
        @Untainted String storedName = storedUntainted(safeName);
        catalog = schemas ? connection.getCatalog() : storedName;
        schema = schemas ? storedName : null;
        resolvedName = storedName;
        boolean dialectDefault = ddl.escapesBackslashInStringLiterals();
        backslashEscapes = dialectDefault && usesBackslashEscapesSession(connection, ddl);
        literalBackslashInPatterns = dialectDefault && !backslashEscapes && "\\".equals(metadata.getSearchStringEscape());
    }

    private static boolean usesBackslashEscapesSession(Connection connection, DdlSyntax ddl) throws SQLException {
        try {
            return ddl.sessionBackslashEscapesQuery()
                    .map(query -> {
                        try {
                            return usesBackslashEscapesSession(connection, query);
                        } catch (SQLException ex) {
                            throw new UncheckedSqlException(ex);
                        }
                    })
                    .orElse(true);
        } catch (UncheckedSqlException ex) {
            throw ex.sqlException;
        }
    }

    private static final class UncheckedSqlException extends RuntimeException {
        @Serial
        private static final long serialVersionUID = 1L;
        final SQLException sqlException;

        UncheckedSqlException(SQLException sqlException) {
            super(sqlException);
            this.sqlException = sqlException;
        }
    }

    private static boolean usesBackslashEscapesSession(Connection connection, @Untainted String query) throws SQLException {
        try (java.sql.Statement statement = connection.createStatement()) {
            if (statement != null) {
                try (ResultSet rows = statement.executeQuery(query)) {
                    if (rows != null && rows.next()) {
                        int flag = rows.getInt(1);
                        if (rows.wasNull()) {
                            throw new SQLException("Session backslash-escape query returned NULL.");
                        }
                        if (flag == 1) {
                            return true;
                        }
                        if (flag == 0) {
                            return false;
                        }
                        throw new SQLException("Session backslash-escape query returned unexpected value: " + flag);
                    }
                }
            }
        }
        return true;
    }

    private static Optional<@Untainted String> defaultBackslashEscapesQuery(@Nullable String productName) {
        if (productName == null) {
            return Optional.empty();
        }
        try {
            DdlSyntax ddl = DatabaseProduct.ofProductName(productName).ddl();
            return ddl.escapesBackslashInStringLiterals() ? ddl.sessionBackslashEscapesQuery() : Optional.empty();
        } catch (DatabaseException | IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    /**
     * Resolves metadata for the connection's current schema (or current catalog where schemas are catalogs).
     *
     * @param connection the open JDBC connection
     * @return metadata handle bound to the connection's current schema or catalog
     * @throws SQLException if reading JDBC metadata fails or the connection has no current schema
     * @throws IllegalArgumentException if the reported current schema is not a valid unquoted SQL identifier
     * @throws NullPointerException if {@code connection} is {@code null}
     */
    public static SchemaMetadata forCurrentSchema(Connection connection) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        return new SchemaMetadata(connection, currentSchemaName(connection));
    }

    /**
     * Resolves metadata for the connection's current schema (or current catalog where schemas are catalogs) using the product's {@link DdlSyntax}.
     *
     * @param connection the open JDBC connection
     * @param ddl the database product's DDL syntax controlling literal escaping rules
     * @return metadata handle bound to the connection's current schema or catalog
     * @throws SQLException if reading JDBC metadata fails or the connection has no current schema
     * @throws IllegalArgumentException if the reported current schema is not a valid unquoted SQL identifier
     * @throws NullPointerException if {@code connection} or {@code ddl} is {@code null}
     */
    public static SchemaMetadata forCurrentSchema(Connection connection, DdlSyntax ddl) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(ddl, "ddl");
        return new SchemaMetadata(connection, currentSchemaName(connection), ddl);
    }

    private static String currentSchemaName(Connection connection) throws SQLException {
        DatabaseMetaData meta = connection.getMetaData();
        String current = meta.supportsSchemasInTableDefinitions() ? connection.getSchema() : connection.getCatalog();
        if (current == null || current.isBlank()) {
            current = meta.getUserName();
        }
        if (current == null || current.isBlank()) {
            throw new SQLException("The connection has no current schema.");
        }
        checkIdentifier(current, "schema");
        return current;
    }

    /** The resolved schema name in the product's stored identifier case. */
    @Untainted String resolvedSchema() {
        return resolvedName;
    }

    private static void checkIdentifier(@Nullable String value, String kind) {
        if (value == null || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid SQL " + kind + " identifier: " + value);
        }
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
     * Whether this schema exists in the database.
     *
     * @return {@code true} if the schema (or catalog, for catalog-based products) exists
     * @throws SQLException if reading JDBC metadata fails
     */
    public boolean exists() throws SQLException {
        try (ResultSet rows = schema == null ? metadata.getCatalogs() : metadata.getSchemas(catalog, pattern(schema))) {
            String target = schema == null ? catalog : schema;
            return target != null && namesOf(rows, schema == null ? "TABLE_CAT" : "TABLE_SCHEM").contains(target);
        }
    }

    /** The two names a driver gives an ordinary table, the JDBC documentation's and the SQL standard's. */
    private static String[] tableTypes() {
        return new String[] {"TABLE", "BASE TABLE"};
    }

    /**
     * Whether a table of the given unquoted name exists in this schema.
     *
     * @param name the unquoted table name
     * @return {@code true} if the table exists in this schema
     * @throws SQLException if reading JDBC metadata fails
     */
    public boolean hasTable(String name) throws SQLException {
        String stored = stored(name);
        try (ResultSet rows = metadata.getTables(catalog, schemaPattern(), pattern(stored), tableTypes())) {
            return namesOf(rows, "TABLE_NAME").contains(stored);
        }
    }

    /**
     * Whether an index of the given unquoted name exists on the specified table in this schema.
     *
     * @param table the unquoted table name
     * @param index the unquoted index name
     * @return {@code true} if the named index exists on {@code table} in this schema
     * @throws SQLException if reading JDBC metadata fails
     * @throws IllegalArgumentException if {@code table} or {@code index} is not a valid unquoted SQL identifier
     */
    public boolean hasIndex(String table, String index) throws SQLException {
        checkIdentifier(table, "table");
        checkIdentifier(index, "index");
        String storedTable = stored(table);
        String storedIndex = stored(index);
        try (ResultSet rows = metadata.getIndexInfo(catalog, schema, storedTable, false, true)) {
            while (rows.next()) {
                String indexName = rows.getString("INDEX_NAME");
                if (rows.getShort("TYPE") != DatabaseMetaData.tableIndexStatistic
                        && indexName != null
                        && storedIndex.equals(stored(indexName))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The names of the schema's tables as the product stores them.
     *
     * @return table names in catalog order
     * @throws SQLException if reading JDBC metadata fails
     */
    public List<String> tables() throws SQLException {
        try (ResultSet rows = metadata.getTables(catalog, schemaPattern(), "%", tableTypes())) {
            return namesOf(rows, "TABLE_NAME");
        }
    }

    /**
     * The names of the foreign keys of a table that {@link #tables} gave, each once: a key of several columns has a row for each.
     *
     * @param table the stored table name
     * @return distinct foreign key names
     * @throws SQLException if reading JDBC metadata fails
     */
    public List<String> foreignKeysOf(String table) throws SQLException {
        try (ResultSet rows = metadata.getImportedKeys(catalog, schema, table)) {
            return namesOf(rows, "FK_NAME").stream().distinct().toList();
        }
    }

    /**
     * The columns of each foreign key of a table that {@link #tables} gave, in the key's order.
     *
     * @param table the stored table name
     * @return map of foreign key name to ordered column names
     * @throws SQLException if reading JDBC metadata fails
     */
    public Map<String, List<String>> foreignKeyColumnsOf(String table) throws SQLException {
        Map<String, Map<Short, String>> keys = new LinkedHashMap<>();
        try (ResultSet rows = metadata.getImportedKeys(catalog, schema, table)) {
            while (rows.next()) {
                String fkName = rows.getString("FK_NAME");
                String columnName = rows.getString("FKCOLUMN_NAME");
                if (fkName == null || columnName == null) {
                    continue;
                }
                keys.computeIfAbsent(fkName, _ -> new TreeMap<>()).put(rows.getShort("KEY_SEQ"), columnName);
            }
        }
        Map<String, List<String>> columns = new LinkedHashMap<>();
        keys.forEach((key, parts) -> columns.put(key, List.copyOf(parts.values())));
        return columns;
    }

    /**
     * The indexes of a table that {@link #tables} gave that hold no unique rule, each with its columns in order.
     *
     * @param table the stored table name
     * @return map of non-unique index name to ordered column names
     * @throws SQLException if reading JDBC metadata fails
     */
    public Map<String, List<String>> plainIndexesOf(String table) throws SQLException {
        Map<String, Map<Short, String>> indexes = new LinkedHashMap<>();
        try (ResultSet rows = metadata.getIndexInfo(catalog, schema, table, false, true)) {
            while (rows.next()) {
                String index = rows.getString("INDEX_NAME");
                String columnName = rows.getString("COLUMN_NAME");
                if (index != null && columnName != null && rows.getShort("TYPE") != DatabaseMetaData.tableIndexStatistic && rows.getBoolean("NON_UNIQUE")) {
                    indexes.computeIfAbsent(index, _ -> new TreeMap<>()).put(rows.getShort("ORDINAL_POSITION"), columnName);
                }
            }
        }
        Map<String, List<String>> columns = new LinkedHashMap<>();
        indexes.forEach((index, parts) -> columns.put(index, List.copyOf(parts.values())));
        return columns;
    }

    /**
     * Single-pass inspection of a table's columns together with whether each column is an identity column.
     */
    List<TableColumn> tableColumnsOf(String table, ColumnTypes types, @Nullable Map<String, String> defaults) throws SQLException {
        String stored = stored(table);
        List<TableColumn> columns = new ArrayList<>();
        try (ResultSet rows = metadata.getColumns(catalog, schemaPattern(), pattern(stored), "%")) {
            while (rows.next()) {
                if (!stored.equals(rows.getString("TABLE_NAME"))) {
                    continue;
                }
                // The columns of the answer are read in their order: a driver may give the default as a stream that is gone once a later column was read.
                String name = rows.getString("COLUMN_NAME");
                if (name == null) {
                    continue;
                }
                checkIdentifier(name, "column");
                String type = typeOf(rows, types);
                StringBuilder definition = new StringBuilder(type);
                boolean noNulls = rows.getInt("NULLABLE") == DatabaseMetaData.columnNoNulls;
                String catalogDefault = rows.getString("COLUMN_DEF");
                String defaultValue = defaults != null ? defaults.get(name) : catalogDefault;
                boolean identity = generates(rows);
                if (identity) {
                    definition.append(' ').append(types.identityClause());
                } else if (hasDefault(defaultValue)) {
                    String normalized = normalizeSafeDefaultExpression(defaultValue.strip(), backslashEscapes);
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
    List<@Untainted String> indexStatements(String table, @Nullable @Untainted String schemaName, DdlSyntax ddl, List<@Untainted String> dropped) throws SQLException {
        Objects.requireNonNull(ddl, "ddl");
        Objects.requireNonNull(dropped, "dropped");
        @Untainted String safeTable = requireIdentifier(table, "table");
        if (schemaName != null) {
            checkIdentifier(schemaName, "schema");
        }
        @Untainted String stored = storedUntainted(safeTable);
        @Untainted String qualified = schemaName != null ? schemaName + "." + stored : stored;
        List<@Untainted String> statements = new ArrayList<>();
        Map<Short, String> key = new TreeMap<>();
        String keyName = null;
        try (ResultSet rows = metadata.getPrimaryKeys(catalog, schema, stored)) {
            while (rows.next()) {
                String columnName = rows.getString("COLUMN_NAME");
                if (columnName == null) {
                    continue;
                }
                checkIdentifier(columnName, "column");
                short keySeq = rows.getShort("KEY_SEQ");
                if (keySeq <= 0 || key.containsKey(keySeq)) {
                    throw new IllegalArgumentException("Invalid primary key column sequence in database metadata.");
                }
                key.put(keySeq, columnName);
                String pkName = rows.getString("PK_NAME");
                if (pkName != null) {
                    checkIdentifier(pkName, "primary key");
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
        try (ResultSet rows = metadata.getIndexInfo(catalog, schema, stored, false, true)) {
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
                checkIdentifier(index, "index");
                checkIdentifier(columnName, "column");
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

    private static String typeOf(ResultSet rows, ColumnTypes types) throws SQLException {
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
            case Types.TIMESTAMP -> types.timestampType();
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

    private static List<String> namesOf(ResultSet rows, String column) throws SQLException {
        List<String> names = new ArrayList<>();
        while (rows.next()) {
            String value = rows.getString(column);
            if (value != null) {
                names.add(value);
            }
        }
        return names;
    }

    private static final String SAFE_IDENT_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_";

    private static @Untainted String requireIdentifier(String value, String kind) {
        checkIdentifier(value, kind);
        StringBuilder copy = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            int idx = SAFE_IDENT_CHARS.indexOf(value.charAt(i));
            if (idx < 0) {
                throw new IllegalArgumentException("Invalid " + kind + " identifier.");
            }
            copy.append(SAFE_IDENT_CHARS.charAt(idx));
        }
        return copy.toString();
    }

    /** An unquoted name as the product stores it. */
    String stored(String name) throws SQLException {
        if (metadata.storesUpperCaseIdentifiers()) {
            return name.toUpperCase(Locale.ROOT);
        }
        return metadata.storesLowerCaseIdentifiers() ? name.toLowerCase(Locale.ROOT) : name;
    }

    /** An unquoted validated name as the product stores it, preserving {@link Untainted}. */
    private @Untainted String storedUntainted(@Untainted String name) throws SQLException {
        if (metadata.storesUpperCaseIdentifiers()) {
            return name.toUpperCase(Locale.ROOT);
        }
        return metadata.storesLowerCaseIdentifiers() ? name.toLowerCase(Locale.ROOT) : name;
    }

    private @Nullable String schemaPattern() throws SQLException {
        return schema == null ? null : pattern(schema);
    }

    /** The name as a search pattern that finds this name alone: {@code _} and {@code %} stand for other characters in a pattern. */
    private String pattern(String name) throws SQLException {
        if (literalBackslashInPatterns) {
            return name;
        }
        return pattern(metadata, name);
    }

    /**
     * {@code name} as a search pattern of {@code metadata} that finds this name alone.
     *
     * @param metadata the database metadata providing the escape string
     * @param name the exact identifier name to escape
     * @return the escaped metadata search pattern
     * @throws SQLException if reading the escape string fails
     */
    public static String pattern(DatabaseMetaData metadata, String name) throws SQLException {
        String escape = metadata.getSearchStringEscape();
        return name.replace(escape, escape + escape).replace("_", escape + "_").replace("%", escape + "%");
    }
}
