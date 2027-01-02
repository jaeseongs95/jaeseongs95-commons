// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.io.Serial;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;

/**
 * A schema as the driver's {@link DatabaseMetaData} answers for it, whatever the product: a product whose schema is its database (MariaDB, MySQL) has it as a catalog, and an unquoted name
 * is compared in the case the product stores it in.
 */
public final class SchemaMetadata {
    private static final Pattern IDENTIFIER = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");
    final DatabaseMetaData metadata;
    final @Nullable String catalog;
    /** Null when the product's schema is a catalog. */
    final @Nullable String schema;
    /** The validated schema (or catalog, for catalog-based products) identifier in the product's stored case. */
    private final @Untainted String resolvedName;
    /** Whether the connected product treats backslash as an escape inside single-quoted default literals (MySQL and MariaDB only). */
    final boolean backslashEscapes;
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
        this(connection, (DdlSyntax) null, storedAs(connection.getMetaData(), requireIdentifier(name, "schema")));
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
        this(connection, Objects.requireNonNull(ddl, "ddl"), storedAs(connection.getMetaData(), requireIdentifier(name, "schema")));
    }

    /** Takes the name as the catalog stores it; without a {@code ddl} the product name says how the product reads a string literal. */
    private SchemaMetadata(Connection connection, @Nullable DdlSyntax ddl, @Untainted String storedName) throws SQLException {
        metadata = connection.getMetaData();
        boolean schemas = metadata.supportsSchemasInTableDefinitions();
        catalog = schemas ? connection.getCatalog() : storedName;
        schema = schemas ? storedName : null;
        resolvedName = storedName;
        boolean dialectDefault;
        if (ddl == null) {
            Optional<@Untainted String> query = defaultBackslashEscapesQuery(metadata.getDatabaseProductName());
            dialectDefault = query.isPresent();
            backslashEscapes = dialectDefault && usesBackslashEscapesSession(connection, query.get());
        } else {
            dialectDefault = ddl.escapesBackslashInStringLiterals();
            backslashEscapes = dialectDefault && usesBackslashEscapesSession(connection, ddl);
        }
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
        return new SchemaMetadata(connection, (DdlSyntax) null, currentSchemaName(connection));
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
        return new SchemaMetadata(connection, ddl, currentSchemaName(connection));
    }

    /**
     * The current schema as the catalog stores it. The name the driver gives for a schema is the stored one and is taken as it is: a schema made with a quoted name keeps its
     * letters. A catalog name comes from the connection as it was written, and a user name stands in for a driver that gives neither, so those two are folded.
     */
    private static @Untainted String currentSchemaName(Connection connection) throws SQLException {
        DatabaseMetaData meta = connection.getMetaData();
        boolean schemas = meta.supportsSchemasInTableDefinitions();
        String current = schemas ? connection.getSchema() : connection.getCatalog();
        boolean stored = schemas;
        if (current == null || current.isBlank()) {
            current = meta.getUserName();
            stored = false;
        }
        if (current == null || current.isBlank()) {
            throw new SQLException("The connection has no current schema.");
        }
        @Untainted String name = requireIdentifier(current, "schema");
        return stored ? name : storedAs(meta, name);
    }

    /** The resolved schema name in the product's stored identifier case. */
    @Untainted String resolvedSchema() {
        return resolvedName;
    }

    static void checkIdentifier(@Nullable String value, String kind) {
        if (value == null || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid SQL " + kind + " identifier: " + value);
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

    static @Untainted String requireIdentifier(String value, String kind) {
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
    @Untainted String storedUntainted(@Untainted String name) throws SQLException {
        return storedAs(metadata, name);
    }

    private static @Untainted String storedAs(DatabaseMetaData metadata, @Untainted String name) throws SQLException {
        if (metadata.storesUpperCaseIdentifiers()) {
            return name.toUpperCase(Locale.ROOT);
        }
        return metadata.storesLowerCaseIdentifiers() ? name.toLowerCase(Locale.ROOT) : name;
    }

    @Nullable String schemaPattern() throws SQLException {
        return schema == null ? null : pattern(schema);
    }

    /** The name as a search pattern that finds this name alone: {@code _} and {@code %} stand for other characters in a pattern. */
    String pattern(String name) throws SQLException {
        if (literalBackslashInPatterns) {
            return name;
        }
        return pattern(metadata, name);
    }

    /**
     * {@code name} as a search pattern of {@code metadata} that finds this name alone. The schema and table arguments of the catalog calls are LIKE patterns, in which
     * {@code _} and {@code %} stand for other characters. A driver that reports no escape string gets the name unchanged.
     *
     * @param metadata the database metadata providing the escape string
     * @param name the exact identifier name to escape
     * @return the escaped metadata search pattern
     * @throws SQLException if reading the escape string fails
     */
    public static String pattern(DatabaseMetaData metadata, String name) throws SQLException {
        String escape = metadata.getSearchStringEscape();
        if (escape == null || escape.isEmpty()) {
            return name;
        }
        return name.replace(escape, escape + escape).replace("_", escape + "_").replace("%", escape + "%");
    }
}
