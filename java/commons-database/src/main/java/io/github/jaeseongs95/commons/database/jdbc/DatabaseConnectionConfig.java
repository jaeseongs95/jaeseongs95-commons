// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.base.JdbcUrlPassword;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;

/**
 * Everything an application needs to reach its database, whoever prepared it. The application connects as one account, the one that owns the schemas ({@code ownerUser}); it runs the
 * migrations and the application statements alike. The URL is the user's and so is the driver ({@code driverPath}, a jar or a folder of jars, see {@link JdbcDrivers}): this class names
 * no DBMS and no driver class. The URL never carries a password: the account has a user and a file that holds its password.
 *
 * <p>The database the URL names must be one this library has SQL for ({@link DatabaseProduct}) and none the caller refuses ({@code refused}, for example a product the
 * application keeps for another purpose: {@code DATABASE_PRODUCT_REFUSED}). A URL of another form is refused here, at the settings, and not by a failing statement later.
 *
 * <p>H2 is taken only as a named in-memory database, {@code jdbc:h2:mem:<name>} (<a href="https://h2database.com/html/features.html#in_memory_databases">In-Memory Databases</a>),
 * with no option but {@code DB_CLOSE_DELAY} and {@code LOCK_TIMEOUT}. H2 has no options that verify a server, so a {@code tcp} or {@code ssl} URL cannot be held to the TLS rule,
 * and a file database, an unnamed one (each connection would have its own) and an {@code INIT} script are not taken either: {@code UNSUPPORTED_DATABASE_PRODUCT} or
 * {@code INVALID_DATABASE_CONFIG}. Such a database has no server, so it needs neither a password file nor a driver path: without a password file the password is empty, without a
 * driver path the driver is the one of the class path.
 *
 * <p>The TLS rule is checked here so no provider can skip it: only an IP literal in 127.0.0.0/8 or ::1 may be plain text; a name (localhost included) or any other address needs
 * the server verified, by the options the database's own driver has for it ({@code ServerVerification}, one constant for each product of {@link DatabaseProduct} but H2).
 *
 * @param jdbcUrl the user's JDBC URL in the form its driver documents, with one host and one database ({@code UrlForm})
 * @param ownerUser the one account of the application
 * @param ownerPasswordRef the file whose first line is that account's password; {@code null} only for an H2 memory database
 * @param driverPath the user's JDBC driver: a jar, or a folder of jars; {@code null} only for an H2 memory database
 * @param tlsPolicy how the connection is protected ({@link TlsPolicy})
 * @param poolSize the fixed size of the connection pool, at least 1
 * @param refused the products the application does not take as this database; empty to refuse none
 */
