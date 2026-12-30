// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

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
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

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

    private static final Pattern IDENTIFIER = Pattern.compile("^[A-Za-z_][A-Za-z0-9_$]*$");
    private static final Pattern SAFE_TYPE_NAME = Pattern.compile("^[A-Za-z][A-Za-z0-9_ ]*(?:\\([A-Za-z0-9_, ]*\\)[A-Za-z0-9_ ]*)?$");

    private final DatabaseMetaData metadata;
    private final @Nullable String catalog;
    /** Null when the product's schema is a catalog. */
    private final @Nullable String schema;
    /** The validated schema (or catalog, for catalog-based products) identifier in the product's stored case. */
    private final String resolvedName;

    /**
     * Inspects metadata for the named schema.
     *
     * @param connection the open JDBC connection
     * @param name the schema as the scripts write it, without quotes
     * @throws SQLException if reading JDBC metadata fails
     * @throws IllegalArgumentException if {@code name} is not a valid unquoted SQL identifier
     */
    public SchemaMetadata(Connection connection, String name) throws SQLException {
        checkIdentifier(name, "schema");
        metadata = connection.getMetaData();
        boolean schemas = metadata.supportsSchemasInTableDefinitions();
        String storedName = storedName(name);
        catalog = schemas ? connection.getCatalog() : storedName;
        schema = schemas ? storedName : null;
        resolvedName = storedName;
    }

    /** Resolves metadata for the connection's current schema (or current catalog where schemas are catalogs). */
    static SchemaMetadata forCurrentSchema(Connection connection) throws SQLException {
        DatabaseMetaData meta = connection.getMetaData();
        String current = meta.supportsSchemasInTableDefinitions() ? connection.getSchema() : connection.getCatalog();
        if (current == null || current.isBlank()) {
            current = meta.getUserName();
        }
        if (current == null || current.isBlank()) {
            throw new SQLException("The connection has no current schema.");
        }
        checkIdentifier(current, "schema");
        return new SchemaMetadata(connection, current);
    }

    /** The resolved schema name in the product's stored identifier case. */
    String resolvedSchema() {
        return resolvedName;
    }

    private static void checkIdentifier(@Nullable String value, String kind) {
        if (value == null || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid SQL " + kind + " identifier: " + value);
        }
    }

    private static void checkSafeTypeName(@Nullable String value) {
        if (value == null || !SAFE_TYPE_NAME.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid SQL type name in database metadata: " + value);
        }
    }

    private static void checkSafeDefaultExpression(String expression) {
        boolean inLiteral = false;
        for (int i = 0; i < expression.length(); i++) {
            char c = expression.charAt(i);
            if (Character.isISOControl(c)) {
                throw new IllegalArgumentException("Invalid control character in column default expression.");
            }
            if (inLiteral) {
                if (c == '\\' && i + 1 < expression.length()) {
                    i++;
                } else if (c == '\'') {
                    if (i + 1 < expression.length() && expression.charAt(i + 1) == '\'') {
                        i++;
                    } else {
                        inLiteral = false;
                    }
                }
            } else if (c == '\'') {
                inLiteral = true;
            } else if (c == ';'
                    || (c == '-' && i + 1 < expression.length() && expression.charAt(i + 1) == '-')
                    || (c == '/' && i + 1 < expression.length() && expression.charAt(i + 1) == '*')
                    || (c == '*' && i + 1 < expression.length() && expression.charAt(i + 1) == '/')) {
                throw new IllegalArgumentException("Unsafe SQL token in column default expression: " + expression);
            }
        }
        if (inLiteral) {
            throw new IllegalArgumentException("Unterminated string literal in column default expression: " + expression);
        }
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
        String stored = storedName(name);
        try (ResultSet rows = metadata.getTables(catalog, schemaPattern(), pattern(stored), tableTypes())) {
            return namesOf(rows, "TABLE_NAME").contains(stored);
        }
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
        String stored = storedName(table);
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
                    String trimmed = defaultValue.strip();
                    checkSafeDefaultExpression(trimmed);
                    definition.append(" DEFAULT ").append(trimmed);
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
     * The statements that make the primary key and the indexes of a table again, for a table of the name {@code qualified}; a key or an index that holds one of the {@code dropped}
     * columns is left out, as the column goes.
     */
    List<@Untainted String> indexStatements(String table, @Untainted String qualified, List<@Untainted String> dropped) throws SQLException {
        String stored = storedName(table);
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
                key.put(rows.getShort("KEY_SEQ"), columnName);
                String pkName = rows.getString("PK_NAME");
                if (pkName != null) {
                    checkIdentifier(pkName, "primary key");
                }
                keyName = pkName;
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
                String index = rows.getString("INDEX_NAME");
                String columnName = rows.getString("COLUMN_NAME");
                if (index == null || columnName == null || rows.getShort("TYPE") == DatabaseMetaData.tableIndexStatistic) {
                    continue;
                }
                checkIdentifier(index, "index");
                checkIdentifier(columnName, "column");
                String direction = "D".equals(rows.getString("ASC_OR_DESC")) ? "D" : "A";
                indexes.computeIfAbsent(index, _ -> new TreeMap<>())
                        .put(rows.getShort("ORDINAL_POSITION"), new String[] {columnName, direction});
                unique.put(index, !rows.getBoolean("NON_UNIQUE"));
            }
        }
        String schemaPrefix = qualified.substring(0, qualified.indexOf('.') + 1);
        indexes.forEach((index, parts) -> {
            List<String> names = parts.values().stream().map(part -> part[0]).toList();
            // The index that stands behind the primary key is made by the key itself.
            boolean behindKey = unique.get(index) && names.equals(List.copyOf(key.values()));
            if (behindKey || names.stream().anyMatch(dropped::contains)) {
                return;
            }
            String listed = String.join(", ", parts.values().stream().map(part -> "D".equals(part[1]) ? part[0] + " DESC" : part[0]).toList());
            statements.add("CREATE " + (unique.get(index) ? "UNIQUE " : "") + "INDEX " + schemaPrefix + index + " ON " + qualified + " (" + listed + ")");
        });
        return statements;
    }

    private static String typeOf(ResultSet rows, ColumnTypes types) throws SQLException {
        int type = rows.getInt("DATA_TYPE");
        String name = rows.getString("TYPE_NAME");
        int size = rows.getInt("COLUMN_SIZE");
        return switch (type) {
            case Types.VARCHAR -> size <= 0 || size >= Integer.MAX_VALUE / 2 ? types.longTextType() : types.textType(size);
            case Types.NVARCHAR -> size <= 0 || size >= Integer.MAX_VALUE / 2 ? types.longTextType() : types.personTextType(size);
            case Types.CLOB, Types.NCLOB, Types.LONGVARCHAR, Types.LONGNVARCHAR -> types.longTextType();
            case Types.CHAR -> size > 0 ? "CHAR(" + size + ')' : "CHAR";
            case Types.NCHAR -> size > 0 ? "NCHAR(" + size + ')' : "NCHAR";
            case Types.BINARY -> binaryType(name, size, "BINARY", false);
            case Types.VARBINARY -> binaryType(name, size, "VARBINARY", true);
            case Types.DECIMAL, Types.NUMERIC -> {
                if (name != null) {
                    checkSafeTypeName(name);
                    yield name + '(' + size + ", " + rows.getInt("DECIMAL_DIGITS") + ')';
                }
                yield "DECIMAL(" + size + ", " + rows.getInt("DECIMAL_DIGITS") + ')';
            }
            case Types.TIMESTAMP -> types.timestampType();
            case Types.BOOLEAN -> types.booleanType();
            default -> {
                checkSafeTypeName(name);
                yield name;
            }
        };
    }

    private static String binaryType(@Nullable String name, int size, String fallback, boolean allowMax) {
        if ("bytea".equalsIgnoreCase(name)) {
            checkSafeTypeName(name);
            return name;
        }
        if (name != null && name.contains("()") && size > 0) {
            checkSafeTypeName(name);
            return name.replace("()", "(" + size + ')');
        }
        if (allowMax && (size <= 0 || size >= Integer.MAX_VALUE / 2)) {
            return "VARBINARY(MAX)";
        }
        if (size > 0 && size < Integer.MAX_VALUE / 2) {
            if ("RAW".equalsIgnoreCase(name)) {
                checkSafeTypeName(name);
                return name + '(' + size + ')';
            }
            return fallback + '(' + size + ')';
        }
        if (name != null) {
            checkSafeTypeName(name);
            return name;
        }
        return fallback;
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

    /** An unquoted name as the product stores it. */
    @Untainted String stored(@Untainted String name) throws SQLException {
        if (metadata.storesUpperCaseIdentifiers()) {
            return name.toUpperCase(Locale.ROOT);
        }
        return metadata.storesLowerCaseIdentifiers() ? name.toLowerCase(Locale.ROOT) : name;
    }

    String storedName(String name) throws SQLException {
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
