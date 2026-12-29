// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.jdbc.DataSourceFactory;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig;
import io.github.jaeseongs95.commons.database.jdbc.RemoteConfigProvider;
import io.github.jaeseongs95.commons.migration.SchemaMetadata;

/**
 * The database the tests of a product's schema run on (PostgreSQL, or another product a run names): the one the person running them names, with the account that owns the
 * schema. It is the one account the product connects as, too. What is the product's own (the schema, the migrations, the kept tables, the names of the settings) comes from the
 * one {@link TestDatabaseProfile} of the class path. The connection has no default: the JDBC URL, the user, the file whose first line is the password and the JDBC driver (a jar
 * or a folder of jars) come from the system properties {@code <prefix>.url}, {@code .user}, {@code .passwordFile} and {@code .driverPath} of
 * {@link TestDatabaseProfile#propertyPrefix()}, or from the environment variables {@code <prefix>_URL}, {@code _USER}, {@code _PASSWORD_FILE} and {@code _DRIVER_PATH} of
 * {@link TestDatabaseProfile#environmentPrefix()}. Only the product's own connection code reads the password file; it is in no log, message or command line.
 *
 * <p>{@link #product()} is the product the URL names. What only PostgreSQL has here (the copies of a migrated database, the digest of its definitions, {@code TRUNCATE ... CASCADE},
 * {@code DROP SCHEMA ... CASCADE}) is used on PostgreSQL alone; on another product every class starts with the tables dropped and migrated anew, and tables are emptied with {@code DELETE}.
 *
 * <p>A test that cannot have this database fails: a setting that is not given, a missing password file or an unreachable server is an error, never a skipped test.
 * The tests that need it carry the JUnit tag {@code business-db} ({@link DatabaseTest}), so that a build runs them only where it has a database. Every test class starts
 * on the schemas as a migration leaves them with empty tables ({@link #prepare()}), so the classes do not depend on each other or on what an earlier run left
 * behind. The database is made anew ({@link #reset()}) for the first class of a run and after a class that changed the schema or the kept rows; else it is shared. Nothing else of
 * the database is touched. The build must run one class at a time on one database.
 *
 * <p>The test JVM has one pool on the database, {@link TestDatabaseExtension}'s, and every connection of the tests is borrowed from it: the account's connection limit
 * is shared by every test of the run, so no class makes a pool or a connection of its own.
 */
public final class TestDatabase {
    private TestDatabase() {
    }

