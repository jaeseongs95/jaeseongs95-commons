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

import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.syntax.ColumnTypes;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

/**
 * A schema as the driver's {@link DatabaseMetaData} answers for it, whatever the product: a product whose schema is its database (MariaDB, MySQL) has it as a catalog, and an unquoted name
 * is compared in the case the product stores it in.
 */
public final class SchemaMetadata {
    private final DatabaseMetaData metadata;
    private final String catalog;
    /** Null when the product's schema is a catalog. */
    private final @Nullable String schema;

    /** @param name the schema as the scripts write it, without quotes */
    public SchemaMetadata(Connection connection, String name) throws SQLException {
        metadata = connection.getMetaData();
        boolean schemas = metadata.supportsSchemasInTableDefinitions();
        catalog = schemas ? connection.getCatalog() : stored(name);
        schema = schemas ? stored(name) : null;
    }

    public boolean exists() throws SQLException {
        try (ResultSet rows = schema == null ? metadata.getCatalogs() : metadata.getSchemas(catalog, pattern(schema))) {
            return namesOf(rows, schema == null ? "TABLE_CAT" : "TABLE_SCHEM").contains(schema == null ? catalog : schema);
        }
    }

    /** The two names a driver gives an ordinary table, the JDBC documentation's and the SQL standard's. */
    private static String[] tableTypes() {
        return new String[] {"TABLE", "BASE TABLE"};
    }

    public boolean hasTable(String name) throws SQLException {
        String stored = stored(name);
        try (ResultSet rows = metadata.getTables(catalog, schemaPattern(), pattern(stored), tableTypes())) {
            return namesOf(rows, "TABLE_NAME").contains(stored);
        }
    }

    /** The names of the schema's tables as the product stores them. */
    public List<String> tables() throws SQLException {
        try (ResultSet rows = metadata.getTables(catalog, schemaPattern(), "%", tableTypes())) {
            return namesOf(rows, "TABLE_NAME");
        }
    }

    /** The names of the foreign keys of a table that {@link #tables} gave, each once: a key of several columns has a row for each. */
    public List<String> foreignKeysOf(String table) throws SQLException {
        try (ResultSet rows = metadata.getImportedKeys(catalog, schema, table)) {
            return namesOf(rows, "FK_NAME").stream().distinct().toList();
        }
    }

    /** The columns of each foreign key of a table that {@link #tables} gave, in the key's order. */
    public Map<String, List<String>> foreignKeyColumnsOf(String table) throws SQLException {
        Map<String, Map<Short, String>> keys = new LinkedHashMap<>();
        try (ResultSet rows = metadata.getImportedKeys(catalog, schema, table)) {
            while (rows.next()) {
                keys.computeIfAbsent(rows.getString("FK_NAME"), _ -> new TreeMap<>()).put(rows.getShort("KEY_SEQ"), rows.getString("FKCOLUMN_NAME"));
            }
        }
        Map<String, List<String>> columns = new LinkedHashMap<>();
        keys.forEach((key, parts) -> columns.put(key, List.copyOf(parts.values())));
        return columns;
    }

    /** The indexes of a table that {@link #tables} gave that hold no unique rule, each with its columns in order. */
    public Map<String, List<String>> plainIndexesOf(String table) throws SQLException {
        Map<String, Map<Short, String>> indexes = new LinkedHashMap<>();
        try (ResultSet rows = metadata.getIndexInfo(catalog, schema, table, false, true)) {
            while (rows.next()) {
                String index = rows.getString("INDEX_NAME");
                if (index != null && rows.getShort("TYPE") != DatabaseMetaData.tableIndexStatistic && rows.getBoolean("NON_UNIQUE")) {
                    indexes.computeIfAbsent(index, _ -> new TreeMap<>()).put(rows.getShort("ORDINAL_POSITION"), rows.getString("COLUMN_NAME"));
                }
            }
        }
        Map<String, List<String>> columns = new LinkedHashMap<>();
        indexes.forEach((index, parts) -> columns.put(index, List.copyOf(parts.values())));
        return columns;
    }

