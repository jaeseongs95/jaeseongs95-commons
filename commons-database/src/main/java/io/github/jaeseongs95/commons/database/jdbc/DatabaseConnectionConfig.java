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
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;

import io.github.jaeseongs95.commons.database.JdbcUrlPassword;
import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;

/**
 * Everything an application needs to reach its database, whoever prepared it. The application connects as one account, the one that owns the schemas ({@code ownerUser}); it runs the
 * migrations and the application statements alike. The URL is the user's and so is the driver ({@code driverPath}, a jar or a folder of jars, see {@link JdbcDrivers}): this class names
 * no DBMS and no driver class. The URL never carries a password: the account has a user and a file that holds its password.
 *
 * <p>The database the URL names must be one this library has SQL for ({@link DatabaseProduct}) and none the caller refuses ({@code refused}, for example a product the
 * application keeps for another purpose: {@code DATABASE_PRODUCT_REFUSED}). H2 has no options that verify a server, so these settings have no rule for it: an H2 URL that
 * the caller does not refuse is still {@code UNSUPPORTED_DATABASE_PRODUCT}. A URL of another form is refused here, at the settings, and not by a failing statement later.
 *
 * <p>The TLS rule is checked here so no provider can skip it: only an IP literal in 127.0.0.0/8 or ::1 may be plain text; a name (localhost included) or any other address needs
 * the server verified, by the options the database's own driver has for it ({@code ServerVerification}, one constant for each product of {@link DatabaseProduct} but H2).
 *
 * @param jdbcUrl the user's JDBC URL in the form its driver documents, with one host and one database ({@code UrlForm})
 * @param ownerUser the one account of the application
 * @param ownerPasswordRef the file whose first line is that account's password
 * @param driverPath the user's JDBC driver: a jar, or a folder of jars
 * @param tlsPolicy how the connection is protected ({@link TlsPolicy})
 * @param poolSize the fixed size of the connection pool, at least 1
 * @param refused the products the application does not take as this database; empty to refuse none
 */
