// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** What {@link JdbcUrlPassword#carriedBy} certainly judges to be a password in a JDBC URL, and what it does not. */
@VeridgerKind("UNIT")
class JdbcUrlPasswordTest {
    @ParameterizedTest
    @NullAndEmptySource
    void noUrlCarriesNoPassword(String url) {
        assertFalse(JdbcUrlPassword.carriedBy(url));
    }

    @ParameterizedTest
    @ValueSource(strings = {"jdbc:mysql://u:se:cret@h/db", "jdbc:mysql:replication://u:secret@h1,h2/db", "jdbc:mysql://u:secret@[::1]:3306/db"})
    void userInformationWithASecretIsAPassword(String url) {
        assertTrue(JdbcUrlPassword.carriedBy(url));
    }

    /** An {@code @} and a colon outside {@code user:secret@} are a port, an address, a folder or a value. */
    @ParameterizedTest
    @ValueSource(strings = {"jdbc:mysql://u@h:3306/db", "jdbc:postgresql://h1:5432,h2:5432/db", "jdbc:postgresql://h:5432/db?options=a:b@c", "jdbc:h2:file:/data/a:b@c"})
    void onlyUserInformationWithASecretIsAPassword(String url) {
        assertFalse(JdbcUrlPassword.carriedBy(url));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:postgresql://127.0.0.1:5432/db?%70assword=secret",
            "jdbc:postgresql://127.0.0.1:5432/db?pass%77ord=secret",
            "jdbc:postgresql://127.0.0.1:5432/db?%50WD=secret",
            "jdbc:postgresql://127.0.0.1:5432/db?password%3dsecret"})
    void percentEncodedPasswordsAreDetected(String url) {
        assertTrue(JdbcUrlPassword.carriedBy(url));
    }

    @ParameterizedTest
    @ValueSource(strings = {"%ZZ=1", "%0G=1", "%G0=1", "%", "%7"})
    void anUnfinishedPercentEncodingIsNoPassword(String unfinished) {
        assertFalse(JdbcUrlPassword.carriedBy("jdbc:postgresql://127.0.0.1:5432/db?" + unfinished));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:sqlserver://host:1433;databaseName=db;user=a@b.com",
            "jdbc:postgresql://host:5432?applicationName=a@b.com",
            "jdbc:postgresql://host:5432#user:a@b",
            "jdbc:h2:file:///C:/dir:1/file@2",
            "jdbc:postgresql://host/db//a:b@c",
            "jdbc:postgresql://127.0.0.1:5432/db?note=\uD83D\uDE00%20ok"})
    void authorityBoundariesAndSurrogatePairsWithoutPasswordAreClean(String url) {
        assertFalse(JdbcUrlPassword.carriedBy(url));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0014")
    @ValueSource(strings = {
            "jdbc:oracle:thin:scott/my pass@//host:1521/svc",
            "jdbc:oracle:thin:\"user:name\"/secret@//host:1521/svc",
            "jdbc:postgresql://127.0.0.1:5432/db?note=\uD83D\uDE00%20&%70assword=secret"})
    void oracleSpacePasswordQuotedUsernameAndSurrogatePairsWithPasswordAreDetected(String url) {
        assertTrue(JdbcUrlPassword.carriedBy(url));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:sqlserver://h:1433;databaseName=db;accessToken=tok",
            "jdbc:sqlserver://h:1433;databaseName=db;AADSecurePrincipalSecret=sec",
            "jdbc:sqlserver://h:1433;databaseName=db;keyStoreSecret=sec",
            "jdbc:sqlserver://h:1433;databaseName=db;keyVaultProviderClientKey=k",
            "jdbc:sqlserver://h:1433;databaseName=db;clientKeyPassword=p",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.accessToken=tok",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.azureCredentials=cred",
            "jdbc:oracle:thin:@//h:1521/svc?wallet_password=p",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.net.wallet_password=p",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.net.ldap.security.credentials=cred",
            "jdbc:db2://h:50000/db:accessToken=tok;",
            "jdbc:db2://h:50000/db:apiKey=key;",
            "jdbc:db2://h:50000/db:sslKeyStorePassword=p;",
            "jdbc:postgresql://h:5432/db?sslpassword=p",
            "jdbc:postgresql://h:5432/db?idTokenFile=/tmp/tok",
            "jdbc:mariadb://h:3306/db?keyStorePassword=p",
            "jdbc:mysql://h:3306/db?clientCertificateKeyStorePassword=p",
            "jdbc:mysql://h:3306/db?xdevapi.ssl-keystore-password=p",
            "jdbc:mysql://h:3306/db?xdevapiSslKeyStorePassword=p",
            "jdbc:oracle:thin: scott/tiger@//h:1521/svc",
            "jdbc:oracle:thin:@//h:1521/svc?keystore_password=p",
            "jdbc:oracle:thin:@//h:1521/svc?javax.net.ssl.keyStorePassword=p",
            "jdbc:oracle:thin:@//h:1521/svc?token_location=/tmp/tok",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.tokenLocation=/tmp/tok",
            "jdbc:mysql://user:pass word@h:3306/db",
            "jdbc:postgresql://127.0.0.1:5432/db?pass%00word=secret",
            "jdbc:postgresql://127.0.0.1:5432/db?password%00=secret",
            "jdbc:oracle:thin:%00scott/tiger@//h:1521/svc",
            "jdbc:postgresql://127.0.0.1:5432/db?pass\u0000word=secret"})
    void directSecretsTokensKeystorePasswordsOracleLeadingSpaceAndControlObfuscationAreDetected(String url) {
        assertTrue(JdbcUrlPassword.carriedBy(url));
    }

    // TODO-CASE A password holding a character that ends an authority is a password where what stands before that character is no list of hosts.
    @ParameterizedTest
    @ValueSource(strings = {"jdbc:postgresql://user:my?secret@host:5432", "jdbc:postgresql://[admin]:p#w@host:5432/db", "jdbc:postgresql://a@b@c:p#w@host:5432/db",
            "jdbc:mysql://user:p;w@host/db"})
    void aPasswordWithADelimiterIsCertainWhereNoHostStandsBeforeIt(String url) {
        assertTrue(JdbcUrlPassword.carriedBy(url));
    }

    // TODO-CASE An at sign in a value of a URL whose authority is a list of hosts refuses nothing.
    @ParameterizedTest
    @ValueSource(strings = {"jdbc:sqlserver://h\\instance:1433;user=a@b", "jdbc:sqlserver://[::1]\\instance;user=a@b", "jdbc:sqlserver://;serverName=h;user=a@b",
            "jdbc:mysql://address=(host=h)(port=3306)/db?user=a@b", "jdbc:mysql://h1:3306,h2:3306/db?user=a@b"})
    void anAtSignBehindAListOfHostsIsNoPassword(String url) {
        assertFalse(JdbcUrlPassword.carriedBy(url));
    }

    // TODO-CASE A secret is read by the end of its name, and the path of a file of secrets is refused in a setting but not hidden.
    @Test
    void aFileOfSecretsIsRefusedButNotMasked() {
        String url = "jdbc:postgresql://h/db?passfile=/etc/pgpass";

        assertTrue(JdbcUrlPassword.carriedBy(url));
        assertFalse(JdbcUrlPassword.possiblyCarriedBy(url));
        assertEquals(url, JdbcUrlPassword.mask(url));
        assertTrue(JdbcUrlPassword.carriedBy("jdbc:clickhouse://h:8123/db?pass=p"));
        assertTrue(JdbcUrlPassword.carriedBy("jdbc:snowflake://h/?private_key_base64=k"));
    }

    // TODO-CASE An obfuscated secret that shows only once decoded hides all that follows the name of the driver.
    @ParameterizedTest
    @ValueSource(strings = {"jdbc:postgresql://h/db?password%3dZq7", "jdbc:postgresql://h/db?note=a%26password%3DZq7"})
    void aSecretThatShowsOnlyOnceDecodedHidesEverything(String url) {
        assertEquals("jdbc:postgresql:***", JdbcUrlPassword.mask(url));
        assertTrue(JdbcUrlPassword.possiblyCarriedBy(url));
    }
}