@Slf4j
public record DatabaseConnectionConfig(String jdbcUrl, String ownerUser, @Nullable Path ownerPasswordRef, @Nullable Path driverPath, TlsPolicy tlsPolicy, int poolSize,
        Set<DatabaseProduct> refused) {

    /** Whether the database connection may use plaintext on a loopback IP literal or must verify the server certificate and host name. */
    public enum TlsPolicy {
        /** Plaintext is allowed only for an IP-literal loopback address (127.0.0.0/8 or ::1). */
        LOOPBACK_PLAINTEXT,
        /** The driver must verify the server certificate and host name using its own options. */
        VERIFY_FULL
    }

    /** How a product's driver writes a URL: where the host, the database and the options stand. */
    private enum UrlForm {
        /** {@code jdbc:<subprotocol>://host[:port]/database[?name=value&...]} (pgjdbc, Connector/J of MariaDB and of MySQL). */
        QUERY {
            @Override
            DatabaseUrl read(String url) {
                URI uri = uri(url.substring(JDBC_PREFIX.length()));
                String rawPath = uri.getRawPath();
                if (rawPath != null && rawPath.indexOf('%') >= 0) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not percent-encode the database name.");
                }
                requireOneDatabase(uri, uri.getPath());
                return new DatabaseUrl(uri.getHost(), uri.getUserInfo(), uri.getScheme(), queryOptions(uri.getRawQuery()));
            }
        },
        /**
         * The thin driver's Easy Connect Plus form, {@code jdbc:oracle:thin:@[tcp:|tcps:]//host[:port]/service[?name=value&...]} (Oracle Net, "Easy Connect Plus"). A connect
         * descriptor or a TNS name has no one host that could be judged. Easy Connect Plus aliases are matched case-insensitively, whereas driver properties ({@code oracle.net.*},
         * {@code oracle.jdbc.*}, {@code defaultRowPrefetch}, {@code defaultExecuteBatch}) are case-sensitive.
         */
        ORACLE_EASY_CONNECT {
            @Override
            DatabaseUrl read(String url) {
                String prefix = "jdbc:oracle:thin:@";
                if (!url.startsWith(prefix)) {
                    throw shape();
                }
                URI uri = uri(url.substring(prefix.length()));
                String transport = uri.getScheme();
                if (transport != null && !OptionValue.TCP.inAnyCase(transport) && !OptionValue.TCPS.inAnyCase(transport)) {
                    throw shape();
                }
                String rawPath = uri.getRawPath();
                if (rawPath != null && rawPath.indexOf('%') >= 0) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not percent-encode the service name.");
                }
                requireOneDatabase(uri, uri.getPath());
                Map<String, String> options = queryOptions(uri.getRawQuery());
                return new DatabaseUrl(uri.getHost(), uri.getUserInfo(), transport, options);
            }
        },
        /**
         * {@code jdbc:sqlserver://host[:port];name=value[;...]} (Microsoft, "Building the connection URL"): the database is the property {@code databaseName}, the names are not
         * case-sensitive. A value in braces may hold {@code ;} and would be split in another place than the driver splits it, so braces are refused.
         */
        SQLSERVER_PROPERTIES {
            @Override
            DatabaseUrl read(String url) {
                String prefix = "jdbc:sqlserver://";
                if (!url.startsWith(prefix) || url.indexOf('{') >= 0 || url.indexOf('}') >= 0) {
                    throw shape();
                }
                String[] parts = url.substring(prefix.length()).split(";");
                URI uri = uri("sqlserver://" + (parts.length == 0 ? "" : parts[0]));
                Map<String, String> options = pairs(Arrays.copyOfRange(parts, Math.min(1, parts.length), parts.length), true);
                if (options.containsKey("database") && options.containsKey("databasename")) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                            "The JDBC URL names both database and databaseName.");
                }
                String database = options.getOrDefault("databasename", options.getOrDefault("database", ""));
                if (uri.getHost() == null || !uri.getPath().isEmpty() || uri.getRawQuery() != null || database.isBlank()) {
                    throw shape();
                }
                return new DatabaseUrl(uri.getHost(), uri.getUserInfo(), uri.getScheme(), options);
            }
        },
        /** {@code jdbc:db2://host[:port]/database[:name=value;...]} (IBM, "URL format for type 4 connectivity"). The names are case-sensitive. */
        DB2_PROPERTIES {
            @Override
            DatabaseUrl read(String url) {
                URI uri = uri(url.substring(JDBC_PREFIX.length()));
                String path = uri.getRawPath();
                if (path == null || uri.getRawQuery() != null) {
                    throw shape();
                }
                int colon = path.indexOf(':');
                String dbPart = colon < 0 ? path : path.substring(0, colon);
                if (dbPart.indexOf('%') >= 0) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not percent-encode the database name.");
                }
                requireOneDatabase(uri, dbPart);
                Map<String, String> options = pairs(colon < 0 ? new String[0] : path.substring(colon + 1).split(";"), false);
                return new DatabaseUrl(uri.getHost(), uri.getUserInfo(), uri.getScheme(), options);
            }
        };

        /** The parts of the URL; a URL of another form is refused. */
        abstract DatabaseUrl read(String url);

        private static DatabaseException shape() {
            return new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                    "The JDBC URL does not have the form the product's driver documents, with one host and one database.");
        }

        /** {@link URI} does the splitting (scheme, host, port, path, query), so no pattern of ours has to know the URL grammar. */
        private static URI uri(String text) {
            try {
                URI parsed = new URI(text);
                if (parsed.getRawFragment() != null) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not contain a fragment (#).");
                }
                return parsed;
            } catch (URISyntaxException notAUri) {
                throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL cannot be read as a URL with one host.", notAUri);
            }
        }

        private static void requireOneDatabase(URI uri, @Nullable String path) {
            if (uri.getHost() == null || path == null || path.length() < 2 || path.substring(1).contains("/")) {
                throw shape();
            }
        }

        /** The query's {@code key=value} pairs, with values percent-decoded and option names kept literal and unique case-insensitively. */
        private static Map<String, String> queryOptions(@Nullable String query) {
            Map<String, String> options = new LinkedHashMap<>();
            if (query == null || query.isEmpty()) {
                return options;
            }
            Set<String> seenFolded = new HashSet<>();
            for (String pair : query.split("&")) {
                if (pair.isEmpty()) {
                    continue;
                }
                int at = pair.indexOf('=');
                String rawKey = (at < 0 ? pair : pair.substring(0, at)).strip();
                String value = at < 0 ? "" : pair.substring(at + 1);
                if (rawKey.indexOf('%') >= 0) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not percent-encode option names: " + rawKey + ".");
                }
                String folded = rawKey.toLowerCase(Locale.ROOT);
                if (!seenFolded.add(folded)) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL names an option twice: " + rawKey + ".");
                }
                try {
                    options.put(rawKey, URLDecoder.decode(value, StandardCharsets.UTF_8));
                } catch (IllegalArgumentException invalid) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL carries a malformed percent-encoding.", invalid);
                }
            }
            return options;
        }

        /** {@code name=value} parts as they are written. A name given twice (even with different case) or percent-encoded is refused. */
        private static Map<String, String> pairs(String[] parts, boolean foldsNames) {
            Map<String, String> options = new LinkedHashMap<>();
            Set<String> seenFolded = new HashSet<>();
            for (String part : parts) {
                if (part.isEmpty()) {
                    continue;
                }
                int at = part.indexOf('=');
                String name = (at < 0 ? part : part.substring(0, at)).strip();
                if (name.indexOf('%') >= 0) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not percent-encode option names: " + name + ".");
                }
                if (!seenFolded.add(name.toLowerCase(Locale.ROOT))) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL names an option twice: " + name + ".");
                }
                String key = foldsNames ? name.toLowerCase(Locale.ROOT) : name;
                options.put(key, at < 0 ? "" : part.substring(at + 1));
            }
            return options;
        }
    }

    /** The values of the driver options the rules judge, each as the drivers document it. */
    @RequiredArgsConstructor
    private enum OptionValue {
        TCP("tcp"), TCPS("tcps"), ON("on"), STRICT("strict"), TRUE("true"), FALSE("false"), MANDATORY("mandatory"), BASIC("BASIC"), VERIFY_FULL("verify-full"),
        VERIFY_IDENTITY("VERIFY_IDENTITY");

        private final String written;

        /** For a driver that reads the value with its case. */
        boolean exactly(String value) {
            return written.equals(value);
        }

        boolean inAnyCase(@Nullable String value) {
            return written.equalsIgnoreCase(value);
        }
    }

    /** What the rules judge of a URL. The names of the options of a form that does not mind case are in lower case. */
    private record DatabaseUrl(String host, @Nullable String userInfo, @Nullable String transport, Map<String, String> options) {
        String value(String name) {
            return options.getOrDefault(name, "");
        }

        String sslServerDnMatch() {
            for (Map.Entry<String, String> entry : options.entrySet()) {
                if ("ssl_server_dn_match".equalsIgnoreCase(entry.getKey())) {
                    return entry.getValue();
                }
            }
            return "";
        }
    }

    /**
     * The connection options with which a product's driver verifies the server's certificate and its host name, together with the strict allowlist of non-TLS options accepted
     * in a URL. Any option outside the product's allowlist is refused so driver-specific transport redirects, class/plugin loaders, local file readers, credential overrides, and
     * error-detail overrides cannot bypass validation. There is one constant for each database product but H2, and {@link #of} has no default, so a product added to
     * {@link DatabaseProduct} does not compile without its rule.
     */
    @RequiredArgsConstructor
    private enum ServerVerification {
        // https://jdbc.postgresql.org/documentation/use/#connection-parameters (sslmode, sslrootcert)
        POSTGRESQL(UrlForm.QUERY, false, "PostgreSQL: sslmode=verify-full and sslrootcert", List.of("sslmode", "sslrootcert"),
                Set.of("sslcert", "sslkey", "sslNegotiation", "sslResponseTimeout",
                        "ApplicationName", "currentSchema",
                        "connectTimeout", "socketTimeout", "loginTimeout", "cancelSignalTimeout",
                        "tcpKeepAlive", "tcpNoDelay", "reWriteBatchedInserts", "prepareThreshold",
                        "preparedStatementCacheQueries", "preparedStatementCacheSizeMiB", "defaultRowFetchSize",
                        "binaryTransfer", "stringtype", "targetServerType", "readOnly", "readOnlyMode",
                        "escapeSyntaxCallMode")) {
            @Override
            boolean holdsIn(DatabaseUrl url) {
                return OptionValue.VERIFY_FULL.exactly(url.value("sslmode")) && !url.value("sslrootcert").isBlank();
            }

            @Override
            void requireValue(String name, String value, boolean strict) {
                switch (name) {
                    case "sslrootcert" -> {
                        if (!value.isBlank()) {
                            requireLocalFilePath(name, value, true, false);
                        } else if (!strict) {
                            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                                    "The JDBC URL option " + name + " must not be blank.");
                        }
                    }
                    case "sslcert", "sslkey" -> requireLocalFilePath(name, value, false, false);
                    case "sslNegotiation" -> {
                        if (!"postgres".equals(value) && !"direct".equals(value)) {
                            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                                    "The JDBC URL option sslNegotiation must be postgres or direct.");
                        }
                    }
                    default -> { }
                }
            }
        },
        // https://mariadb.com/docs/connectors/mariadb-connector-j/about-mariadb-connector-j (sslMode)
        MARIADB(UrlForm.QUERY, false, "MariaDB: sslMode=verify-full", List.of("sslMode"),
                Set.of("serverSslCert", "enabledSslProtocolSuites", "enabledSslCipherSuites",
                        "connectTimeout", "socketTimeout", "tcpKeepAlive", "tcpAbortiveClose",
                        "useBulkStmts", "cachePrepStmts", "prepStmtCacheSize",
                        "defaultFetchSize", "timezone", "useServerPrepStmts", "tinyInt1isBit",
                        "transformedBitIsBoolean", "yearIsDateType", "rewriteBatchedStatements",
                        "connectionCollation")) {
            @Override
            boolean holdsIn(DatabaseUrl url) {
                return OptionValue.VERIFY_FULL.exactly(url.value("sslMode"));
            }

            @Override
            void requireValue(String name, String value, boolean strict) {
                switch (name) {
                    case "serverSslCert" -> requireLocalFilePath(name, value, false, false);
                    case "enabledSslProtocolSuites" -> requireTlsVersions(name, value);
                    case "enabledSslCipherSuites" -> requireStrongCipherSuites(name, value);
                    default -> { }
                }
            }
        },
        // https://dev.mysql.com/doc/connector-j/en/connector-j-connp-props-security.html (sslMode)
        MYSQL(UrlForm.QUERY, false, "MySQL: sslMode=VERIFY_IDENTITY", List.of("sslMode"),
                Set.of("tlsVersions", "tlsCiphersuites", "trustCertificateKeyStoreUrl",
                        "trustCertificateKeyStoreType", "clientCertificateKeyStoreUrl", "clientCertificateKeyStoreType",
                        "connectTimeout", "socketTimeout", "tcpKeepAlive", "tcpNoDelay",
                        "serverTimezone", "connectionTimeZone", "forceConnectionTimeZoneToSession",
                        "characterEncoding", "connectionCollation", "useServerPrepStmts",
                        "cachePrepStmts", "prepStmtCacheSize", "prepStmtCacheSqlLimit",
                        "rewriteBatchedStatements", "defaultFetchSize", "tinyInt1isBit",
                        "transformedBitIsBoolean", "zeroDateTimeBehavior")) {
            @Override
            boolean holdsIn(DatabaseUrl url) {
                return OptionValue.VERIFY_IDENTITY.exactly(url.value("sslMode"));
            }

            @Override
            void requireValue(String name, String value, boolean strict) {
                switch (name) {
                    case "trustCertificateKeyStoreUrl", "clientCertificateKeyStoreUrl" -> requireFileUrl(name, value);
                    case "tlsVersions" -> requireTlsVersions(name, value);
                    case "tlsCiphersuites" -> requireStrongCipherSuites(name, value);
                    default -> { }
                }
            }
        },
        // https://download.oracle.com/ocomdocs/global/Oracle-Net-Easy-Connect-Plus.pdf (tcps, SSL_SERVER_DN_MATCH: ON or OFF, the host is matched against the certificate)
        ORACLE(UrlForm.ORACLE_EASY_CONNECT, false, "Oracle: tcps://host:port/service and ssl_server_dn_match=on", List.of("ssl_server_dn_match"),
                Set.of("oracle.net.CONNECT_TIMEOUT", "oracle.jdbc.ReadTimeout",
                        "oracle.jdbc.defaultRowPrefetch", "defaultRowPrefetch",
                        "oracle.jdbc.defaultExecuteBatch", "defaultExecuteBatch",
                        "oracle.jdbc.timezoneAsRegion", "oracle.net.keepAlive", "oracle.jdbc.TcpNoDelay")) {
            private static final Set<String> EZCONNECT_ALIASES = Set.of(
                    "ssl_server_dn_match", "wallet_location",
                    "connect_timeout", "transport_connect_timeout", "retry_count", "retry_delay");

            @Override
            boolean holdsIn(DatabaseUrl url) {
                return OptionValue.TCPS.inAnyCase(url.transport()) && OptionValue.ON.inAnyCase(url.sslServerDnMatch());
            }

            @Override
            void requireValue(String name, String value, boolean strict) {
                if ("wallet_location".equalsIgnoreCase(name)) {
                    requireLocalFilePath(name, value, false, true);
                }
            }

            @Override
            boolean requestedBy(DatabaseUrl url) {
                return OptionValue.TCPS.inAnyCase(url.transport()) || super.requestedBy(url);
            }

            @Override
            void requireAllowedOptions(Set<String> names, DatabaseProduct product) {
                for (String name : names) {
                    boolean ezConnectAlias = EZCONNECT_ALIASES.stream().anyMatch(alias -> alias.equalsIgnoreCase(name));
                    boolean exactDriverProperty = allowedOptions().contains(name);
                    if (!ezConnectAlias && !exactDriverProperty) {
                        throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                                "The JDBC URL contains an option that is not allowed for " + product + ": " + name + ".");
                    }
                }
            }
        },
        // https://learn.microsoft.com/en-us/sql/connect/jdbc/setting-the-connection-properties (encrypt, trustServerCertificate; strict always verifies)
        SQLSERVER(UrlForm.SQLSERVER_PROPERTIES, true, "SQL Server: encrypt=true and trustServerCertificate=false", List.of("encrypt", "trustServerCertificate"),
                Set.of("databaseName", "database", "serverCertificate",
                        "trustStore", "trustStoreType", "sslProtocol", "clientCertificate", "columnEncryptionSetting",
                        "applicationName", "applicationIntent", "loginTimeout", "socketTimeout",
                        "lockTimeout", "queryTimeout", "cancelQueryTimeout",
                        "sendStringParametersAsUnicode", "sendTimeAsDatetime", "selectMethod",
                        "responseBuffering", "packetSize", "useBulkCopyForBatchInsert",
                        "workstationID")) {
            @Override
            boolean holdsIn(DatabaseUrl url) {
                String encrypt = url.value("encrypt");
                if (OptionValue.STRICT.inAnyCase(encrypt)) {
                    return true;
                }
                return (OptionValue.TRUE.inAnyCase(encrypt) || OptionValue.MANDATORY.inAnyCase(encrypt)) && OptionValue.FALSE.inAnyCase(url.value("trustservercertificate"));
            }

            @Override
            void requireValue(String name, String value, boolean strict) {
                switch (name) {
                    case "servercertificate", "truststore", "clientcertificate" -> requireLocalFilePath(name, value, false, false);
                    case "sslprotocol" -> requireSingleTlsVersion(name, value);
                    default -> { }
                }
            }
        },
        // https://www.ibm.com/docs/en/db2-for-zos/12.0.0?topic=pdsdjs-common-data-server-driver-jdbc-sqlj-properties-db2-db2-zos-servers (sslClientHostnameValidation);
        // https://www.ibm.com/docs/en/db2/12.1.x (sslConnection, "Configuring connections under the IBM Data Server Driver for JDBC and SQLJ to use TLS")
        DB2(UrlForm.DB2_PROPERTIES, false, "Db2: sslConnection=true and sslClientHostnameValidation=BASIC", List.of("sslConnection", "sslClientHostnameValidation"),
                Set.of("sslTrustStoreLocation", "sslTrustStoreType", "sslCertLocation",
                        "sslKeyStoreLocation", "sslKeyStoreType", "sslVersion", "sslCipherSuites",
                        "currentSchema", "currentFunctionPath", "clientProgramName", "clientApplicationInformation",
                        "loginTimeout", "blockingReadConnectionTimeout", "commandTimeout",
                        "timerLevelForQueryTimeOut", "keepAliveTimeOut",
                        "retrieveMessagesFromServerOnGetMessage", "progressiveStreaming",
                        "fullyMaterializeLobData", "allowNextOnExhaustedResultSet",
                        "useJDBC4ColumnNameAndLabelSemantics", "deferPrepares")) {
            @Override
            boolean holdsIn(DatabaseUrl url) {
                return OptionValue.TRUE.exactly(url.value("sslConnection")) && OptionValue.BASIC.exactly(url.value("sslClientHostnameValidation"));
            }

            @Override
            void requireValue(String name, String value, boolean strict) {
                switch (name) {
                    case "sslTrustStoreLocation", "sslCertLocation", "sslKeyStoreLocation" -> requireLocalFilePath(name, value, false, false);
                    case "sslVersion" -> requireTlsVersions(name, value);
                    case "sslCipherSuites" -> requireStrongCipherSuites(name, value);
                    default -> { }
                }
            }
        };

        private final UrlForm form;
        /** Whether the driver reads the names of its options in any case. */
        private final boolean foldsNames;
        private final String advice;
        /** The options that ask for the verification; the first of them is the one that asks for TLS. */
        private final List<String> verifyingOptions;
        /** The additional explicitly allowed options (safe TLS companions and documented non-security tuning options). */
        private final Set<String> allowedOptions;

        Set<String> allowedOptions() {
            return allowedOptions;
        }

        static ServerVerification of(DatabaseProduct product) {
            return switch (product) {
                case POSTGRESQL -> POSTGRESQL;
                case MARIADB -> MARIADB;
                case MYSQL -> MYSQL;
                case ORACLE -> ORACLE;
                case SQLSERVER -> SQLSERVER;
                case DB2 -> DB2;
                case H2 -> throw new DatabaseException(DatabaseFailure.UNSUPPORTED_DATABASE_PRODUCT, "The JDBC URL names H2, for which there is no rule that verifies a server.");
            };
        }

        /** The options ask for the certificate and the host name to be verified, and name the authority where the driver needs it. */
        abstract boolean holdsIn(DatabaseUrl url);

        /** Refuses a value of an allowed option that this driver would read as something else than a setting. */
        abstract void requireValue(String name, String value, boolean strict);

        /** Whether the URL asks for TLS, in any case of the name: another case than the driver's is refused with the settings. */
        boolean requestedBy(DatabaseUrl url) {
            return url.options().keySet().stream().anyMatch(verifyingOptions.getFirst()::equalsIgnoreCase);
        }

        /**
         * Refuses any option outside this product's explicit allowlist (matched letter for letter where the driver is case-sensitive, or case-insensitively where the driver folds
         * names). This prevents driver-specific transport redirects, class/plugin loaders, local file readers, credential properties, and error-detail overrides from entering the URL.
         */
        void requireAllowedOptions(Set<String> names, DatabaseProduct product) {
            for (String name : names) {
                boolean allowed = Stream.concat(verifyingOptions.stream(), allowedOptions.stream())
                        .anyMatch(option -> foldsNames ? option.equalsIgnoreCase(name) : option.equals(name));
                if (!allowed) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                            "The JDBC URL contains an option that is not allowed for " + product + ": " + name + ".");
                }
            }
        }
    }

    private static final String JDBC_PREFIX = "jdbc:";
    private static final String H2_MEMORY_PREFIX = "jdbc:h2:mem:";
    private static final Pattern H2_NAME = Pattern.compile("[A-Za-z0-9_-]+");
    private static final Set<String> H2_OPTIONS = Set.of("DB_CLOSE_DELAY", "LOCK_TIMEOUT");
    private static final Set<String> ALLOWED_TLS_VERSIONS = Set.of("TLSv1.2", "TLSv1.3");
    private static final Pattern SAFE_CIPHER_NAME = Pattern.compile("^[A-Za-z0-9_-]+$");
    private static final Pattern CIPHER_TOKEN_SPLIT = Pattern.compile("[_-]");
    private static final Set<String> WEAK_CIPHER_TOKENS = Set.of(
            "NULL", "ENULL", "ANULL", "ANON", "ADH", "AECDH", "EXPORT", "EXP", "EXP40", "EXP56",
            "DES", "DES40", "3DES", "RC4", "RC2", "MD5", "IDEA", "SEED", "KRB5", "SRP", "PSK", "SSL", "SHA");

    /**
     * Validates all connection settings, URL grammar, password rules, and TLS verification requirements.
     */
    public DatabaseConnectionConfig {
        requirePolicy(tlsPolicy);
        refused = validateCommon(jdbcUrl, ownerUser, ownerPasswordRef, driverPath, poolSize, refused);
        checkUrl(jdbcUrl, tlsPolicy, refused);
    }

    private static void requirePolicy(@Nullable TlsPolicy tlsPolicy) {
        if (tlsPolicy == null) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The account, its password file and the TLS policy are required.");
        }
    }

    /**
     * Validates all inputs, infers the TLS policy when {@code chosenPolicy} is {@code null}, and returns a verified {@link DatabaseConnectionConfig}.
     */
    static DatabaseConnectionConfig create(@Nullable String jdbcUrl, @Nullable String ownerUser, @Nullable Path ownerPasswordRef,
            @Nullable Path driverPath, @Nullable TlsPolicy chosenPolicy, int poolSize, @Nullable Set<DatabaseProduct> refused) {
        Set<DatabaseProduct> refusedCopy = validateCommon(jdbcUrl, ownerUser, ownerPasswordRef, driverPath, poolSize, refused);
        if (jdbcUrl == null) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL is required.");
        }
        TlsPolicy policy = chosenPolicy != null ? chosenPolicy : inferTlsPolicy(jdbcUrl, refusedCopy);
        return new DatabaseConnectionConfig(jdbcUrl, Objects.requireNonNull(ownerUser), ownerPasswordRef, driverPath, policy, poolSize, refusedCopy);
    }

    /** Whether the URL names a database with a server. One inside this JVM has no server, no account to prove and a driver on the class path. */
    private static boolean isServerDatabase(@Nullable String jdbcUrl) {
        return jdbcUrl == null || !jdbcUrl.startsWith(H2_MEMORY_PREFIX);
    }

    private static Set<DatabaseProduct> validateCommon(@Nullable String jdbcUrl, @Nullable String ownerUser, @Nullable Path ownerPasswordRef,
            @Nullable Path driverPath, int poolSize, @Nullable Set<DatabaseProduct> refused) {
        if (ownerUser == null || ownerPasswordRef == null && isServerDatabase(jdbcUrl)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The account, its password file and the TLS policy are required.");
        }
        if (driverPath == null && isServerDatabase(jdbcUrl)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC driver (a jar or a folder of jars) is required: no database driver is shipped.");
        }
        if (poolSize < 1) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The pool size is at least 1.");
        }
        if (refused == null) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The set of refused products is required (empty to refuse none).");
        }
        return Set.copyOf(refused);
    }

    private static TlsPolicy inferTlsPolicy(String jdbcUrl, Set<DatabaseProduct> refused) {
        verifyProduct(jdbcUrl, refused);
        return asksForTls(jdbcUrl) ? TlsPolicy.VERIFY_FULL : TlsPolicy.LOOPBACK_PLAINTEXT;
    }

    private static DatabaseProduct verifyProduct(String url, Set<DatabaseProduct> refused) {
        if (!url.startsWith(JDBC_PREFIX)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL does not start with jdbc:.");
        }
        // The product the URL names, as Spring Boot reads it; one this library has no SQL for is refused here.
        DatabaseProduct product = DatabaseProduct.ofJdbcUrl(url);
        if (refused.contains(product)) {
            throw new DatabaseException(DatabaseFailure.DATABASE_PRODUCT_REFUSED, "The JDBC URL names " + product + ", which is not accepted as the database here.");
        }
        return product;
    }

    /**
     * True when the URL asks for TLS ({@code sslmode} and its like among its options, or Oracle's {@code tcps}): the settings then are held to the full verification rule, on a
     * loopback address too.
     */
    static boolean asksForTls(@Nullable String jdbcUrl) {
        if (jdbcUrl == null || !jdbcUrl.startsWith(JDBC_PREFIX)) {
            return false;
        }
        DatabaseProduct product = DatabaseProduct.ofJdbcUrl(jdbcUrl);
        if (product == DatabaseProduct.H2) {
            return false;
        }
        if (containsIsoControl(jdbcUrl)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not contain control characters.");
        }
        if (jdbcUrl.indexOf('#') >= 0) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not contain a fragment (#).");
        }
        ServerVerification verification = ServerVerification.of(product);
        return verification.requestedBy(verification.form.read(jdbcUrl));
    }

    static void checkUrl(@Nullable String url, TlsPolicy policy, Set<DatabaseProduct> refused) {
        checkUrl(url, new Properties(), policy, refused);
    }

    /** The same rules for the options of the URL and those given beside it as connection properties. */
    static void checkUrl(@Nullable String url, Properties extra, TlsPolicy policy, Set<DatabaseProduct> refused) {
        if (url == null) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL is required.");
        }
        DatabaseProduct product = verifyProduct(url, refused);
        if (product == DatabaseProduct.H2) {
            checkMemoryUrl(url, extra, policy);
            return;
        }
        ServerVerification verification = ServerVerification.of(product);
        // Before the URL is split: the forms that carry a password differ per product (Db2 ':password=x;', Oracle 'user/secret@'), so the one judgment of JdbcUrlPassword reads the whole text.
        if (JdbcUrlPassword.carriedBy(url)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL carries no password.");
        }
        if (containsIsoControl(url)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not contain control characters.");
        }
        if (url.indexOf('#') >= 0) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not contain a fragment (#).");
        }
        DatabaseUrl parts = withProperties(verification.form.read(url), extra, verification.foldsNames);
        if (parts.options().keySet().stream().anyMatch(option -> JdbcUrlPassword.carriedBy("?" + option + "=x"))) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL carries no password.");
        }
        if (parts.userInfo() != null) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL carries no user information: the account is ownerUser.");
        }
        verification.requireAllowedOptions(parts.options().keySet(), product);
        boolean strict = policy == TlsPolicy.VERIFY_FULL || !isLoopbackHost(parts.host());
        validateOptionValues(parts, verification, strict);
        if (strict && !(policy == TlsPolicy.VERIFY_FULL && verification.holdsIn(parts))) {
            throw new DatabaseException(DatabaseFailure.REMOTE_DB_TLS_NOT_VERIFIED, "A database that is not an IP-literal loopback address needs its server verified by the driver's own options ("
                    + Arrays.stream(ServerVerification.values()).map(rule -> rule.advice).collect(Collectors.joining("; ")) + ").");
        }
    }

    private static void validateOptionValues(DatabaseUrl url, ServerVerification verification, boolean strict) {
        for (Map.Entry<String, String> entry : url.options().entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            if (containsControlOrEncodedControl(value)) {
                throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                        "The JDBC URL option " + name + " must not contain control characters.");
            }
            verification.requireValue(name, value, strict);
        }
    }

    /**
     * The options of the URL and of the connection properties as one set. A name in both is refused: which of the two a driver takes differs by driver, so neither could be
     * judged.
     */
    private static DatabaseUrl withProperties(DatabaseUrl url, Properties extra, boolean foldsNames) {
        if (extra.isEmpty()) {
            return url;
        }
        Map<String, String> options = new LinkedHashMap<>(url.options());
        Set<String> names = new HashSet<>();
        options.keySet().forEach(name -> names.add(name.toLowerCase(Locale.ROOT)));
        extra.forEach((name, value) -> {
            if (!(name instanceof String key) || !(value instanceof String text)) {
                throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The connection properties are texts under text names.");
            }
            if (!names.add(key.toLowerCase(Locale.ROOT))) {
                throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The option " + key + " is given twice, in the JDBC URL or the connection properties.");
            }
            options.put(foldsNames ? key.toLowerCase(Locale.ROOT) : key, text);
        });
        return new DatabaseUrl(url.host(), url.userInfo(), url.transport(), options);
    }

    private static void checkMemoryUrl(String url, Properties extra, TlsPolicy policy) {
        if (isServerDatabase(url)) {
            throw new DatabaseException(DatabaseFailure.UNSUPPORTED_DATABASE_PRODUCT,
                    "H2 is taken only as a named in-memory database (jdbc:h2:mem:<name>): it has no options that verify a server, and a file database is not one this library serves.");
        }
        if (policy != TlsPolicy.LOOPBACK_PLAINTEXT) {
            throw new DatabaseException(DatabaseFailure.REMOTE_DB_TLS_NOT_VERIFIED, "An H2 memory database has no server whose certificate could be verified.");
        }
        if (JdbcUrlPassword.carriedBy(url)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL carries no password.");
        }
        if (containsIsoControl(url) || url.indexOf('\\') >= 0) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL of an H2 memory database must not contain control characters or backslashes.");
        }
        String[] parts = url.substring(H2_MEMORY_PREFIX.length()).split(";", -1);
        if (!H2_NAME.matcher(parts[0]).matches()) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                    "An H2 memory database needs a name of letters, digits, underscores and hyphens: without one every connection has a database of its own.");
        }
        Set<String> names = new HashSet<>();
        Stream<String> inUrl = Arrays.stream(parts).skip(1).filter(part -> !part.isEmpty()).map(part -> part.split("=", 2)[0]);
        Stream.concat(inUrl, extra.keySet().stream().map(String::valueOf)).forEach(name -> {
            // H2 reads the names of its settings in any case.
            String folded = name.toUpperCase(Locale.ROOT);
            if (!H2_OPTIONS.contains(folded) || !names.add(folded)) {
                throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The option of an H2 memory database is not allowed or given twice: " + name + ".");
            }
        });
    }

    private static void requireLocalFilePath(String name, String value, boolean allowSystemKeyword, boolean rejectDescriptorSyntax) {
        String trimmed = value.strip();
        if (trimmed.isEmpty() || !value.equals(trimmed)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                    "The JDBC URL option " + name + " must be a local file path.");
        }
        if (allowSystemKeyword && "system".equals(value)) {
            return;
        }
        if (trimmed.contains("-----")
                || trimmed.startsWith("\\\\") || trimmed.startsWith("//")
                || trimmed.startsWith("\\/") || trimmed.startsWith("/\\")) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                    "The JDBC URL option " + name + " must be a local file path.");
        }
        if (rejectDescriptorSyntax && (trimmed.indexOf('(') >= 0 || trimmed.indexOf(')') >= 0
                || trimmed.toUpperCase(Locale.ROOT).contains("METHOD="))) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                    "The JDBC URL option " + name + " must be a local directory path.");
        }
        if (containsUriSchemeColon(trimmed)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                    "The JDBC URL option " + name + " must be a local file path, not a URI.");
        }
    }

    private static boolean containsUriSchemeColon(String trimmed) {
        boolean windowsDrive = trimmed.length() >= 3
                && isAsciiLetter(trimmed.charAt(0))
                && trimmed.charAt(1) == ':'
                && (trimmed.charAt(2) == '/' || trimmed.charAt(2) == '\\');
        int colon = windowsDrive ? trimmed.indexOf(':', 2) : trimmed.indexOf(':');
        return colon >= 0;
    }

    private static void requireFileUrl(String name, String value) {
        String trimmed = value.strip();
        if (trimmed.isEmpty() || !value.equals(trimmed)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                    "The JDBC URL option " + name + " must be a local file: URL.");
        }
        URI parsed = parseFileUri(name, trimmed);
        String path = parsed.getPath();
        if (parsed.isOpaque()
                || !"file".equalsIgnoreCase(parsed.getScheme())
                || parsed.getRawAuthority() != null
                || parsed.getRawQuery() != null
                || parsed.getRawFragment() != null
                || path == null
                || path.isBlank()
                || path.startsWith("//")
                || path.startsWith("/\\")
                || path.startsWith("\\")) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                    "The JDBC URL option " + name + " must be a local file: URL without a host, query, or fragment.");
        }
    }

    private static URI parseFileUri(String name, String trimmed) {
        try {
            return new URI(trimmed);
        } catch (URISyntaxException invalid) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                    "The JDBC URL option " + name + " must be a valid local file: URL.", invalid);
        }
    }

    private static void requireTlsVersions(String name, String value) {
        String[] tokens = value.split(",", -1);
        for (String token : tokens) {
            String trimmed = token.strip();
            if (!ALLOWED_TLS_VERSIONS.contains(trimmed)) {
                throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                        "The JDBC URL option " + name + " allows only TLSv1.2 and TLSv1.3.");
            }
        }
    }

    private static void requireSingleTlsVersion(String name, String value) {
        if (!ALLOWED_TLS_VERSIONS.contains(value.strip())) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                    "The JDBC URL option " + name + " allows only TLSv1.2 or TLSv1.3.");
        }
    }

    private static void requireStrongCipherSuites(String name, String value) {
        String[] suites = value.split(",", -1);
        for (String suite : suites) {
            String trimmed = suite.strip();
            if (!SAFE_CIPHER_NAME.matcher(trimmed).matches()) {
                throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                        "The JDBC URL option " + name + " contains an invalid cipher suite name.");
            }
            for (String token : CIPHER_TOKEN_SPLIT.split(trimmed.toUpperCase(Locale.ROOT))) {
                if (WEAK_CIPHER_TOKENS.contains(token)) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG,
                            "The JDBC URL option " + name + " contains a weak cipher suite: " + trimmed + ".");
                }
            }
        }
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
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

    private static boolean containsControlOrEncodedControl(String value) {
        if (containsIsoControl(value)) {
            return true;
        }
        int length = value.length();
        for (int i = 0; i + 2 < length; i++) {
            if (value.charAt(i) != '%') {
                continue;
            }
            int byteValue = hexByte(value, i + 1);
            if (byteValue < 0) {
                continue;
            }
            if (byteValue <= 0x1F || byteValue == 0x7F) {
                return true;
            }
            if (byteValue == 0xC2 && i + 5 < length && value.charAt(i + 3) == '%') {
                int low = hexByte(value, i + 4);
                if (low >= 0x80 && low <= 0x9F) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int hexByte(String text, int offset) {
        int hi = Character.digit(text.charAt(offset), 16);
        int lo = Character.digit(text.charAt(offset + 1), 16);
        return hi >= 0 && lo >= 0 ? (hi << 4) | lo : -1;
    }

    /**
     * True only for an IP literal: 127.0.0.0/8 or ::1. A name, localhost included, is not loopback: what it resolves to is
     * not the host string's to decide.
     *
     * @param host the host string to test
     * @return {@code true} only when {@code host} is a loopback IP literal
     */
    public static boolean isLoopbackHost(String host) {
        try {
            // JDK 22+: parses an IP address literal and never asks a name service (a host name throws instead).
            return InetAddress.ofLiteral(host).isLoopbackAddress();
        } catch (IllegalArgumentException notALiteral) {
            LOG.debug("The host is not an IP address literal, so it is not loopback: {}", host, notALiteral);
            return false;
        }
    }
}