@Slf4j
public record DatabaseConnectionConfig(String jdbcUrl, String ownerUser, Path ownerPasswordRef, Path driverPath, TlsPolicy tlsPolicy, int poolSize, Set<DatabaseProduct> refused) {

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
                requireOneDatabase(uri, uri.getPath());
                return new DatabaseUrl(uri.getHost(), uri.getUserInfo(), uri.getScheme(), queryOptions(uri.getRawQuery()));
            }
        },
        /**
         * The thin driver's Easy Connect Plus form, {@code jdbc:oracle:thin:@[tcp:|tcps:]//host[:port]/service[?name=value&...]} (Oracle Net, "Easy Connect Plus"). A connect
         * descriptor or a TNS name has no one host that could be judged. The names are not case-sensitive.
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
                requireOneDatabase(uri, uri.getPath());
                String query = uri.getRawQuery();
                Map<String, String> options = pairs(query == null ? new String[0] : query.split("&"), true);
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
                requireOneDatabase(uri, colon < 0 ? path : path.substring(0, colon));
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
                String key = at < 0 ? pair : pair.substring(0, at);
                String value = at < 0 ? "" : pair.substring(at + 1);
                if (key.indexOf('%') >= 0) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not percent-encode option names: " + key + ".");
                }
                if (!seenFolded.add(key.toLowerCase(Locale.ROOT))) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL names an option twice: " + key + ".");
                }
                try {
                    options.put(key, URLDecoder.decode(value, StandardCharsets.UTF_8));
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
    }

    /**
     * The connection options with which a product's driver verifies the server's certificate and its host name. There is one constant for each database product but H2, and
     * {@link #of} has no default, so a product added to {@link DatabaseProduct} does not compile without its rule.
     */
    @RequiredArgsConstructor
    private enum ServerVerification {
        // https://jdbc.postgresql.org/documentation/use/#connection-parameters (sslmode, sslrootcert)
        POSTGRESQL(UrlForm.QUERY, false, "PostgreSQL: sslmode=verify-full and sslrootcert", List.of("sslmode", "sslrootcert"),
                Set.of("sslcert", "sslkey", "sslNegotiation", "sslResponseTimeout"),
                List.of("host", "port", "dbname", "PGHOST", "PGPORT", "PGDBNAME", "PGHOSTADDR", "service", "servicefile",
                        "socketFactory", "socketFactoryArg", "localSocketAddress", "loadBalanceHosts",
                        "authenticationPluginClassName", "classLoaderStrategy", "connectExecutor", "connectExecutorArg",
                        "xmlFactoryFactory", "loggerFile", "loggerLevel", "jaasApplicationName", "jaasLogin",
                        "gsslib", "gssEncMode", "sspiServiceClass", "kerberosServerName", "requireAuth"),
                List.of()) {
            @Override
            boolean holdsIn(DatabaseUrl url) {
                return OptionValue.VERIFY_FULL.exactly(url.value("sslmode")) && !url.value("sslrootcert").isBlank();
            }
        },
        // https://mariadb.com/docs/connectors/mariadb-connector-j/about-mariadb-connector-j (sslMode)
        MARIADB(UrlForm.QUERY, false, "MariaDB: sslMode=verify-full", List.of("sslMode"),
                Set.of("serverSslCert", "enabledSslProtocolSuites", "enabledSslCipherSuites"),
                List.of("host", "port", "dbname", "localSocket", "localSocketAddress", "pipe", "socketFactory",
                        "socksProxyHost", "socksProxyPort",
                        "trustStore", "trustStorePassword", "trustStoreType", "keyStore", "keyStorePassword", "keyStoreType", "keyPassword",
                        "fallbackToSystemTrustStore", "fallbackToSystemKeyStore", "deferCertificateValidation",
                        "allowLocalInfile", "allowPublicKeyRetrieval", "credentialType", "restrictedAuth", "initSql", "serverRsaPublicKeyFile"),
                List.of()) {
            @Override
            boolean holdsIn(DatabaseUrl url) {
                return OptionValue.VERIFY_FULL.exactly(url.value("sslMode"));
            }

            @Override
            List<String> tlsWords() {
                return Stream.concat(super.tlsWords().stream(), Stream.of("trust", "keystore", "keypassword")).toList();
            }
        },
        // https://dev.mysql.com/doc/connector-j/en/connector-j-connp-props-security.html (sslMode)
        MYSQL(UrlForm.QUERY, false, "MySQL: sslMode=VERIFY_IDENTITY", List.of("sslMode"), Set.of("tlsVersions", "tlsCiphersuites", "trustCertificateKeyStoreUrl",
                "trustCertificateKeyStoreType", "clientCertificateKeyStoreUrl", "clientCertificateKeyStoreType"),
                List.of("host", "port", "dbname", "address", "path", "socketFactory", "localSocketAddress",
                        "socksProxyHost", "socksProxyPort", "socksProxyRemoteDns", "propertiesTransform", "dnsSrv",
                        "namedPipe", "pipe", "ldapServerHostname",
                        "trustManagerFactoryProvider", "keyManagerFactoryProvider", "keyStoreProvider",
                        "fallbackToSystemTrustStore", "fallbackToSystemKeyStore", "sslContextProvider",
                        "allowLoadLocalInfile", "allowLoadLocalInfileInPath", "allowUrlInLocalInfile", "allowPublicKeyRetrieval",
                        "queryInterceptors", "exceptionInterceptors", "connectionLifecycleInterceptors",
                        "authenticationPlugins", "defaultAuthenticationPlugin", "disabledAuthenticationPlugins",
                        "authenticationOpenidConnectCallbackHandler", "authenticationWebAuthnCallbackHandler",
                        "clientInfoProvider", "logger", "profilerEventHandler", "queryInfoCacheFactory",
                        "serverConfigCacheFactory", "serverRSAPublicKeyFile", "ociConfigFile", "ociConfigProfile",
                        "idTokenFile", "autoGenerateTestcaseScript"),
                List.of("xdevapi.")) {
            @Override
            boolean holdsIn(DatabaseUrl url) {
                return OptionValue.VERIFY_IDENTITY.exactly(url.value("sslMode"));
            }

            @Override
            List<String> tlsWords() {
                return Stream.concat(super.tlsWords().stream(), Stream.of("trust", "keystore", "keymanager")).toList();
            }
        },
        // https://download.oracle.com/ocomdocs/global/Oracle-Net-Easy-Connect-Plus.pdf (tcps, SSL_SERVER_DN_MATCH: ON or OFF, the host is matched against the certificate)
        ORACLE(UrlForm.ORACLE_EASY_CONNECT, true, "Oracle: tcps://host:port/service and ssl_server_dn_match=on", List.of("ssl_server_dn_match"),
                Set.of("ssl_server_cert_dn", "wallet_location"),
                List.of("host", "port", "https_proxy", "https_proxy_port",
                        "oracle.net.httpsProxyHost", "oracle.net.httpsProxyPort",
                        "oracle.net.socksProxyHost", "oracle.net.socksProxyPort",
                        "oracle.net.proxyRemoteDNS", "oracle.net.socksRemoteDNS",
                        "tns_admin", "oracle.net.tns_admin", "socketFactory",
                        "oracle.jdbc.localhostName", "oracle.jdbc.thinForceDNSLoadBalancing", "oracle.net.profile",
                        "oracle.net.allow_weak_crypto", "allow_weak_crypto", "oracle.net.eztls",
                        "oracle.jdbc.config.file", "oracle.jdbc.configurationProviders", "oracle.jdbc.enableProviderOverride",
                        "oracle.jdbc.ociConfigFile", "oracle.jdbc.ociIamUrl", "oracle.jdbc.ociProfile",
                        "oracle.jdbc.tokenAuthentication", "oracle.jdbc.tokenLocation", "oracle.jdbc.accessToken",
                        "oracle.jdbc.azureCredentials", "oracle.jdbc.sqlErrorTranslationFile", "oracle.jdbc.sqlTranslationProfile",
                        "oracle.jdbc.DRCPPLSQLCallback", "oracle.jdbc.diagnostic.enableLogging", "oracle.jdbc.diagnostic.loggerName",
                        "oracle.jdbc.diagnostic.writeLogsToDiagnoseFirstFailure",
                        "oracle.net.KerberosJaasLoginModule", "oracle.net.kerberos5_cc_name",
                        "oracle.net.authentication_services", "oracle.net.external_authentication",
                        "oracle.net.crypto_checksum_client", "oracle.net.crypto_checksum_types_client", "oracle.net.crypto_seed",
                        "oracle.jdbc.allowedLogonVersion", "oracle.net.websocketUser", "oracle.net.websocketPassword",
                        "internal_logon", "prelim_auth"),
                List.of("oracle.net.ldap.", "oracle.jdbc.provider.", "javax.net.ssl.")) {
            @Override
            boolean holdsIn(DatabaseUrl url) {
                return OptionValue.TCPS.inAnyCase(url.transport()) && OptionValue.ON.inAnyCase(url.value("ssl_server_dn_match"));
            }

            @Override
            List<String> tlsWords() {
                return Stream.concat(super.tlsWords().stream(), Stream.of("wallet", "trust", "keystore", "keymanager")).toList();
            }

            @Override
            boolean requestedBy(DatabaseUrl url) {
                return OptionValue.TCPS.inAnyCase(url.transport()) || super.requestedBy(url);
            }
        },
        // https://learn.microsoft.com/en-us/sql/connect/jdbc/setting-the-connection-properties (encrypt, trustServerCertificate; strict always verifies)
        SQLSERVER(UrlForm.SQLSERVER_PROPERTIES, true, "SQL Server: encrypt=true and trustServerCertificate=false", List.of("encrypt", "trustServerCertificate"),
                Set.of("hostNameInCertificate", "serverCertificate", "trustStore", "trustStoreType", "sslProtocol", "clientCertificate", "columnEncryptionSetting"),
                List.of("serverName", "server", "portNumber", "port", "failoverPartner", "multiSubnetFailover",
                        "socketFactoryClass", "socketFactoryConstructorArg", "socketFactory",
                        "accessTokenCallback", "accessTokenCallbackClass",
                        "enclaveAttestationUrl", "enclaveAttestationProtocol",
                        "trustManagerClass", "trustManagerConstructorArg",
                        "jaasConfigurationName", "useDefaultJaasConfig", "useDefaultGSSCredential",
                        "integratedSecurity", "authentication", "authenticationScheme",
                        "keyStoreAuthentication", "keyStoreLocation", "keyStorePrincipalId", "keyStoreSecret",
                        "keyVaultProviderClientId", "keyVaultProviderClientKey",
                        "AADSecurePrincipalId", "AADSecurePrincipalSecret",
                        "clientKey", "clientKeyPassword", "serverSpn"),
                List.of()) {
            @Override
            boolean holdsIn(DatabaseUrl url) {
                String encrypt = url.value("encrypt");
                if (OptionValue.STRICT.inAnyCase(encrypt)) {
                    return true;
                }
                return (OptionValue.TRUE.inAnyCase(encrypt) || OptionValue.MANDATORY.inAnyCase(encrypt)) && OptionValue.FALSE.inAnyCase(url.value("trustservercertificate"));
            }

            @Override
            List<String> tlsWords() {
                return Stream.concat(super.tlsWords().stream(), Stream.of("trust", "encrypt")).toList();
            }
        },
        // https://www.ibm.com/docs/en/db2-for-zos/12.0.0?topic=pdsdjs-common-data-server-driver-jdbc-sqlj-properties-db2-db2-zos-servers (sslClientHostnameValidation);
        // https://www.ibm.com/docs/en/db2/12.1.x (sslConnection, "Configuring connections under the IBM Data Server Driver for JDBC and SQLJ to use TLS")
        DB2(UrlForm.DB2_PROPERTIES, false, "Db2: sslConnection=true and sslClientHostnameValidation=BASIC", List.of("sslConnection", "sslClientHostnameValidation"),
                Set.of("sslTrustStoreLocation", "sslTrustStoreType", "sslCertLocation", "sslKeyStoreLocation", "sslKeyStoreType", "sslVersion", "sslCipherSuites"),
                List.of("serverName", "portNumber", "databaseName", "clientRerouteAlternateServerName", "clientRerouteAlternatePortNumber",
                        "clientRerouteServerList", "clientRerouteServerListJNDIName", "clientRerouteServerListJNDIContext",
                        "clientRerouteServerListJNDIContextFactory", "alternateGroupServerName", "alternateGroupPortNumber",
                        "socketFactory", "enableClientAffinitiesList", "enableSeamlessFailover",
                        "monitorServerName", "monitorPort",
                        "plugin", "pluginClassName", "pluginName", "appTokenGen", "appTokenGenClassName",
                        "accessToken", "accessTokenType", "apiKey", "securityMechanism", "retryWithAlternativeSecurityMechanism",
                        "encryptionAlgorithm", "kerberosServerPrincipal", "gSSCredential",
                        "traceFile", "traceFileAppend", "traceFileCount", "traceFileSize",
                        "sqljEnableClassLoaderSpecificProfiles", "pLOAD_LO_PATH", "dBPATH"),
                List.of()) {
            @Override
            boolean holdsIn(DatabaseUrl url) {
                return OptionValue.TRUE.exactly(url.value("sslConnection")) && OptionValue.BASIC.exactly(url.value("sslClientHostnameValidation"));
            }
        };

        /** What the name of an option about TLS has in it, whichever of the products it is of. */
        private static final List<String> TLS_WORDS = List.of("ssl", "tls", "certificate");

        private final UrlForm form;
        /** Whether the driver reads the names of its options in any case. */
        private final boolean foldsNames;
        private final String advice;
        /** The options that ask for the verification; the first of them is the one that asks for TLS. */
        private final List<String> verifyingOptions;
        /** The other options about TLS that leave the verification as {@link #verifyingOptions} say. */
        private final Set<String> harmlessOptions;
        /** Options that redirect transport, load external classes/plugins, read local files, or bypass security checks. */
        private final List<String> blockedOptions;
        /** Case-insensitive option prefixes that redirect transport, override providers, or bypass security checks. */
        private final List<String> blockedPrefixes;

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

        /** The words one of which the name of an option about TLS has, in lower case. */
        List<String> tlsWords() {
            return TLS_WORDS;
        }

        /** Whether the URL asks for TLS, in any case of the name: another case than the driver's is refused with the settings. */
        boolean requestedBy(DatabaseUrl url) {
            return url.options().keySet().stream().anyMatch(verifyingOptions.getFirst()::equalsIgnoreCase);
        }

        boolean hasBlockedOption(DatabaseUrl url) {
            return url.options().keySet().stream().anyMatch(option -> {
                String folded = option.toLowerCase(Locale.ROOT);
                return blockedOptions.stream().anyMatch(option::equalsIgnoreCase)
                        || blockedPrefixes.stream().anyMatch(folded::startsWith);
            });
        }

        /**
         * Refuses an option about TLS that is not one of these names, letter for letter (in any case where the driver does not mind it). A driver leaves out a name it does not
         * know, so {@code sslMode} given to a driver that reads {@code sslmode} asks for nothing, and an option that is not known here may turn the verification off.
         */
        void requireKnownNames(Set<String> names, DatabaseProduct product) {
            for (String name : names) {
                String folded = name.toLowerCase(Locale.ROOT);
                boolean known = Stream.concat(verifyingOptions.stream(), harmlessOptions.stream()).anyMatch(option -> foldsNames ? option.equalsIgnoreCase(name) : option.equals(name));
                if (!known && tlsWords().stream().anyMatch(folded::contains)) {
                    throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL has a TLS option that is not known for " + product + ": " + name + ".");
                }
            }
        }
    }

    private static final String JDBC_PREFIX = "jdbc:";
    private static final List<String> PASSWORD_OPTIONS = List.of("password", "passwd", "pwd", "passfile");

    /**
     * Validates all connection settings, URL grammar, password rules, and TLS verification requirements.
     */
    public DatabaseConnectionConfig {
        requirePolicy(tlsPolicy);
        refused = validateCommon(ownerUser, ownerPasswordRef, driverPath, poolSize, refused);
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
        Set<DatabaseProduct> refusedCopy = validateCommon(ownerUser, ownerPasswordRef, driverPath, poolSize, refused);
        if (jdbcUrl == null) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL is required.");
        }
        TlsPolicy policy = chosenPolicy != null ? chosenPolicy : inferTlsPolicy(jdbcUrl, refusedCopy);
        return new DatabaseConnectionConfig(jdbcUrl, Objects.requireNonNull(ownerUser),
                Objects.requireNonNull(ownerPasswordRef), Objects.requireNonNull(driverPath), policy, poolSize, refusedCopy);
    }

    private static Set<DatabaseProduct> validateCommon(@Nullable String ownerUser, @Nullable Path ownerPasswordRef,
            @Nullable Path driverPath, int poolSize, @Nullable Set<DatabaseProduct> refused) {
        if (ownerUser == null || ownerPasswordRef == null) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The account, its password file and the TLS policy are required.");
        }
        if (driverPath == null) {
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
        if (jdbcUrl.indexOf('#') >= 0) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not contain a fragment (#).");
        }
        ServerVerification verification = ServerVerification.of(product);
        return verification.requestedBy(verification.form.read(jdbcUrl));
    }

    private static void checkUrl(@Nullable String url, TlsPolicy policy, Set<DatabaseProduct> refused) {
        if (url == null) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL is required.");
        }
        DatabaseProduct product = verifyProduct(url, refused);
        ServerVerification verification = ServerVerification.of(product);
        // Before the URL is split: the forms that carry a password differ per product (Db2 ':password=x;', Oracle 'user/secret@'), so the one judgment of JdbcUrlPassword reads the whole text.
        if (JdbcUrlPassword.carriedBy(url)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL carries no password.");
        }
        if (url.indexOf('#') >= 0) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL must not contain a fragment (#).");
        }
        DatabaseUrl parts = verification.form.read(url);
        if (parts.options().keySet().stream().anyMatch(option -> PASSWORD_OPTIONS.stream().anyMatch(option::equalsIgnoreCase))) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL carries no password.");
        }
        if (verification.hasBlockedOption(parts)) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL contains a disallowed connection option.");
        }
        if (parts.userInfo() != null) {
            throw new DatabaseException(DatabaseFailure.INVALID_DATABASE_CONFIG, "The JDBC URL carries no user information: the account is ownerUser.");
        }
        verification.requireKnownNames(parts.options().keySet(), product);
        boolean strict = policy == TlsPolicy.VERIFY_FULL || !isLoopbackHost(parts.host());
        if (strict && !(policy == TlsPolicy.VERIFY_FULL && verification.holdsIn(parts))) {
            throw new DatabaseException(DatabaseFailure.REMOTE_DB_TLS_NOT_VERIFIED, "A database that is not an IP-literal loopback address needs its server verified by the driver's own options ("
                    + Arrays.stream(ServerVerification.values()).map(rule -> rule.advice).collect(Collectors.joining("; ")) + ").");
        }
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
