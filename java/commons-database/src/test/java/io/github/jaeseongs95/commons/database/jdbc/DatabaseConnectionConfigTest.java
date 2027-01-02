// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.jaeseongs95.commons.database.DatabaseProduct;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.jdbc.DatabaseConnectionConfig.TlsPolicy;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The TLS and credential rules of the settings record: enforced where the settings are made, for every database product. */
@VeridgerKind("SEC")
class DatabaseConnectionConfigTest {
    /** A password file and a driver that do not exist: the record never reads them, it only carries the paths. */
    private static final Path FILE = Path.of("no-such-dir", "unused.credential");
    private static final Path DRIVER = Path.of("no-such-dir", "unused-driver.jar");

    private static final Set<DatabaseProduct> REFUSED = Set.of(DatabaseProduct.H2);

    private static void config(String url, TlsPolicy policy) {
        new DatabaseConnectionConfig(url, "app_owner", FILE, DRIVER, policy, 4, REFUSED);
    }

    /** 127.1 is a literal the JDK reads as 127.0.0.1. */
    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0245")
    @ValueSource(strings = {"127.0.0.1", "127.255.255.254", "127.1.2.3", "[::1]", "127.1"})
    void anIpLiteralLoopbackAddressCountsAsLoopback(String host) {
        assertTrue(DatabaseConnectionConfig.isLoopbackHost(host));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0246")
    @ValueSource(strings = {"localhost", "LOCALHOST", "127.0.0.1.evil.example", "10.0.0.5", "128.0.0.1", "0.0.0.0", "[::2]",
                "999.0.0.1", "db.example.com", "[::ffff:10.0.0.1]", "10.1"})
    void aNameOrAnotherAddressDoesNotCountAsLoopback(String host) {
        assertFalse(DatabaseConnectionConfig.isLoopbackHost(host));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0247")
    void plainTextIsAcceptedForALoopbackAddress() {
        config("jdbc:postgresql://127.0.0.1:5432/app", TlsPolicy.LOOPBACK_PLAINTEXT);
        config("jdbc:postgresql://[::1]:5432/app", TlsPolicy.LOOPBACK_PLAINTEXT);
        config("jdbc:mariadb://127.0.0.1:3306/app", TlsPolicy.LOOPBACK_PLAINTEXT);
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0248")
    @ValueSource(strings = {"jdbc:postgresql://localhost:5432/app", "jdbc:postgresql://10.1.2.3/app",
                "jdbc:postgresql://db.example.com:5432/app?sslmode=disable", "jdbc:mariadb://localhost:3306/app", "jdbc:mariadb://db.example.com:3306/app?sslMode=disable",
                "jdbc:mysql://10.1.2.3:3306/app"})
    void plainTextIsRefusedForAnyOtherHost(String url) {
        assertEquals(DatabaseFailure.REMOTE_DB_TLS_NOT_VERIFIED, assertThrows(DatabaseException.class, () -> config(url, TlsPolicy.LOOPBACK_PLAINTEXT)).code());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0249")
    void anyOtherHostNeedsTheServerVerifiedByTheDriversOwnOption() {
        // PostgreSQL: sslmode=verify-full and a root certificate. MariaDB: sslMode=verify-full. MySQL: sslMode=VERIFY_IDENTITY.
        config("jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=/etc/app/root.crt", TlsPolicy.VERIFY_FULL);
        config("jdbc:postgresql://localhost:5432/app?sslmode=verify-full&sslrootcert=C:/ca/root.crt&ApplicationName=app", TlsPolicy.VERIFY_FULL);
        config("jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full", TlsPolicy.VERIFY_FULL);
        config("jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&serverSslCert=/etc/app/root.crt", TlsPolicy.VERIFY_FULL);
        config("jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY", TlsPolicy.VERIFY_FULL);
        // Asking for verify-full on a loopback address also needs the root certificate (PostgreSQL).
        assertEquals(DatabaseFailure.REMOTE_DB_TLS_NOT_VERIFIED, assertThrows(DatabaseException.class,
                () -> config("jdbc:postgresql://127.0.0.1:5432/app?sslmode=verify-full", TlsPolicy.VERIFY_FULL)).code());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0250")
    @ValueSource(strings = {
                "jdbc:postgresql://db.example.com:5432/app?sslmode=require&sslrootcert=/etc/app/root.crt",
                "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-ca&sslrootcert=/etc/app/root.crt",
                "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full",
                "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=",
                "jdbc:postgresql://db.example.com:5432/app?sslmode=allow&sslrootcert=/etc/app/root.crt",
                "jdbc:postgresql://db.example.com:5432/app?sslmode=VERIFY-FULL&sslrootcert=/etc/app/root.crt",
                "jdbc:postgresql://db.example.com:5432/app?sslmode=&sslrootcert=/etc/app/root.crt",
                "jdbc:postgresql://db.example.com:5432/app",
                "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-ca",
                "jdbc:mariadb://db.example.com:3306/app?sslMode=trust",
                "jdbc:mariadb://db.example.com:3306/app",
                "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_CA",
                "jdbc:mysql://db.example.com:3306/app?sslMode=REQUIRED"})
    void aUrlThatDoesNotHaveTheDriverVerifyTheServerIsRefused(String url) {
        assertEquals(DatabaseFailure.REMOTE_DB_TLS_NOT_VERIFIED, assertThrows(DatabaseException.class, () -> config(url, TlsPolicy.VERIFY_FULL)).code());
    }

    /** A driver leaves out an option it does not know, so a name it spells otherwise, or one that is not known, would leave the server unverified without a word. */
    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0251")
    @ValueSource(strings = {"jdbc:mariadb://db.example.com:3306/app?sslmode=verify-full", "jdbc:postgresql://db.example.com:5432/app?sslMode=verify-full&sslrootcert=/etc/app/root.crt",
            "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=/etc/app/root.crt&sslfactory=org.example.TrustsAll"})
    void aTlsOptionTheDriverOrTheRulesDoNotKnowIsRefused(String url) {
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class, () -> config(url, TlsPolicy.VERIFY_FULL)).code());
    }

    /** The address before the options is the one the TLS rule judges, so no option may name another. */
    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0252")
    @ValueSource(strings = {"host=db.example.com", "PORT=5433", "dbname=other", "PGHOST=db.example.com", "service=remote"})
    void noOptionNamesAnotherAddress(String option) {
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG,
                assertThrows(DatabaseException.class, () -> config("jdbc:postgresql://127.0.0.1:5432/app?" + option, TlsPolicy.LOOPBACK_PLAINTEXT)).code());
    }

    /** One verified remote URL for each database product; a product added without one fails {@link #everyProductHasAVerifiedRemoteUrl}. */
    private static final Map<DatabaseProduct, String> VERIFIED = new EnumMap<>(Map.of(
            DatabaseProduct.POSTGRESQL, "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=/etc/app/root.crt",
            DatabaseProduct.MARIADB, "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full",
            DatabaseProduct.MYSQL, "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY",
            DatabaseProduct.ORACLE, "jdbc:oracle:thin:@tcps://db.example.com:2484/app?ssl_server_dn_match=on",
            DatabaseProduct.SQLSERVER, "jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=true;trustServerCertificate=false",
            DatabaseProduct.DB2, "jdbc:db2://db.example.com:50001/app:sslConnection=true;sslClientHostnameValidation=BASIC;"));

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0253")
    @EnumSource(value = DatabaseProduct.class, names = "H2", mode = EnumSource.Mode.EXCLUDE)
    void everyProductHasAVerifiedRemoteUrl(DatabaseProduct product) {
        config(VERIFIED.get(product), TlsPolicy.VERIFY_FULL);
        assertTrue(DatabaseConnectionConfig.asksForTls(VERIFIED.get(product)));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0254")
    @ValueSource(strings = {"jdbc:postgresql://127.0.0.1:5432/app", "jdbc:mariadb://127.0.0.1:3306/app", "jdbc:mysql://127.0.0.1:3306/app",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app", "jdbc:sqlserver://127.0.0.1:1433;databaseName=app", "jdbc:db2://127.0.0.1:50000/app"})
    void everyProductTakesPlainTextOnALoopbackAddress(String url) {
        config(url, TlsPolicy.LOOPBACK_PLAINTEXT);
        assertFalse(DatabaseConnectionConfig.asksForTls(url));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0255")
    @ValueSource(strings = {
            "jdbc:oracle:thin:@//db.example.com:1521/app",
            "jdbc:oracle:thin:@//db.example.com:2484/app?ssl_server_dn_match=on",
            "jdbc:oracle:thin:@tcps://db.example.com:2484/app",
            "jdbc:oracle:thin:@tcps://db.example.com:2484/app?ssl_server_dn_match=off",
            "jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=true",
            "jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=true;trustServerCertificate=true",
            "jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=false;trustServerCertificate=false",
            "jdbc:db2://db.example.com:50001/app:sslConnection=true;",
            "jdbc:db2://db.example.com:50001/app:sslConnection=true;sslClientHostnameValidation=OFF;"})
    void aUrlOfTheOtherProductsThatDoesNotVerifyTheServerIsRefused(String url) {
        assertEquals(DatabaseFailure.REMOTE_DB_TLS_NOT_VERIFIED, assertThrows(DatabaseException.class, () -> config(url, TlsPolicy.VERIFY_FULL)).code());
    }

    /** Another host among the options, a second value of one option, braces the driver splits otherwise, an unknown TLS option and a connect descriptor. */
    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0256")
    @ValueSource(strings = {
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;serverName=db.example.com",
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;failoverPartner=db.example.com",
            "jdbc:sqlserver://db.example.com;databaseName=app;encrypt=true;trustServerCertificate=false;TrustServerCertificate=true",
            "jdbc:sqlserver://db.example.com;databaseName=app;encrypt=true;trustServerCertificate=false;trustManagerClass=example.Trusting",
            "jdbc:sqlserver://db.example.com;databaseName={app;encrypt=true};trustServerCertificate=false",
            "jdbc:sqlserver://127.0.0.1:1433/app",
            "jdbc:db2://db.example.com:50001/app:sslconnection=true;",
            "jdbc:db2://127.0.0.1:50000/app:clientRerouteAlternateServerName=db.example.com;",
            "jdbc:oracle:thin:@(DESCRIPTION=(ADDRESS=(PROTOCOL=tcps)(HOST=db.example.com)(PORT=2484))(CONNECT_DATA=(SERVICE_NAME=app)))"})
    void aUrlOfTheOtherProductsThatCannotBeJudgedIsRefused(String url) {
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class, () -> config(url, TlsPolicy.VERIFY_FULL)).code());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0257")
    @ValueSource(strings = {"jdbc:postgresql://127.0.0.1:5432/app?password=secret", "jdbc:postgresql://127.0.0.1:5432/app?user=x&passfile=/p",
                "jdbc:postgresql://127.0.0.1:5432/app?%70assword=secret", "jdbc:postgresql://127.0.0.1:5432/app?%ZZ=1",
                "jdbc:mariadb://127.0.0.1:3306/app?user=x&Password=secret", "jdbc:mariadb://app_owner:secret@127.0.0.1:3306/app", "jdbc:db2://127.0.0.1:50000/app:password=secret;",
                "jdbc:oracle:thin:scott/tiger@//127.0.0.1:1521/svc", "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;user=u;password=secret",
                "jdbc:postgresql://127.0.0.1:5432,127.0.0.2:5432/app", "jdbc:postgresql:///app", "postgres://127.0.0.1/app",
                "jdbc:postgresql://127.0.0.1:5432", "jdbc:postgresql://127.0.0.1:5432/", "jdbc:postgresql://127.0.0.1:5432/app/other"})
    void aUrlNeverCarriesAPasswordAndMustBeASingleHostUrl(String url) {
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class, () -> config(url, TlsPolicy.LOOPBACK_PLAINTEXT)).code());
    }

    /** The one database account (the owner) is required with its password file, and the user's driver with them, so no config can lack either. */
    @Test
    @VeridgerCase("CF-TC-SEC-0258")
    void theUrlTheOneAccountItsPasswordFileAndTheDriverAreRequired() {
        String url = "jdbc:postgresql://127.0.0.1:5432/app";
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class,
                () -> new DatabaseConnectionConfig(nullValue(), "app_owner", FILE, DRIVER, TlsPolicy.LOOPBACK_PLAINTEXT, 4, REFUSED)).code());
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class,
                () -> new DatabaseConnectionConfig(url, "app_owner", nullValue(), DRIVER, TlsPolicy.LOOPBACK_PLAINTEXT, 4, REFUSED)).code());
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class,
                () -> new DatabaseConnectionConfig(url, nullValue(), FILE, DRIVER, TlsPolicy.LOOPBACK_PLAINTEXT, 4, REFUSED)).code());
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class,
                () -> new DatabaseConnectionConfig(url, "app_owner", FILE, DRIVER, nullValue(), 4, REFUSED)).code());
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class,
                () -> new DatabaseConnectionConfig(url, "app_owner", FILE, nullValue(), TlsPolicy.LOOPBACK_PLAINTEXT, 4, REFUSED)).code());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0259")
    void thePoolHoldsAtLeastOneConnection() {
        String url = "jdbc:postgresql://127.0.0.1:5432/app";
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class,
                () -> new DatabaseConnectionConfig(url, "app_owner", FILE, DRIVER, TlsPolicy.LOOPBACK_PLAINTEXT, 0, REFUSED)).code());
        assertEquals(1, new DatabaseConnectionConfig(url, "app_owner", FILE, DRIVER, TlsPolicy.LOOPBACK_PLAINTEXT, 1, REFUSED).poolSize());
    }

    /** A product the application refuses is refused by that reason; H2 that is not refused has no rule that verifies a server and stays unsupported. */
    @Test
    @VeridgerCase("CF-TC-SEC-0260")
    void aRefusedProductIsRefusedAndH2WithoutARefusalIsUnsupported() {
        String h2 = "jdbc:h2:tcp://127.0.0.1:9092/app";
        String postgresql = "jdbc:postgresql://127.0.0.1:5432/app";
        assertEquals(DatabaseFailure.DATABASE_PRODUCT_REFUSED, assertThrows(DatabaseException.class, () -> config(h2, TlsPolicy.LOOPBACK_PLAINTEXT)).code());
        assertEquals(DatabaseFailure.DATABASE_PRODUCT_REFUSED, assertThrows(DatabaseException.class,
                () -> new DatabaseConnectionConfig(postgresql, "app_owner", FILE, DRIVER, TlsPolicy.LOOPBACK_PLAINTEXT, 4, Set.of(DatabaseProduct.POSTGRESQL))).code());
        assertEquals(DatabaseFailure.UNSUPPORTED_DATABASE_PRODUCT, assertThrows(DatabaseException.class,
                () -> new DatabaseConnectionConfig(h2, "app_owner", FILE, DRIVER, TlsPolicy.LOOPBACK_PLAINTEXT, 4, Set.of())).code());
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class,
                () -> new DatabaseConnectionConfig(postgresql, "app_owner", FILE, DRIVER, TlsPolicy.LOOPBACK_PLAINTEXT, 4, nullValue())).code());
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0261")
    @ValueSource(strings = {
            "jdbc:postgresql://127.0.0.1:5432/app#frag",
            "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=/ca.pem#sslmode=disable",
            "jdbc:mariadb://127.0.0.1:3306/app#frag",
            "jdbc:mysql://127.0.0.1:3306/app#frag",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app#frag",
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app#frag",
            "jdbc:db2://127.0.0.1:50000/app:user=u;#frag"})
    void aUrlWithAFragmentIsRefused(String url) {
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG,
                assertThrows(DatabaseException.class, () -> config(url, TlsPolicy.LOOPBACK_PLAINTEXT)).code());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0262")
    @ValueSource(strings = {
            "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslmode=disable&sslrootcert=/ca.pem",
            "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&SSLMODE=disable&sslrootcert=/ca.pem",
            "jdbc:postgresql://db.example.com:5432/app?%73slmode=verify-full&sslrootcert=/ca.pem",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&sslmode=disable",
            "jdbc:mysql://db.example.com:3306/app?%73slMode=VERIFY_IDENTITY",
            "jdbc:db2://db.example.com:50001/app:sslConnection=true;SSLCONNECTION=false;sslClientHostnameValidation=BASIC;",
            "jdbc:db2://db.example.com:50001/app:%73slConnection=true;sslClientHostnameValidation=BASIC;",
            "jdbc:oracle:thin:@tcps://db.example.com:2484/app?%73sl_server_dn_match=on",
            "jdbc:sqlserver://db.example.com:1433;databaseName=app;%65ncrypt=true;trustServerCertificate=false"})
    void duplicateAndPercentEncodedOptionNamesAreRefused(String url) {
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG,
                assertThrows(DatabaseException.class, () -> config(url, TlsPolicy.VERIFY_FULL)).code());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0006")
    @ValueSource(strings = {
            "jdbc:postgresql://127.0.0.1:5432/app?socketFactory=org.example.Factory",
            "jdbc:postgresql://127.0.0.1:5432/app?socketFactoryArg=remote",
            "jdbc:postgresql://127.0.0.1:5432/app?PGHOSTADDR=10.0.0.1",
            "jdbc:postgresql://127.0.0.1:5432/app?servicefile=/etc/pg_service.conf",
            "jdbc:postgresql://127.0.0.1:5432/app?authenticationPluginClassName=org.example.Auth",
            "jdbc:postgresql://127.0.0.1:5432/app?loggerFile=/tmp/pg.log",
            "jdbc:postgresql://127.0.0.1:5432/app?localSocketAddress=10.0.0.1",
            "jdbc:postgresql://127.0.0.1:5432/app?logServerErrorDetail=true",
            "jdbc:postgresql://127.0.0.1:5432/app?gssUseDefaultCreds=true",
            "jdbc:postgresql://127.0.0.1:5432/app?useSpnego=true",
            "jdbc:postgresql://127.0.0.1:5432/app?options=-c%20statement_timeout=0",
            "jdbc:postgresql://127.0.0.1:5432/app?replication=database",
            "jdbc:mariadb://127.0.0.1:3306/app?localSocket=/var/run/mysqld.sock",
            "jdbc:mariadb://127.0.0.1:3306/app?pipe=mysql",
            "jdbc:mariadb://127.0.0.1:3306/app?socketFactory=org.example.Factory",
            "jdbc:mariadb://127.0.0.1:3306/app?socksProxyHost=10.0.0.2",
            "jdbc:mariadb://127.0.0.1:3306/app?socksProxyPort=1080",
            "jdbc:mariadb://127.0.0.1:3306/app?trustStore=/tmp/evil.jks",
            "jdbc:mariadb://127.0.0.1:3306/app?keyStore=/tmp/evil.p12",
            "jdbc:mariadb://127.0.0.1:3306/app?allowLocalInfile=true",
            "jdbc:mariadb://127.0.0.1:3306/app?credentialType=AWS-IAM",
            "jdbc:mariadb://127.0.0.1:3306/app?fallbackToSystemTrustStore=true",
            "jdbc:mariadb://127.0.0.1:3306/app?permitRedirect=true",
            "jdbc:mariadb://127.0.0.1:3306/app?database=other",
            "jdbc:mariadb://127.0.0.1:3306/app?dumpQueriesOnException=true",
            "jdbc:mariadb://127.0.0.1:3306/app?includeInnodbStatusInDeadlockExceptions=true",
            "jdbc:mysql://127.0.0.1:3306/app?socketFactory=org.example.Factory",
            "jdbc:mysql://127.0.0.1:3306/app?socksProxyHost=10.0.0.2",
            "jdbc:mysql://127.0.0.1:3306/app?socksProxyPort=1080",
            "jdbc:mysql://127.0.0.1:3306/app?socksProxyRemoteDns=true",
            "jdbc:mysql://127.0.0.1:3306/app?propertiesTransform=org.example.Transform",
            "jdbc:mysql://127.0.0.1:3306/app?dnsSrv=true",
            "jdbc:mysql://127.0.0.1:3306/app?namedPipe=true",
            "jdbc:mysql://127.0.0.1:3306/app?namedPipePath=\\\\.\\pipe\\MySQL",
            "jdbc:mysql://127.0.0.1:3306/app?protocol=pipe",
            "jdbc:mysql://127.0.0.1:3306/app?pipe=\\\\.\\pipe\\MySQL",
            "jdbc:mysql://127.0.0.1:3306/app?trustManagerFactoryProvider=org.example.Provider",
            "jdbc:mysql://127.0.0.1:3306/app?fallbackToSystemTrustStore=true",
            "jdbc:mysql://127.0.0.1:3306/app?allowLoadLocalInfile=true",
            "jdbc:mysql://127.0.0.1:3306/app?allowLoadLocalInfileInPath=/etc",
            "jdbc:mysql://127.0.0.1:3306/app?queryInterceptors=org.example.Interceptor",
            "jdbc:mysql://127.0.0.1:3306/app?exceptionInterceptors=org.example.Interceptor",
            "jdbc:mysql://127.0.0.1:3306/app?authenticationPlugins=org.example.Plugin",
            "jdbc:mysql://127.0.0.1:3306/app?parseInfoCacheFactory=org.example.Cache",
            "jdbc:mysql://127.0.0.1:3306/app?haLoadBalanceStrategy=org.example.Strategy",
            "jdbc:mysql://127.0.0.1:3306/app?loadBalanceExceptionChecker=org.example.Checker",
            "jdbc:mysql://127.0.0.1:3306/app?useConfigs=maxPerformance",
            "jdbc:mysql://127.0.0.1:3306/app?logger=org.example.Logger",
            "jdbc:mysql://127.0.0.1:3306/app?localSocketAddress=10.0.0.1",
            "jdbc:mysql://127.0.0.1:3306/app?xdevapi.ssl-mode=DISABLED",
            "jdbc:mysql://127.0.0.1:3306/app?xdevapiSslMode=DISABLED",
            "jdbc:mysql://127.0.0.1:3306/app?dumpQueriesOnException=true",
            "jdbc:mysql://127.0.0.1:3306/app?includeInnodbStatusInDeadlockExceptions=true",
            "jdbc:mysql://127.0.0.1:3306/app?password1=secret",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?https_proxy=proxy.example.com",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?https_proxy_port=8443",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.socksProxyHost=10.0.0.2",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.socksProxyPort=1080",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.httpsProxyHost=proxy.example.com",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.httpsProxyPort=8443",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.proxyRemoteDNS=true",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.allow_weak_crypto=true",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?tns_admin=/etc/tns",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.tns_admin=/etc/tns",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?socketFactory=org.example.Factory",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.jdbc.provider.tlsConfiguration=evil",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.radius_challenge_response_handler=org.example.Handler",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.jdbc.debugJDWP=127.0.0.1:8000",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?protocol=beq",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?newPassword=secret",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.radius_password=secret",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?clientSecret=secret",
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;socketFactory=org.example.Factory",
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;accessTokenCallbackClass=org.example.Cb",
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;enclaveAttestationUrl=https://evil.example",
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;instanceName=SQLEXPRESS",
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;msiClientId=00000000-0000-0000-0000-000000000000",
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;domain=CORP",
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;realm=EXAMPLE.COM",
            "jdbc:db2://127.0.0.1:50000/app:socketFactory=org.example.Factory;",
            "jdbc:db2://127.0.0.1:50000/app:enableClientAffinitiesList=1;",
            "jdbc:db2://127.0.0.1:50000/app:clientRerouteServerListJNDIContextFactory=org.example.Ctx;",
            "jdbc:db2://127.0.0.1:50000/app:pluginClassName=org.example.Plugin;",
            "jdbc:db2://127.0.0.1:50000/app:traceDirectory=/tmp;",
            "jdbc:db2://127.0.0.1:50000/app:traceLevel=-1;"})
    void socketProxyAndTransformAddressOptionsAreRefusedAcrossAllSixProducts(String url) {
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG,
                assertThrows(DatabaseException.class, () -> config(url, TlsPolicy.LOOPBACK_PLAINTEXT)).code());
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0263")
    @ValueSource(strings = {
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&serverSslCert=http://127.0.0.1/probe",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&serverSslCert=https://evil.example/ca.pem",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&serverSslCert=classpath:ca.pem",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&serverSslCert=file:/etc/ca.pem",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&serverSslCert=-----BEGIN%20CERTIFICATE-----",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&serverSslCert=//attacker/share/ca.pem",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslProtocolSuites=TLSv1.1",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslProtocolSuites=TLSv1,TLSv1.2",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslProtocolSuites=SSLv3",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslCipherSuites=TLS_RSA_WITH_NULL_SHA256",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslCipherSuites=TLS_DH_anon_WITH_AES_128_CBC_SHA",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslCipherSuites=TLS_RSA_WITH_RC4_128_SHA",
            "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&tlsVersions=TLSv1",
            "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&tlsVersions=TLSv1.2,TLSv1.1",
            "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&tlsCiphersuites=TLS_RSA_WITH_3DES_EDE_CBC_SHA",
            "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&tlsCiphersuites=TLS_RSA_EXPORT_WITH_DES40_CBC_SHA",
            "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&trustCertificateKeyStoreUrl=http://127.0.0.1/ca.jks",
            "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&trustCertificateKeyStoreUrl=https://evil.example/ca.jks",
            "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&trustCertificateKeyStoreUrl=jar:file:/tmp/a.jar!/ca.jks",
            "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&trustCertificateKeyStoreUrl=file://attacker/share/ca.jks",
            "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&clientCertificateKeyStoreUrl=file:/etc/c.jks?x=1",
            "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=http://127.0.0.1/ca.crt",
            "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=/etc/ca.crt&sslcert=file:/etc/c.crt",
            "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=/etc/ca.crt&sslkey=//attacker/share/k.key",
            "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=/etc/ca.crt&sslNegotiation=invalid",
            "jdbc:oracle:thin:@tcps://db.example.com:2484/app?ssl_server_dn_match=on&wallet_location=data:text/plain,abc",
            "jdbc:oracle:thin:@tcps://db.example.com:2484/app?ssl_server_dn_match=on&wallet_location=data%3atext/plain,abc",
            "jdbc:oracle:thin:@tcps://db.example.com:2484/app?ssl_server_dn_match=on&wallet_location=%28SOURCE%3D%28METHOD%3DDATA%29%29",
            "jdbc:oracle:thin:@tcps://db.example.com:2484/app?ssl_server_dn_match=on&wallet_location=http://127.0.0.1/wallet",
            "jdbc:oracle:thin:@tcps://db.example.com:2484/app?ssl_server_dn_match=on&wallet_location=(SOURCE=(METHOD=FILE))",
            "jdbc:oracle:thin:@tcps://db.example.com:2484/app?ssl_server_dn_match=on&ssl_server_cert_dn=CN=evil",
            "jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=true;trustServerCertificate=false;trustStorePassword=secret",
            "jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=true;trustServerCertificate=false;hostNameInCertificate=evil.example",
            "jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=true;trustServerCertificate=false;sslProtocol=TLSv1.1",
            "jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=true;trustServerCertificate=false;sslProtocol=TLS",
            "jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=true;trustServerCertificate=false;sslProtocol=TLSv1.2,TLSv1.3",
            "jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=true;trustServerCertificate=false;serverCertificate=http://127.0.0.1/c.cer",
            "jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=true;trustServerCertificate=false;trustStore=\\\\attacker\\share\\ts.jks",
            "jdbc:db2://db.example.com:50001/app:sslConnection=true;sslClientHostnameValidation=BASIC;sslVersion=TLSv1.1;",
            "jdbc:db2://db.example.com:50001/app:sslConnection=true;sslClientHostnameValidation=BASIC;sslVersion=SSLv3;",
            "jdbc:db2://db.example.com:50001/app:sslConnection=true;sslClientHostnameValidation=BASIC;sslCipherSuites=TLS_ECDHE_PSK_WITH_AES_128_CBC_SHA256;",
            "jdbc:db2://db.example.com:50001/app:sslConnection=true;sslClientHostnameValidation=BASIC;sslTrustStoreLocation=http://127.0.0.1/ts.jks;"})
    void unsafeTlsValuesHostVerificationOverridesAndDowngradesAreRefused(String url) {
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG,
                assertThrows(DatabaseException.class, () -> config(url, TlsPolicy.VERIFY_FULL)).code());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0264")
    void validLocalTlsPathsFileUrlsAndModernTlsVersionsAreAccepted() {
        config("jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=system&sslNegotiation=direct", TlsPolicy.VERIFY_FULL);
        config("jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&serverSslCert=/etc/ca.crt&enabledSslProtocolSuites=TLSv1.2,TLSv1.3&enabledSslCipherSuites=TLS_AES_256_GCM_SHA384",
                TlsPolicy.VERIFY_FULL);
        config("jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&trustCertificateKeyStoreUrl=file:/etc/ca.jks&tlsVersions=TLSv1.2,TLSv1.3&tlsCiphersuites=TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
                TlsPolicy.VERIFY_FULL);
        config("jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&clientCertificateKeyStoreUrl=file:///etc/client.jks", TlsPolicy.VERIFY_FULL);
        config("jdbc:oracle:thin:@tcps://db.example.com:2484/app?ssl_server_dn_match=on&wallet_location=/etc/wallet", TlsPolicy.VERIFY_FULL);
        config("jdbc:sqlserver://db.example.com:1433;databaseName=app;encrypt=true;trustServerCertificate=false;sslProtocol=TLSv1.3;trustStore=C:/certs/ts.jks",
                TlsPolicy.VERIFY_FULL);
        config("jdbc:db2://db.example.com:50001/app:sslConnection=true;sslClientHostnameValidation=BASIC;sslVersion=TLSv1.2,TLSv1.3;sslTrustStoreLocation=/etc/ts.jks;",
                TlsPolicy.VERIFY_FULL);
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0265")
    @ValueSource(strings = {
            "jdbc:postgresql://127.0.0.1:5432/app?applicationName=app",
            "jdbc:mariadb://127.0.0.1:3306/app?characterEncoding=utf8",
            "jdbc:mariadb://127.0.0.1:3306/app?prepStmtCacheSqlLimit=256",
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;language=us_english",
            "jdbc:sqlserver://127.0.0.1:1433;database=a;databaseName=b",
            "jdbc:db2://127.0.0.1:50000/app%3asslConnection=false;",
            "jdbc:postgresql://db.example.com:5432/app?ApplicationName=a%00b",
            "jdbc:sqlserver://127.0.0.1:1433;databaseName=app;applicationName=a%00b",
            "jdbc:db2://127.0.0.1:50000/app:currentSchema=a%00b;",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?wallet_location=/etc/wallet%00",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.readtimeout=5000",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.jdbc.defaultbatchvalue=10",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.tcp_nodelay=true",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.jdbc.readtimeout=5000",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.connect_timeout=5000",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.jdbc.tcpnodelay=true",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.net.keepalive=true",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?oracle.jdbc.timezoneasregion=false",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?defaultrowprefetch=10",
            "jdbc:oracle:thin:@//127.0.0.1:1521/app?defaultexecutebatch=10",
            "jdbc:postgresql://db.example.com:5432/app?sslmode=verify-full&sslrootcert=%20system%20",
            "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&trustCertificateKeyStoreUrl=%20file:///etc/ssl/truststore.jks",
            "jdbc:mysql://db.example.com:3306/app?sslMode=VERIFY_IDENTITY&trustCertificateKeyStoreUrl=file:///etc/ssl/truststore.jks%20",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslCipherSuites=TLS_RSA_WITH_AES_128_CBC_SHA",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslCipherSuites=SSL_RSA_WITH_AES_128_GCM_SHA256",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslCipherSuites=TLS_RSA_WITH_eNULL_SHA256",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslCipherSuites=TLS_RSA_WITH_aNULL_SHA256",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslCipherSuites=TLS_RSA_EXPORT_WITH_DES40_CBC_SHA",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslCipherSuites=TLS_RSA_EXP40_WITH_AES_128_GCM_SHA256",
            "jdbc:mariadb://db.example.com:3306/app?sslMode=verify-full&enabledSslCipherSuites=TLS_RSA_EXP56_WITH_AES_128_GCM_SHA256"})
    void unrecognizedOptionsAliasDuplicationEncodedDbPathsAndControlCharsAreRefused(String url) {
        assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG,
                assertThrows(DatabaseException.class, () -> config(url, TlsPolicy.LOOPBACK_PLAINTEXT)).code());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0266")
    void oracleAcceptsExactCaseDriverPropertiesAndCaseInsensitiveEzConnectAliases() {
        config("jdbc:oracle:thin:@tcps://db.example.com:2484/app?SSL_SERVER_DN_MATCH=ON&WALLET_LOCATION=/etc/wallet"
                + "&CONNECT_TIMEOUT=10&TRANSPORT_CONNECT_TIMEOUT=5&RETRY_COUNT=3&RETRY_DELAY=1",
                TlsPolicy.VERIFY_FULL);
        config("jdbc:oracle:thin:@tcps://db.example.com:2484/app?ssl_server_dn_match=on"
                + "&oracle.net.CONNECT_TIMEOUT=10000&oracle.jdbc.ReadTimeout=30000"
                + "&oracle.jdbc.defaultRowPrefetch=20&defaultRowPrefetch=20"
                + "&oracle.jdbc.defaultExecuteBatch=10&defaultExecuteBatch=10"
                + "&oracle.jdbc.timezoneAsRegion=false&oracle.net.keepAlive=true&oracle.jdbc.TcpNoDelay=true",
                TlsPolicy.VERIFY_FULL);
    }

    // TODO-CASE 이름 있는 H2 메모리 DB는 암호 파일과 드라이버 경로 없이 받음
    @Test
    void aNamedH2MemoryDatabaseNeedsNeitherAPasswordFileNorADriver() {
        DatabaseConnectionConfig config = new DatabaseConnectionConfig("jdbc:h2:mem:app_1;DB_CLOSE_DELAY=-1;lock_timeout=1000", "app_owner", null, null,
                TlsPolicy.LOOPBACK_PLAINTEXT, 4, Set.of());

        assertNull(config.ownerPasswordRef());
        assertNull(config.driverPath());
    }

    // TODO-CASE 이름 없는 H2, 파일·서버 H2, 허용하지 않는 설정과 두 번 준 설정은 거절
    @Test
    void anyOtherH2UrlIsRefused() {
        for (String url : new String[] {"jdbc:h2:mem:", "jdbc:h2:mem:app;INIT=RUNSCRIPT FROM 'x.sql'", "jdbc:h2:mem:app;LOCK_TIMEOUT=1;lock_timeout=2", "jdbc:h2:mem:a/b"}) {
            assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class,
                    () -> DatabaseConnectionConfig.checkUrl(url, TlsPolicy.LOOPBACK_PLAINTEXT, Set.of()), url).code(), url);
        }
        for (String url : new String[] {"jdbc:h2:file:./app", "jdbc:h2:tcp://127.0.0.1:9092/app", "jdbc:h2:~/app"}) {
            assertEquals(DatabaseFailure.UNSUPPORTED_DATABASE_PRODUCT, assertThrows(DatabaseException.class,
                    () -> DatabaseConnectionConfig.checkUrl(url, TlsPolicy.LOOPBACK_PLAINTEXT, Set.of()), url).code(), url);
        }
        assertEquals(DatabaseFailure.REMOTE_DB_TLS_NOT_VERIFIED, assertThrows(DatabaseException.class,
                () -> DatabaseConnectionConfig.checkUrl("jdbc:h2:mem:app", TlsPolicy.VERIFY_FULL, Set.of())).code());
    }

    // TODO-CASE URL 옆의 연결 속성도 URL의 선택 사항과 같은 규칙으로 판정
    @Test
    void connectionPropertiesAreJudgedWithTheUrl() {
        UrlCheck check = UrlCheck.of(TlsPolicy.LOOPBACK_PLAINTEXT, Set.of());
        String url = "jdbc:postgresql://127.0.0.1:5432/app?sslmode=disable";
        Properties twice = new Properties();
        twice.setProperty("SSLMODE", "require");
        Properties unknown = new Properties();
        unknown.setProperty("socketFactory", "example.Factory");
        Properties notText = new Properties();
        notText.put("connectTimeout", 5);

        for (Properties refused : new Properties[] {twice, unknown, notText}) {
            assertEquals(DatabaseFailure.INVALID_DATABASE_CONFIG, assertThrows(DatabaseException.class, () -> check.check(url, refused), refused.toString()).code());
        }
        check.check(url, new Properties());
    }
}
