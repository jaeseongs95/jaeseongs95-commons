// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import org.checkerframework.checker.tainting.qual.Untainted;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.ConfiguredDataSources;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.database.syntax.DdlSyntax;
import io.github.jaeseongs95.commons.migration.SchemaMetadata;

/** What empties the configured database where a lease cannot have a copy of its own. Nothing outside the schema of the profile (and the schemas beside it) is touched. */
final class SchemaTables {
    /** The table whose lock an exclusive lease holds on the products that have no lock of a name; it is never emptied. */
    static final String LEASE_TABLE = "test_lease_lock";

    private SchemaTables() {
    }

    /** Whether {@code name} is neither the schema nor one a test makes beside it (the schema's name, {@code _} and a name). */
    static boolean isNotManaged(String schema, String name) {
        return !Pattern.matches(schema + "(_[a-z0-9_]+)?", name);
    }

    static void createSchemaIfMissing(Connection connection, DatabaseProduct product, String schema) throws SQLException {
        DdlSyntax ddl = product.ddl();
        var create = ddl.createSchema(schema);
        if (create.isEmpty()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            boolean found;
            try (ResultSet rows = statement.executeQuery(ddl.schemaExistsQuery(schema))) {
                found = rows.next();
            }
            if (!found) {
                statement.execute(create.orElseThrow());
            }
        }
    }

    /**
     * The URL of the server of a MariaDB or MySQL URL: the database's name taken off, the options after {@code ?} (TLS among them) kept, and a {@code /} in an option's value left
     * alone. {@code jdbc:mariadb://h:3306/db?serverSslCert=/path/ca.pem} becomes {@code jdbc:mariadb://h:3306/?serverSslCert=/path/ca.pem}.
     */
    static String serverUrl(String jdbcUrl) {
        int query = jdbcUrl.indexOf('?');
        String path = query < 0 ? jdbcUrl : jdbcUrl.substring(0, query);
        String parameters = query < 0 ? "" : jdbcUrl.substring(query);
        int afterScheme = path.indexOf("://");
        int slash = afterScheme < 0 ? path.lastIndexOf('/') : path.indexOf('/', afterScheme + 3);
        if (slash < 0) {
            return path + "/" + parameters;
        }
        return path.substring(0, slash + 1) + parameters;
    }

    /**
     * MariaDB and MySQL: a schema is a database, and the settings name one in the URL, so it has to be there before the first connection. The account must be allowed to make it.
     * Nothing on another product. <a href="https://dev.mysql.com/doc/refman/8.4/en/create-database.html">CREATE DATABASE, SCHEMA is its synonym</a>.
     */
    static void createNamedDatabase(ConfiguredDataSources dataSources, DatabaseConnectionConfig config, @Untainted String schema) {
        DatabaseProduct product = DatabaseProduct.ofJdbcUrl(config.jdbcUrl());
        if (product != DatabaseProduct.MARIADB && product != DatabaseProduct.MYSQL) {
            return;
        }
        var source = dataSources.direct(config);
        source.setUrl(serverUrl(config.jdbcUrl()));
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA IF NOT EXISTS " + schema);
        } catch (SQLException failure) {
            throw new IllegalStateException("The database " + schema + " of the tests could not be made: " + failure.getMessage(), failure);
        }
    }

    /** The names of the tables of the schema as the product stores them; Oracle's recycle bin ({@code BIN$...}) and the lease table left out. */
    static List<String> tables(Connection connection, String schema) throws SQLException {
        return new SchemaMetadata(connection, schema).tables().stream()
                .filter(name -> !name.startsWith("BIN$") && !name.equalsIgnoreCase(LEASE_TABLE)).toList();
    }

    /** The tables of the schema dropped on any product, their foreign keys first: a run that failed half way may still have them. The identity sequences go with their tables. */
    static void dropTables(Connection connection, DatabaseProduct product, @Untainted String schema) throws SQLException {
        SchemaMetadata metadata = new SchemaMetadata(connection, schema);
        List<String> tables = tables(connection, schema);
        boolean mysqlFamily = product == DatabaseProduct.MARIADB || product == DatabaseProduct.MYSQL;
        try (Statement statement = connection.createStatement()) {
            for (String table : tables) {
                for (String key : metadata.foreignKeysOf(table)) {
                    statement.execute("ALTER TABLE " + qualified(statement, schema, table, name -> isNotManaged(schema, name))
                            + (mysqlFamily ? " DROP FOREIGN KEY " : " DROP CONSTRAINT ") + plain(statement, key));
                }
            }
            // PURGE: Oracle would keep a dropped table, and the names of its constraints, in the recycle bin.
            for (String table : tables) {
                statement.execute("DROP TABLE " + qualified(statement, schema, table, name -> isNotManaged(schema, name))
                        + (product == DatabaseProduct.ORACLE ? " PURGE" : ""));
            }
        }
    }

    /** PostgreSQL: the schema of the profile and the schemas a test made beside it. */
    static List<String> managedSchemas(Connection connection, @Untainted String schema) throws SQLException {
        List<String> schemas = new ArrayList<>();
        // An underscore of the schema's own name is escaped: in LIKE it would match any character.
        String sql = "SELECT schema_name FROM information_schema.schemata WHERE schema_name = '" + schema + "' OR schema_name LIKE '" + schema.replace("_", "!_")
                + "!_%' ESCAPE '!' ORDER BY schema_name";
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                schemas.add(rows.getString(1));
            }
        }
        return schemas;
    }

    static void dropManagedSchemas(Connection connection, @Untainted String schema) throws SQLException {
        List<String> schemas = managedSchemas(connection, schema);
        try (Statement statement = connection.createStatement()) {
            for (String name : schemas) {
                if (isNotManaged(schema, name)) {
                    throw new IllegalStateException("a schema that is not managed by the test profile was about to be dropped: " + name);
                }
                statement.execute("DROP SCHEMA " + plain(statement, name) + " CASCADE");
            }
        }
    }

    /** {@code <schema>.<table>} for a statement, refused for a schema that is not managed and for a name that is not a simple identifier. */
    static @Untainted String qualified(Statement statement, String schema, String table, Predicate<String> rejectSchema) throws SQLException {
        if (rejectSchema.test(schema)) {
            throw new IllegalStateException("a schema that is not managed by the test profile was about to be emptied: " + schema);
        }
        return plain(statement, schema) + "." + plain(statement, table);
    }

    /**
     * The name as it is written in a statement: the tables and constraints of a schema of the tests are named without quotes, so a name that needs them is none of theirs. A name
     * that passes is a simple identifier of the database, so it is safe to write into the statement.
     */
    private static @Untainted String plain(Statement statement, String name) throws SQLException {
        if (!statement.isSimpleIdentifier(name)) {
            throw new IllegalStateException("The schema has a name that is not a simple identifier: " + name);
        }
        return name;
    }
}