    /**
     * The columns of a table in their order, each with its definition as the product's column types spell it: type, default or identity, nullability. {@code defaults}, when the
     * product's driver does not answer them as JDBC says ({@link DdlSyntax#columnDefaultsQuery}), holds the default of each column that has one, by its stored name.
     */
    List<DdlSyntax.Column> columnsOf(String table, ColumnTypes types, @Nullable Map<String, String> defaults) throws SQLException {
        String stored = stored(table);
        List<DdlSyntax.Column> columns = new ArrayList<>();
        try (ResultSet rows = metadata.getColumns(catalog, schemaPattern(), pattern(stored), "%")) {
            while (rows.next()) {
                if (!stored.equals(rows.getString("TABLE_NAME"))) {
                    continue;
                }
                // The columns of the answer are read in their order: a driver may give the default as a stream that is gone once a later column was read.
                String name = rows.getString("COLUMN_NAME");
                String type = typeOf(rows, types);
                StringBuilder definition = new StringBuilder(type);
                boolean noNulls = rows.getInt("NULLABLE") == DatabaseMetaData.columnNoNulls;
                String catalogDefault = rows.getString("COLUMN_DEF");
                String defaultValue = defaults != null ? defaults.get(name) : catalogDefault;
                if (generates(rows)) {
                    definition.append(' ').append(types.identityClause());
                } else if (hasDefault(defaultValue)) {
                    definition.append(" DEFAULT ").append(defaultValue.strip());
                }
                if (noNulls) {
                    definition.append(" NOT NULL");
                }
                columns.add(new DdlSyntax.Column(name, definition.toString(), type));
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

    /** The identity columns of a table. */
    List<String> identityColumnsOf(String table) throws SQLException {
        String stored = stored(table);
        List<String> identities = new ArrayList<>();
        try (ResultSet rows = metadata.getColumns(catalog, schemaPattern(), pattern(stored), "%")) {
            while (rows.next()) {
                if (stored.equals(rows.getString("TABLE_NAME")) && generates(rows)) {
                    identities.add(rows.getString("COLUMN_NAME"));
                }
            }
        }
        return identities;
    }

    /**
     * The statements that make the primary key and the indexes of a table again, for a table of the name {@code qualified}; a key or an index that holds one of the {@code dropped}
     * columns is left out, as the column goes.
     */
    List<String> indexStatements(String table, String qualified, List<String> dropped) throws SQLException {
        String stored = stored(table);
        List<String> statements = new ArrayList<>();
        Map<Short, String> key = new TreeMap<>();
        String keyName = null;
        try (ResultSet rows = metadata.getPrimaryKeys(catalog, schema, stored)) {
            while (rows.next()) {
                key.put(rows.getShort("KEY_SEQ"), rows.getString("COLUMN_NAME"));
                keyName = rows.getString("PK_NAME");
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
                if (index == null || rows.getShort("TYPE") == DatabaseMetaData.tableIndexStatistic) {
                    continue;
                }
                indexes.computeIfAbsent(index, _ -> new TreeMap<>())
                        .put(rows.getShort("ORDINAL_POSITION"), new String[] {rows.getString("COLUMN_NAME"), rows.getString("ASC_OR_DESC")});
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
            case Types.VARCHAR, Types.NVARCHAR -> types.textType(size);
            case Types.CLOB, Types.NCLOB, Types.LONGVARCHAR, Types.LONGNVARCHAR -> types.longTextType();
            case Types.CHAR -> "CHAR(" + size + ")";
            case Types.DECIMAL, Types.NUMERIC -> name + "(" + size + ", " + rows.getInt("DECIMAL_DIGITS") + ")";
            case Types.TIMESTAMP -> types.timestampType();
            case Types.BOOLEAN -> types.booleanType();
            default -> name;
        };
    }

    private static List<String> namesOf(ResultSet rows, String column) throws SQLException {
        List<String> names = new ArrayList<>();
        while (rows.next()) {
            names.add(rows.getString(column));
        }
        return names;
    }

    /** An unquoted name as the product stores it. */
    String stored(String name) throws SQLException {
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

    /** {@code name} as a search pattern of {@code metadata} that finds this name alone. */
    public static String pattern(DatabaseMetaData metadata, String name) throws SQLException {
        String escape = metadata.getSearchStringEscape();
        return name.replace(escape, escape + escape).replace("_", escape + "_").replace("%", escape + "%");
    }
}
