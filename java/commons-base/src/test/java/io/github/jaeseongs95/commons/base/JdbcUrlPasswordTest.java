// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** What {@link JdbcUrlPassword#carriedBy} certainly judges to be a password in a JDBC URL, and what it does not. */
@VeridgerKind("UNIT")
class JdbcUrlPasswordTest {
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0549")
    @NullAndEmptySource
    void noUrlCarriesNoPassword(String url) {
        assertFalse(JdbcUrlPassword.carriedBy(url));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0550")
    @ValueSource(strings = {"jdbc:mysql://u:se:cret@h/db", "jdbc:mysql:replication://u:secret@h1,h2/db", "jdbc:mysql://u:secret@[::1]:3306/db"})
    void userInformationWithASecretIsAPassword(String url) {
        assertTrue(JdbcUrlPassword.carriedBy(url));
    }

    /** An {@code @} and a colon outside {@code user:secret@} are a port, an address, a folder or a value. */
    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0551")
    @ValueSource(strings = {"jdbc:mysql://u@h:3306/db", "jdbc:postgresql://h1:5432,h2:5432/db", "jdbc:postgresql://h:5432/db?options=a:b@c", "jdbc:h2:file:/data/a:b@c"})
    void onlyUserInformationWithASecretIsAPassword(String url) {
        assertFalse(JdbcUrlPassword.carriedBy(url));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0552")
    @ValueSource(strings = {
            "jdbc:postgresql://127.0.0.1:5432/db?%70assword=secret",
            "jdbc:postgresql://127.0.0.1:5432/db?pass%77ord=secret",
            "jdbc:postgresql://127.0.0.1:5432/db?%50WD=secret",
            "jdbc:postgresql://127.0.0.1:5432/db?password%3dsecret"})
    void percentEncodedPasswordsAreDetected(String url) {
        assertTrue(JdbcUrlPassword.carriedBy(url));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0553")
    @ValueSource(strings = {"%ZZ=1", "%0G=1", "%G0=1", "%", "%7"})
    void anUnfinishedPercentEncodingIsNoPassword(String unfinished) {
        assertFalse(JdbcUrlPassword.carriedBy("jdbc:postgresql://127.0.0.1:5432/db?" + unfinished));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0554")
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
    @VeridgerCase("CF-TC-UNIT-0555")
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

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0128")
    @ValueSource(strings = {"jdbc:postgresql://user:my?secret@host:5432", "jdbc:postgresql://[admin]:p#w@host:5432/db", "jdbc:postgresql://a@b@c:p#w@host:5432/db",
            "jdbc:mysql://user:p;w@host/db"})
    void aPasswordWithADelimiterIsCertainWhereNoHostStandsBeforeIt(String url) {
        assertTrue(JdbcUrlPassword.carriedBy(url));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0129")
    @ValueSource(strings = {"jdbc:sqlserver://h\\instance:1433;user=a@b", "jdbc:sqlserver://[::1]\\instance;user=a@b", "jdbc:sqlserver://;serverName=h;user=a@b",
            "jdbc:mysql://address=(host=h)(port=3306)/db?user=a@b", "jdbc:mysql://h1:3306,h2:3306/db?user=a@b"})
    void anAtSignBehindAListOfHostsIsNoPassword(String url) {
        assertFalse(JdbcUrlPassword.carriedBy(url));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0130")
    void aFileOfSecretsIsRefusedButNotMasked() {
        String url = "jdbc:postgresql://h/db?passfile=/etc/pgpass";

        assertTrue(JdbcUrlPassword.carriedBy(url));
        assertFalse(JdbcUrlPassword.possiblyCarriedBy(url));
        assertEquals(url, JdbcUrlPassword.mask(url));
        assertTrue(JdbcUrlPassword.carriedBy("jdbc:clickhouse://h:8123/db?pass=p"));
        assertTrue(JdbcUrlPassword.carriedBy("jdbc:snowflake://h/?private_key_base64=k"));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0131")
    @ValueSource(strings = {"jdbc:postgresql://h/db?password%3dZq7", "jdbc:postgresql://h/db?note=a%26password%3DZq7"})
    void aSecretThatShowsOnlyOnceDecodedHidesEverything(String url) {
        assertEquals("jdbc:postgresql:***", JdbcUrlPassword.mask(url));
        assertTrue(JdbcUrlPassword.possiblyCarriedBy(url));
    }

    /** URLs without a secret that a command line takes as they are: nothing in them can be read as a password. */
    // TODO-CASE a command line takes a URL without a secret and the mask leaves it as it is, an encoded at sign behind the port included
    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:mysql://u@h:3306/db",
            "jdbc:postgresql://h1:5432,h2:5432/db",
            "jdbc:postgresql://127.0.0.1:5432/db?note=\uD83D\uDE00%20ok",
            "jdbc:sqlserver://;serverName=h;user=a@b",
            "jdbc:mysql://address=(host=h)(port=3306)/db?user=a@b",
            "jdbc:postgresql://host:5432/db?user=a%40corp",
            "jdbc:postgresql://u@host:5432/db?user=a%40corp",
            "jdbc:postgresql://[::1]:5432/db?user=a%40corp",
            "jdbc:sqlserver://host:1433;user=sa%40corp;encrypt=true",
            "jdbc:mysql://h1:3306,h2:3306/db?user=a%40corp",
            "jdbc:postgresql://host:5432/db%40corp"})
    void aCommandLineTakesAUrlWithoutASecret(String url) {
        assertFalse(JdbcUrlPassword.carriedBy(url));
        assertFalse(JdbcUrlPassword.possiblyCarriedBy(url));
        assertEquals(url, JdbcUrlPassword.mask(url));
    }

    /** URLs that a setting takes but a command line refuses, as an at sign behind a colon could end a password. */
    // TODO-CASE a command line refuses a URL that a setting takes where an at sign behind a colon could end a password
    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:postgresql://h:5432/db?options=a:b@c",
            "jdbc:h2:file:/data/a:b@c",
            "jdbc:h2:file:///C:/dir:1/file@2",
            "jdbc:sqlserver://host:1433;databaseName=db;user=a@b.com",
            "jdbc:postgresql://host:5432?applicationName=a@b.com",
            "jdbc:postgresql://host:5432#user:a@b",
            "jdbc:postgresql://host/db//a:b@c",
            "jdbc:sqlserver://h\\instance:1433;user=a@b",
            "jdbc:sqlserver://[::1]\\instance;user=a@b",
            "jdbc:mysql://h1:3306,h2:3306/db?user=a@b"})
    void aCommandLineRefusesWhatCouldBeAPassword(String url) {
        assertFalse(JdbcUrlPassword.carriedBy(url));
        assertTrue(JdbcUrlPassword.possiblyCarriedBy(url));
    }

    // TODO-CASE an encoded at sign in the authority still ends a user information
    @ParameterizedTest
    @ValueSource(strings = {"jdbc:postgresql://user%3Asecret%40host/db", "jdbc:postgresql://user:secret%40host:5432/db"})
    void anEncodedAtSignInTheAuthorityIsStillAPassword(String url) {
        assertTrue(JdbcUrlPassword.possiblyCarriedBy(url));
        assertEquals("jdbc:postgresql:***", JdbcUrlPassword.mask(url));
    }

    // TODO-CASE the Oracle user and password form is a password behind leading blanks and control characters too
    @ParameterizedTest
    @ValueSource(strings = {" jdbc:oracle:thin:scott/tiger@//h:1521/svc", "\t \u0007jdbc:oracle:thin:scott/tiger@//h:1521/svc",
            "\u3000JDBC:Oracle:thin:scott/tiger@h:1521:orcl"})
    void anOracleUrlBehindBlanksCarriesItsPassword(String url) {
        assertTrue(JdbcUrlPassword.carriedBy(url));
    }

    // TODO-CASE a setting takes names that only end like a password, which a command line and a message still treat as secret
    @ParameterizedTest
    @ValueSource(strings = {"jdbc:snowflake://h/?passcodeInPassword=on", "jdbc:snowflake://h/?user=a&passcode_in_password=on", "jdbc:db2://h:50000/db:bypass=true;"})
    void aNameThatOnlyEndsLikeASecretPassesASetting(String url) {
        assertFalse(JdbcUrlPassword.carriedBy(url));
        assertTrue(JdbcUrlPassword.possiblyCarriedBy(url));
        assertTrue(JdbcUrlPassword.mask(url).contains("***"));
    }

    /**
     * The properties of the seven drivers whose name has a word of a secret, as the drivers list them (PostgreSQL 42.7, MariaDB 4.0, MySQL 26.10, Oracle 23.26, SQL Server
     * 13.6, Db2 12.1, H2 2.6): a path, a switch, a trust store password or an identifier is no secret of a setting.
     */
    // TODO-CASE 일곱 드라이버 속성 이름의 비밀 판정표
    @ParameterizedTest
    @CsvSource({
            "jdbc:postgresql://h/db?password=v, true",
            "jdbc:postgresql://h/db?sslpassword=v, true",
            "jdbc:postgresql://h/db?sslpasswordcallback=v, false",
            "jdbc:postgresql://h/db?sslkey=v, false",
            "jdbc:postgresql://h/db?pemKeyAlgorithm=v, false",
            "jdbc:postgresql://h/db?gssUseDefaultCreds=v, false",
            "jdbc:mariadb://h/db?password=v, true",
            "jdbc:mariadb://h/db?keyPassword=v, true",
            "jdbc:mariadb://h/db?keyStorePassword=v, true",
            "jdbc:mariadb://h/db?trustStorePassword=v, false",
            "jdbc:mariadb://h/db?allowPublicKeyRetrieval=v, false",
            "jdbc:mariadb://h/db?credentialType=v, false",
            "jdbc:mariadb://h/db?disconnectOnExpiredPasswords=v, false",
            "jdbc:mariadb://h/db?fallbackToSystemKeyStore=v, false",
            "jdbc:mariadb://h/db?keyStore=v, false",
            "jdbc:mariadb://h/db?keyStoreType=v, false",
            "jdbc:mariadb://h/db?metaExportedKeys=v, false",
            "jdbc:mariadb://h/db?serverRsaPublicKeyFile=v, false",
            "jdbc:mysql://h/db?password1=v, true",
            "jdbc:mysql://h/db?password2=v, true",
            "jdbc:mysql://h/db?password3=v, true",
            "jdbc:mysql://h/db?clientCertificateKeyStorePassword=v, true",
            "jdbc:mysql://h/db?trustCertificateKeyStorePassword=v, false",
            "jdbc:mysql://h/db?passwordCharacterEncoding=v, false",
            "jdbc:mysql://h/db?KeyManagerFactoryProvider=v, false",
            "jdbc:mysql://h/db?clientCertificateKeyStoreUrl=v, false",
            "jdbc:mysql://h/db?compensateOnDuplicateKeyUpdateCounts=v, false",
            "jdbc:mysql://h/db?dontCheckOnDuplicateKeyUpdateInSQL=v, false",
            "jdbc:mysql://h/db?keyStoreProvider=v, false",
            "jdbc:oracle:thin:@//h:1521/svc?javax.net.ssl.keyStorePassword=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?javax.net.ssl.trustStorePassword=v, false",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.accessToken=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.azureCredentials=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.clientCertificatePassword=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.clientSecret=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.newPassword=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.ons.walletpassword=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.passwordAuthentication=v, false",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.provider.accessToken=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.provider.password=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.tokenAuthentication=v, false",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.jdbc.tokenLocation=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.net.ldap.security.credentials=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.net.ldap.ssl.keyStorePassword=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.net.ldap.ssl.trustStorePassword=v, false",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.net.ldap.ssl.walletPassword=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.net.seps_wallet_password=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.net.ssl_pem_private_key_index=v, false",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.net.wallet_password=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?oracle.net.websocketPassword=v, true",
            "jdbc:oracle:thin:@//h:1521/svc?ssl.keyManagerFactory.algorithm=v, false",
            "jdbc:sqlserver://h:1433;AADSecurePrincipalSecret=v, true",
            "jdbc:sqlserver://h:1433;accessTokenCallbackClass=v, false",
            "jdbc:sqlserver://h:1433;clientKey=v, false",
            "jdbc:sqlserver://h:1433;clientKeyPassword=v, true",
            "jdbc:sqlserver://h:1433;keyStoreAuthentication=v, false",
            "jdbc:sqlserver://h:1433;keyStoreLocation=v, false",
            "jdbc:sqlserver://h:1433;keyStorePrincipalId=v, false",
            "jdbc:sqlserver://h:1433;keyStoreSecret=v, true",
            "jdbc:sqlserver://h:1433;keyVaultProviderClientId=v, false",
            "jdbc:sqlserver://h:1433;keyVaultProviderClientKey=v, true",
            "jdbc:sqlserver://h:1433;trustStorePassword=v, false",
            "jdbc:sqlserver://h:1433;useDefaultGSSCredential=v, false",
            "jdbc:db2://h:50000/db:accessToken=v;, true",
            "jdbc:db2://h:50000/db:accessTokenType=v;, false",
            "jdbc:db2://h:50000/db:apiKey=v;, true",
            "jdbc:db2://h:50000/db:appTokenGen=v;, false",
            "jdbc:db2://h:50000/db:clientCorrelationToken=v;, false",
            "jdbc:db2://h:50000/db:gSSCredential=v;, false",
            "jdbc:db2://h:50000/db:keyUsage=v;, false",
            "jdbc:db2://h:50000/db:sslKeyStorePassword=v;, true",
            "jdbc:db2://h:50000/db:sslTrustStorePassword=v;, false",
            "jdbc:db2://h:50000/db:useIdentityValLocalForAutoGeneratedKeys=v;, false",
            "jdbc:h2:mem:x;PASSWORD=v, true",
            "jdbc:h2:mem:x;PASSWORD_HASH=v, false"})
    void thePropertiesOfTheDriversAreJudgedByWhatTheyHold(String url, boolean secret) {
        assertEquals(secret, JdbcUrlPassword.carriedBy(url));
    }
}