    private static final String URL = "url";
    private static final String USER = "user";
    private static final String PASSWORD_FILE = "passwordFile";
    private static final String DRIVER_PATH = "driverPath";
    /** How long a borrow after an eviction waits for the pool to open a connection again. */
    private static final long FIRST_CONNECTION_MILLIS = 10_000;
    /** A schema or table name that is written into statements. */
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]*");
    /**
     * The pool a product under test opens by itself (the server of a test gets it as its pool size): four connections.
     * The tests' own connections are not this: they borrow from {@link #pool()}, whose size is {@link TestDatabaseExtension#POOL_SIZE}.
     */
    public static final int POOL_SIZE = 4;

    private static @Nullable TestDatabaseProfile registered;

    /** The one profile of the class path, loaded at the first call. */
    static synchronized TestDatabaseProfile profile() {
        if (registered == null) {
            List<TestDatabaseProfile> found = ServiceLoader.load(TestDatabaseProfile.class).stream().map(ServiceLoader.Provider::get).toList();
            if (found.size() != 1) {
                throw new IllegalStateException("The tests on a database need exactly one " + TestDatabaseProfile.class.getName()
                        + " in META-INF/services; found " + found.size());
            }
            TestDatabaseProfile profile = found.getFirst();
            requireName(profile.schema());
            profile.keptTables().forEach(TestDatabase::requireName);
            registered = profile;
        }
        return registered;
    }

    private static void requireName(String name) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalStateException("A schema or table name of the test database profile has lower-case letters, digits and underscores, not: " + name);
        }
    }

    private static @Untainted String schema() {
        return profile().schema();
    }

    /** Whether {@code name} is neither the schema of the profile nor one a test makes beside it (the schema's name, {@code _} and a name), which the reset drops with it. */
    private static boolean isNotBusinessSchema(String name) {
        return !Pattern.matches(schema() + "(_[a-z0-9_]+)?", name);
    }

    /** The tables the schema keeps through {@link #clearData()}, as the list of an {@code IN} condition. */
    private static @Untainted String keptList() {
        return profile().keptTables().stream().sorted().map(name -> "'" + name + "'").collect(Collectors.joining(", "));
    }

    /** One digest of the definitions in the business schemas, read from PostgreSQL's catalogs. */
    private static final String SCHEMA_SHAPE = """
            WITH business AS (SELECT oid, nspname FROM pg_namespace WHERE nspname ~ '^%s(_[a-z0-9_]+)?$'),
            relation AS (SELECT c.oid, b.nspname, c.relname, c.relkind FROM pg_class c JOIN business b ON b.oid = c.relnamespace)
            SELECT md5(coalesce(string_agg(part, chr(10) ORDER BY part), '')) FROM (
                SELECT concat_ws(' ', 'schema', nspname) AS part FROM business
                UNION ALL SELECT concat_ws(' ', 'relation', nspname, relname, relkind, CASE WHEN relkind IN ('v', 'm') THEN pg_get_viewdef(oid) END) FROM relation
                UNION ALL SELECT concat_ws(' ', 'column', r.nspname, r.relname, a.attname, format_type(a.atttypid, a.atttypmod), a.attnotnull, a.attcollation,
                        a.attidentity, pg_get_expr(d.adbin, d.adrelid))
                    FROM pg_attribute a JOIN relation r ON r.oid = a.attrelid LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
                    WHERE a.attnum > 0 AND NOT a.attisdropped
                UNION ALL SELECT concat_ws(' ', 'index', r.nspname, pg_get_indexdef(i.indexrelid)) FROM pg_index i JOIN relation r ON r.oid = i.indrelid
                UNION ALL SELECT concat_ws(' ', 'constraint', r.nspname, r.relname, c.conname, pg_get_constraintdef(c.oid)) FROM pg_constraint c JOIN relation r ON r.oid = c.conrelid
                UNION ALL SELECT concat_ws(' ', 'trigger', r.nspname, t.tgenabled, pg_get_triggerdef(t.oid)) FROM pg_trigger t JOIN relation r ON r.oid = t.tgrelid WHERE NOT t.tgisinternal
                UNION ALL SELECT concat_ws(' ', 'function', b.nspname, p.proname, pg_get_function_identity_arguments(p.oid), p.prosrc) FROM pg_proc p JOIN business b ON b.oid = p.pronamespace
            ) AS parts
            """;

    /**
     * The settings a product under test connects with: the one account, loopback plain text, the pool of {@link #POOL_SIZE}.
     *
     * @return database connection configuration using {@link #POOL_SIZE}
     */
    public static DatabaseConnectionConfig config() {
        return config(POOL_SIZE);
    }

    /**
     * The settings of the database the tests run on: the work copy ({@link Clones}) when the account may make databases, else the database the settings name.
     *
     * @param poolSize maximum connection pool size
     * @return database connection configuration for the test database
     */
    public static DatabaseConnectionConfig config(int poolSize) {
        // A JVM a test starts runs on the database its parent names to it, as given: only the test JVM makes and drops the copies.
        return configAt(TestDatabaseExtension.inTestRun() ? TestDatabaseExtension.clones().url() : setting(URL), poolSize);
    }

    private static DatabaseConnectionConfig configAt(String url, int poolSize) {
        return new RemoteConfigProvider(url, setting(USER), Path.of(setting(PASSWORD_FILE)), Path.of(setting(DRIVER_PATH)), poolSize, null, Set.of()).provide();
    }

    /**
     * Copies of a migrated database, for the reset of a test class: migrating anew (drop, then every script) took 1 to 2 s a class, a copy of a database made from a template
     * takes a tenth of that (CREATE DATABASE ... TEMPLATE, measured 0.08 to 0.2 s). It is used when the account may make databases (CREATEDB, or a superuser: the Linux runs'
     * container); an account that may not runs as before, on the database the settings name.
     *
     * <p>Beside the named database {@code <name>}, which only holds the connection that makes and drops the others, the run has {@code <name>_tmpl}, migrated once for the JVM,
     * and {@code <name>_work}, the database every test uses, made anew from the template at each reset. A copy needs the template to have no connection, and the work copy is
     * dropped after this account's connections to it are ended (the pool of the tests, and the server of a test that is not yet gone; see {@link #drop}); the pool is then renewed.
     * The end of the run drops both; a run that was killed leaves them, and the next one drops them first. The names have the named database's as their start, so that what a killed run
     * leaves behind is found by the name of the database it was given.
     */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    static final class Clones implements AutoCloseable {
        /** The digest ({@code schemaDigest}) of the database as the last reset of this run left it; null before the first. */
        private volatile @Nullable String migrated;
        private static final Pattern POSTGRES_URL = Pattern.compile("(jdbc:postgresql://[^/?]+/)([A-Za-z0-9_]{1,40})(\\?.*)?");
        private final DataSourceFactory dataSources;
        private final String namedUrl;
        private final String url;
        /** Null, as {@link #work}, when the account may not make databases or the database is not PostgreSQL's. */
        private final @Nullable String template;
        private final @Nullable String work;

        static Clones make(DataSourceFactory dataSources) {
            String namedUrl = setting(URL);
            Clones none = new Clones(dataSources, namedUrl, namedUrl, null, null);
            createNamedDatabase(dataSources, configAt(namedUrl, 1));
            Matcher parts = POSTGRES_URL.matcher(namedUrl);
            if (!parts.matches()) {
                return none;
            }
            String parameters = parts.group(3) == null ? "" : parts.group(3);
            String template = parts.group(2) + "_tmpl";
            String work = parts.group(2) + "_work";
            Clones made = new Clones(dataSources, namedUrl, parts.group(1) + work + parameters, template, work);
            try (Connection connection = made.named(); Statement statement = connection.createStatement();
                    ResultSet role = statement.executeQuery("SELECT rolcreatedb OR rolsuper FROM pg_roles WHERE rolname = current_user")) {
                if (!role.next() || !role.getBoolean(1)) {
                    return none;
                }
                drop(statement, work);
                drop(statement, template);
                statement.execute("CREATE DATABASE \"" + template + "\"");
                profile().migrate(dataSources, configAt(parts.group(1) + template + parameters, 1));
                statement.execute(made.copy());
            } catch (SQLException failure) {
                throw new IllegalStateException("The template database of the tests could not be made: " + failure.getMessage(), failure);
            }
            return made;
        }

        /** The database the tests use: the work copy, or the named one when there are no copies. */
        String url() {
            return url;
        }

        /** Whether the run has copies: else the tests use the database the settings name, which is migrated anew at each reset. */
        boolean active() {
            return work != null;
        }

        /**
         * Drops {@code database} after ending this account's own connections to it (the pool of the tests, the server of a test that is not yet gone), each awaited for 10 s.
         * Not {@code WITH (FORCE)}: that also has to end an autovacuum worker that is working on the database after a test wrote much, which runs as no role, and an account
         * without pg_signal_backend may not end it ("permission denied to terminate process"); a plain DROP DATABASE has the autovacuum worker stop by itself, and fails
         * plainly when a connection of someone else is still there. New connections are refused first: a pool whose connection is ended opens another at once, and
         * one that came between the end and the drop failed the drop ("is being accessed by other users").
         */
        private static void drop(Statement statement, String database) throws SQLException {
            try (ResultSet exists = statement.executeQuery("SELECT 1 FROM pg_database WHERE datname = '" + database + "'")) {
                if (!exists.next()) {
                    return;
                }
            }
            statement.execute("ALTER DATABASE \"" + database + "\" ALLOW_CONNECTIONS false");
            try (ResultSet ended = statement.executeQuery("SELECT bool_and(pg_terminate_backend(pid, 10000)) FROM pg_stat_activity WHERE datname = '" + database
                    + "' AND usename = current_user AND pid <> pg_backend_pid()")) {
                if (ended.next() && ended.getObject(1) != null && !ended.getBoolean(1)) {
                    throw new SQLException("A connection to " + database + " did not end within 10 s");
                }
            }
            statement.execute("DROP DATABASE IF EXISTS \"" + database + "\"");
        }

        private String copy() {
            // FILE_COPY copies the template's files; the default (WAL_LOG) writes every page to the log (measured 0.08 s against 0.2 s).
            return "CREATE DATABASE \"" + work + "\" TEMPLATE \"" + template + "\" STRATEGY FILE_COPY";
        }

        /** A connection of the named database, outside the pool: the pool's connections are on the work copy. */
        private Connection named() throws SQLException {
            return dataSources.direct(configAt(namedUrl, 1)).getConnection();
        }

        /** Makes the work copy anew from the template. */
        void remake() throws SQLException {
            String currentWork = Objects.requireNonNull(work, "work");
            try (Connection connection = named(); Statement statement = connection.createStatement()) {
                drop(statement, currentWork);
                statement.execute(copy());
            }
            TestDatabaseExtension.renewConnections();
        }

        /** Drops the copies: the end of the run, when the pool on the work copy is closed. */
        @Override
        public void close() throws SQLException {
            if (work == null || template == null) {
                return;
            }
            try (Connection connection = named(); Statement statement = connection.createStatement()) {
                drop(statement, work);
                drop(statement, template);
            }
        }
    }

    /**
     * The database product the URL of the tests names: the one thing a test asks when its expectation depends on the DBMS.
     *
     * @return the active {@link DatabaseProduct}
     */
    public static DatabaseProduct product() {
        return DatabaseProduct.ofJdbcUrl(config().jdbcUrl());
    }

    /**
     * The one {@link DataSourceFactory} of this test JVM ({@link TestDatabaseExtension#dataSources()}): the user's driver is read from its jar once.
     *
     * @return shared {@link DataSourceFactory} using the default isolation level
     */
    public static DataSourceFactory dataSources() {
        return TestDatabaseExtension.dataSources();
    }

    /**
     * The {@link DataSourceFactory} of an edition whose isolation setting is {@code isolation}.
     *
     * @param isolation transaction isolation level for pools created by the returned factory
     * @return {@link DataSourceFactory} configured with {@code isolation}
     */
    public static DataSourceFactory dataSources(org.springframework.transaction.annotation.Isolation isolation) {
        return TestDatabaseExtension.dataSources(isolation);
    }

    /** A setting of the test database: the system property, else the environment variable; neither is an error, so that a run without a database never guesses one. */
    private static String setting(String name) {
        return setting(profile().propertyPrefix() + "." + name, profile().environmentPrefix() + "_" + environmentName(name), System::getProperty, System::getenv);
    }

    /** {@code passwordFile} is {@code PASSWORD_FILE} in an environment variable. */
    private static String environmentName(String name) {
        return switch (name) {
            case PASSWORD_FILE -> "PASSWORD_FILE";
            case DRIVER_PATH -> "DRIVER_PATH";
            default -> name.toUpperCase(Locale.ROOT);
        };
    }

    static String setting(String property, String variable, Function<String, @Nullable String> properties, Function<String, @Nullable String> environment) {
        String value = properties.apply(property);
        if (value == null || value.isBlank()) {
            value = environment.apply(variable);
        }
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("The business database of the tests is not named: " + property + " (or the environment variable " + variable + ") is not set. "
                    + "Run the tests that need it with the Gradle wrapper (gradlew, or gradlew.bat on Windows): databaseTest or businessDbTest, on the repository's test database "
                    + "or on another one named by the -P properties of the same names for the JDBC URL, the account and the password file (the build gives the driver path).");
        }
        return value;
    }

    /**
     * The one pool of this test JVM ({@link TestDatabaseExtension#pool()}): the fixtures, the checks, the Spring contexts and the stores of the tests all borrow from it,
     * so the connections of the run can never be more than its size. A borrower never closes it (the extension does, when the JVM ends).
     *
     * @return the shared test {@link DataSource}
     */
    public static DataSource pool() {
        return TestDatabaseExtension.pool();
    }

    /**
     * A connection borrowed from the shared pool, for the fixtures and the checks of the tests; the caller closes it, which gives it back.
     *
     * @return a connection borrowed from {@link #pool()}
     * @throws SQLException if obtaining a connection fails
     */
    public static Connection connect() throws SQLException {
        return pool().getConnection();
    }

    /**
     * Runs one statement of fixed SQL with its values bound by the driver: a value written into the SQL (a date and time above all) is spelled one way by one product and another way
     * by the next.
     *
     * @param connection JDBC connection on which to execute the statement
     * @param sql fixed parameterized SQL statement
     * @param values positional parameter values bound in order
     * @return update row count returned by {@link PreparedStatement#executeUpdate()}
     * @throws SQLException if preparing or executing the statement fails
     */
    public static int update(Connection connection, @Untainted String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            return statement.executeUpdate();
        }
    }

    /**
     * The schema of the profile and the schemas a test made beside it, and nothing else.
     *
     * @return sorted list of business schema names
     * @throws SQLException if querying schema metadata fails
     */
    public static List<String> businessSchemas() throws SQLException {
        List<String> schemas = new ArrayList<>();
        // An underscore of the schema's own name is escaped: in LIKE it would match any character.
        String sql = "SELECT schema_name FROM information_schema.schemata WHERE schema_name = '" + schema() + "' OR schema_name LIKE '" + schema().replace("_", "!_")
                + "!_%' ESCAPE '!' ORDER BY schema_name";
        try (Connection connection = connect(); Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                schemas.add(rows.getString(1));
            }
        }
        return schemas;
    }

    /**
     * MariaDB and MySQL: a schema is a database, and the product's settings name one in the URL, so it has to be there before the first connection. The test account must be
     * allowed to make the database of the profile's schema name. Nothing on another product. <a href="https://dev.mysql.com/doc/refman/8.4/en/create-database.html">CREATE DATABASE, SCHEMA is its synonym</a>.
     *
     * @param dataSources factory used to open a direct server connection
     * @param config target database connection configuration
     */
    public static void createNamedDatabase(DataSourceFactory dataSources, DatabaseConnectionConfig config) {
        DatabaseProduct product = DatabaseProduct.ofJdbcUrl(config.jdbcUrl());
        if (product != DatabaseProduct.MARIADB && product != DatabaseProduct.MYSQL) {
            return;
        }
        SimpleDriverDataSource source = dataSources.direct(config);
        source.setUrl(serverUrl(config.jdbcUrl()));
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE SCHEMA IF NOT EXISTS " + schema());
        } catch (SQLException failure) {
            throw new IllegalStateException("The database " + schema() + " of the tests could not be made: " + failure.getMessage(), failure);
        }
    }

    /**
     * The URL of the server of a MariaDB or MySQL URL: the database's name taken off, the options after {@code ?} (TLS among them) kept, and a {@code /} in an option's value left alone.
     * {@code jdbc:mariadb://h:3306/db?serverSslCert=/path/ca.pem} becomes {@code jdbc:mariadb://h:3306/?serverSslCert=/path/ca.pem}.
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
     * The names of the tables of the schema as the product stores them, read from the driver; Oracle's recycle bin ({@code BIN$...}) left out.
     *
     * @param connection open JDBC connection to inspect
     * @return list of table names in the configured business schema
     * @throws SQLException if reading schema metadata fails
     */
    public static List<String> tables(Connection connection) throws SQLException {
        return new SchemaMetadata(connection, schema()).tables().stream().filter(name -> !name.startsWith("BIN$")).toList();
    }

    /**
     * The tables of the schema dropped on any product, their foreign keys first: a run that failed half way may still have them. The identity sequences go with their tables.
     *
     * @param connection open JDBC connection on which to drop tables
     * @param product database product determining DDL syntax
     * @throws SQLException if inspecting metadata or dropping constraints/tables fails
     */
    public static void dropTables(Connection connection, DatabaseProduct product) throws SQLException {
        SchemaMetadata schema = new SchemaMetadata(connection, schema());
        List<String> tables = tables(connection);
        boolean mysqlFamily = product == DatabaseProduct.MARIADB || product == DatabaseProduct.MYSQL;
        try (Statement statement = connection.createStatement()) {
            for (String table : tables) {
                for (String key : schema.foreignKeysOf(table)) {
                    statement.execute("ALTER TABLE " + schema() + "." + plain(statement, table) + (mysqlFamily ? " DROP FOREIGN KEY " : " DROP CONSTRAINT ") + plain(statement, key));
                }
            }
            // PURGE: Oracle would keep a dropped table, and the names of its constraints, in the recycle bin.
            for (String table : tables) {
                statement.execute("DROP TABLE " + schema() + "." + plain(statement, table) + (product == DatabaseProduct.ORACLE ? " PURGE" : ""));
            }
        }
    }

    /**
     * Drops the schema of the profile (and the schemas a test made beside it) with what is in it; on a product other than PostgreSQL, the tables of the schema.
     * The one place a test removes anything from the shared database.
     *
     * @throws SQLException if dropping schemas or tables or renewing pool connections fails
     */
    public static void dropBusinessSchemas() throws SQLException {
        DatabaseProduct product = product();
        if (product != DatabaseProduct.POSTGRESQL) {
            try (Connection connection = connect()) {
                dropTables(connection, product);
            }
            TestDatabaseExtension.renewConnections();
            return;
        }
        List<String> schemas = businessSchemas();
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            for (String schema : schemas) {
                if (isNotBusinessSchema(schema)) {
                    throw new IllegalStateException("a schema that is not a business schema was about to be dropped: " + schema);
                }
                statement.execute("DROP SCHEMA \"" + schema + "\" CASCADE");
            }
        }
        // A pooled connection keeps what it learned of the dropped tables and types (the driver's prepared statements); the schemas are made anew, so the pool's connections are
        // replaced, and the next test starts on connections that know nothing of the old ones.
        TestDatabaseExtension.renewConnections();
    }

    /**
     * Replaces the connections of {@code pool} with new ones, and returns only when the pool holds them again. The eviction closes every idle connection at once and the pool
     * opens the new ones in the background, one after the other; a borrower waits only connectionTimeout (the product's), which is meant for a connection another call gives
     * back and never for one to be opened. A test right after the eviction that borrowed before the openings were done failed with no connection
     * (total=0). So the fixture borrows every vacant place itself, each with the time of an opening, holding them all so that
     * each borrow is a new connection, and gives them back: the pool is full again before the next borrower comes. A connection in use elsewhere is replaced when it is given back.
     *
     * @param pool HikariCP data source whose connections are evicted and reopened
     * @throws SQLException if borrowing or closing replacement connections fails
     */
    public static void renewConnections(HikariDataSource pool) throws SQLException {
        HikariPoolMXBean connections = pool.getHikariPoolMXBean();
        connections.softEvictConnections();
        int vacant = pool.getMaximumPoolSize() - connections.getActiveConnections();
        List<Connection> opened = new ArrayList<>();
        Throwable primary = null;
        SQLException closeFailure = null;
        try {
            for (int index = 0; index < vacant; index++) {
                opened.add(borrowNew(pool));
            }
        } catch (Throwable notOpened) {
            primary = notOpened;
            throw notOpened;
        } finally {
            for (Connection connection : opened) {
                try {
                    connection.close();
                } catch (SQLException notReturned) {
                    if (primary != null) {
                        primary.addSuppressed(notReturned);
                    } else if (closeFailure == null) {
                        closeFailure = notReturned;
                    } else {
                        closeFailure.addSuppressed(notReturned);
                    }
                }
            }
        }
        if (closeFailure != null) {
            throw closeFailure;
        }
    }

    /** A connection of the pool, asked for again after each of the pool's own short waits until the time of an opening is over. */
    private static Connection borrowNew(HikariDataSource pool) throws SQLException {
        long start = System.nanoTime();
        while (true) {
            try {
                return pool.getConnection();
            } catch (SQLTransientConnectionException notYetOpen) {
                if (System.nanoTime() - start >= TimeUnit.MILLISECONDS.toNanos(FIRST_CONNECTION_MILLIS)) {
                    throw notYetOpen;
                }
            }
        }
    }

    /** The condition that leaves the kept tables out; nothing when no table is kept. */
    private static @Untainted String notKept() {
        return profile().keptTables().isEmpty() ? "" : " AND table_name NOT IN (" + keptList() + ")";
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

    /**
     * The start of every test: the rows of every business table removed, so that a test sees only what it wrote itself (the tables of the schema are shared across tests of a class
     * on one database). The tables the profile keeps ({@link TestDatabaseProfile#keptTables()}) are left as they are. It truncates only tables of the schema.
     *
     * @throws SQLException if truncating or deleting rows fails
     */
    public static void clearData() throws SQLException {
        truncate("");
    }

    /** {@link #clearData()}, with what the TRUNCATE statement says about the identity columns of the tables. */
    private static void truncate(String identities) throws SQLException {
        boolean postgresql = product() == DatabaseProduct.POSTGRESQL;
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            List<String> tables = dataTables(connection, statement, postgresql);
            if (tables.isEmpty()) {
                return;
            }
            if (postgresql) {
                statement.execute("TRUNCATE TABLE " + String.join(", ", tables) + identities + " CASCADE");
            } else {
                // A test that stopped the migrations before the script that removes the foreign keys leaves some, so the rows go child tables first. The identity columns start
                // over only when the tables are made anew (prepare).
                for (String table : tables) {
                    statement.executeUpdate("DELETE FROM " + table);
                }
            }
            profile().afterClear(connection, tables);
        }
    }

    /** The tables of the schema that hold what a test wrote (not the kept ones), as {@code <schema>.<name>}. */
    private static List<String> dataTables(Connection connection, Statement statement, boolean postgresql) throws SQLException {
        List<String> tables = new ArrayList<>();
        if (!postgresql) {
            for (String table : childrenFirst(connection, tables(connection))) {
                String name = table.toLowerCase(Locale.ROOT);
                if (!profile().keptTables().contains(name)) {
                    tables.add(schema() + "." + plain(statement, name));
                }
            }
            return tables;
        }
        try (ResultSet rows = statement.executeQuery("SELECT table_schema, table_name FROM information_schema.tables WHERE table_type = 'BASE TABLE' "
                + "AND table_schema = '" + schema() + "'" + notKept() + " ORDER BY table_schema, table_name")) {
            collectQualifiedTables(statement, rows, tables, TestDatabase::isNotBusinessSchema);
        }
        return tables;
    }

    static void collectQualifiedTables(Statement statement, ResultSet rows, List<String> tables, java.util.function.Predicate<String> rejectSchema) throws SQLException {
        while (rows.next()) {
            String tableSchema = rows.getString(1);
            if (rejectSchema.test(tableSchema)) {
                throw new IllegalStateException("a schema that is not a business schema was about to be truncated: " + tableSchema);
            }
            tables.add(plain(statement, tableSchema) + "." + plain(statement, rows.getString(2)));
        }
    }

    /**
     * {@code tables} ordered so that a table comes before every table its foreign keys reference
     * (<a href="https://docs.oracle.com/en/java/javase/25/docs/api/java.sql/java/sql/DatabaseMetaData.html#getImportedKeys(java.lang.String,java.lang.String,java.lang.String)">getImportedKeys</a>).
     * A table that references itself does not hold itself back: one DELETE removes all its rows. A circle of references is a failure.
     */
    private static List<String> childrenFirst(Connection connection, List<String> tables) throws SQLException {
        DatabaseMetaData metadata = connection.getMetaData();
        boolean schemas = metadata.supportsSchemasInTableDefinitions();
        String name = metadata.storesUpperCaseIdentifiers() ? schema().toUpperCase(Locale.ROOT) : schema();
        Map<String, Set<String>> children = new LinkedHashMap<>();
        tables.forEach(table -> children.put(table, new HashSet<>()));
        for (String table : tables) {
            try (ResultSet keys = metadata.getImportedKeys(schemas ? connection.getCatalog() : name, schemas ? name : null, table)) {
                while (keys.next()) {
                    String parent = keys.getString("PKTABLE_NAME");
                    if (!parent.equals(table) && children.containsKey(parent)) {
                        children.get(parent).add(table);
                    }
                }
            }
        }
        List<String> ordered = new ArrayList<>();
        while (!children.isEmpty()) {
            List<String> free = children.entrySet().stream().filter(entry -> entry.getValue().isEmpty()).map(Map.Entry::getKey).toList();
            if (free.isEmpty()) {
                throw new IllegalStateException("the foreign keys of these tables form a circle: " + children.keySet());
            }
            ordered.addAll(free);
            free.forEach(children::remove);
            children.values().forEach(referencing -> free.forEach(referencing::remove));
        }
        return ordered;
    }

    /**
     * A read that takes the row lock, as the product's dialect spells it ({@code FOR UPDATE}, {@code WITH (UPDLOCK, ROWLOCK)}).
     *
     * @param columns SQL column list to select
     * @param table SQL table name to lock
     * @param rest trailing clauses such as {@code WHERE ...}
     * @return dialect-specific locking {@code SELECT} SQL statement
     */
    public static @Untainted String lockedSelect(@Untainted String columns, @Untainted String table, @Untainted String rest) {
        return product().dialect().lockedSelect(columns, table, rest);
    }

    /**
     * The clause, after ORDER BY, that keeps the first row alone, as the product's dialect spells it.
     *
     * @return dialect-specific single-row limit SQL clause
     */
    public static @Untainted String firstRow() {
        return product().dialect().rowLimit("1");
    }

    /**
     * The start of every test class: the business schemas as a migration leaves them, and empty business tables. A database that is still as the last reset left it
     * ({@link #schemaDigest()}) is only emptied, its identity columns starting over; one that a test changed, or that was never reset in this run, is made anew.
     *
     * @throws SQLException if checking, truncating, or resetting the database fails
     */
    public static void prepare() throws SQLException {
        String migrated = TestDatabaseExtension.clones().migrated;
        if (migrated != null && migrated.equals(schemaDigest())) {
            truncate(" RESTART IDENTITY");
            return;
        }
        reset();
    }

    /**
     * The business schemas made anew, as a migration leaves them. Where the account may make databases, the work copy is made anew from the migrated template
     * ({@link Clones}); else the schemas are dropped and migrated again.
     *
     * @throws SQLException if recreating or migrating the database fails
     */
    public static void reset() throws SQLException {
        Clones clones = TestDatabaseExtension.clones();
        if (clones.active()) {
            clones.remake();
        } else {
            dropBusinessSchemas();
            profile().migrate(dataSources(), config());
        }
        clones.migrated = schemaDigest();
    }

    /**
     * A digest of what {@link #clearData()} does not put back: the definitions of the business schemas (relations, columns, indexes, constraints, triggers, views, functions) and
     * the rows of the kept tables ({@link TestDatabaseProfile#keptTables()}). Two equal digests mean a test left nothing behind that emptying the tables would not remove.
     * Null on a product other than PostgreSQL, whose catalogs it does not read: there every class starts anew.
     */
    private static @Nullable String schemaDigest() throws SQLException {
        if (product() != DatabaseProduct.POSTGRESQL) {
            return null;
        }
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            List<String> kept = new ArrayList<>();
            // An empty list is no IN condition of SQL: with no kept table nothing is asked.
            if (!profile().keptTables().isEmpty()) {
                try (ResultSet rows = statement.executeQuery("SELECT table_schema, table_name FROM information_schema.tables WHERE table_schema = '" + schema() + "' "
                        + "AND table_name IN (" + keptList() + ") ORDER BY table_name")) {
                    while (rows.next()) {
                        kept.add(plain(statement, rows.getString(1)) + "." + plain(statement, rows.getString(2)));
                    }
                }
            }
            StringBuilder digest = new StringBuilder();
            try (ResultSet shape = statement.executeQuery(SCHEMA_SHAPE.formatted(schema()))) {
                shape.next();
                digest.append(shape.getString(1));
            }
            for (String table : kept) {
                try (ResultSet rows = statement.executeQuery("SELECT md5(coalesce(string_agg(kept::text, chr(10) ORDER BY kept::text), '')) FROM " + table + " kept")) {
                    rows.next();
                    digest.append(' ').append(table).append('=').append(rows.getString(1));
                }
            }
            return digest.toString();
        }
    }
}
