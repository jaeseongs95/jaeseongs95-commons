// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerKind;

/** The JDBC URL as a message shows it ({@link JdbcUrlPassword#mask}) and as a command line judges it ({@link JdbcUrlPassword#possiblyCarriedBy}). */
@VeridgerKind("UNIT")
class JdbcUrlMaskTest {

    // TODO-CASE A password in a JDBC URL is masked whole, also one that holds an at sign or a slash, and a URL without one stays as it is.
    @ParameterizedTest
    @CsvSource({
        "jdbc:postgresql://user:p@ss@host/db, jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:p/a@ss@host:5432/db, jdbc:postgresql://user:***@host:5432/db",
        "jdbc:postgresql://us@er:secret@host/db, jdbc:postgresql://***@host/db",
        "jdbc:postgresql://:secret@host/db, jdbc:postgresql://***@host/db",
        "jdbc:postgresql://user:p@ss@host/db?password=a@b&ssl=true, jdbc:postgresql://user:***&ssl=true",
        "jdbc:oracle:thin:scott/tiger@//host:1521/service, jdbc:oracle:thin:scott/***@//host:1521/service",
        "jdbc:oracle:thin:scott/ti@ger@host:1521:sid, jdbc:oracle:thin:scott/***@host:1521:sid",
        "jdbc:oracle:thin:@//host:1521/service, jdbc:oracle:thin:@//host:1521/service",
        "jdbc:postgresql://user@host:5432/db, jdbc:postgresql://user@host:5432/db",
        "jdbc:postgresql://127.0.0.1:5432/db, jdbc:postgresql://127.0.0.1:5432/db"})
    void aPasswordIsMaskedWhole(String url, String shown) {
        assertEquals(shown, JdbcUrlPassword.mask(url));
    }

    // TODO-CASE A password parameter is masked whole, also one in braces that holds a semicolon or an escaped brace, one with spaces around its equals sign, and one named passwd.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "jdbc:sqlserver://host:1433;user=sa;password={a;b}}c};encrypt=true | jdbc:sqlserver://host:1433;user=sa;password=***;encrypt=true",
        "jdbc:sqlserver://host:1433;user=sa;password={a;b};encrypt=true | jdbc:sqlserver://host:1433;user=sa;password=***;encrypt=true",
        "jdbc:sqlserver://host:1433;Password = s3cret;encrypt=true | jdbc:sqlserver://host:1433;Password = ***;encrypt=true",
        "jdbc:mysql://host/db?passwd=s3cret&ssl=true | jdbc:mysql://host/db?passwd=***&ssl=true",
        "jdbc:sqlserver://host;password={open | jdbc:sqlserver://host;password=***"})
    void aPasswordParameterIsMaskedWhole(String url, String shown) {
        assertEquals(shown, JdbcUrlPassword.mask(url));
    }

    // TODO-CASE A password parameter is masked up to the next delimiter outside braces, whatever braces it holds.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "jdbc:postgresql://host/db?password={my}secret&ssl=true | jdbc:postgresql://host/db?password=***&ssl=true",
        "jdbc:mysql://host/db?passwd={p1}p2{p3}&ssl=true | jdbc:mysql://host/db?passwd=***&ssl=true",
        "jdbc:sqlserver://host;password={a;b}}c}tail;encrypt=true | jdbc:sqlserver://host;password=***;encrypt=true",
        "jdbc:sqlserver://host;pwd={a}{b;c}d;encrypt=true | jdbc:sqlserver://host;pwd=***;encrypt=true",
        "jdbc:sqlserver://host;password=ab{cd;encrypt=true | jdbc:sqlserver://host;password=***;encrypt=true"})
    void aPasswordWithBracesIsMaskedUpToTheDelimiter(String url, String shown) {
        assertEquals(shown, JdbcUrlPassword.mask(url));
    }

    // TODO-CASE All up to the last at sign is masked where a password cannot be told from a port and a parameter.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "jdbc:postgresql://host:5432/db?user=a@b | jdbc:postgresql://host:***@b",
        "jdbc:sqlserver://host:1433;user=sa@corp;encrypt=true | jdbc:sqlserver://host:***@corp;encrypt=true",
        "jdbc:postgresql://[::1]:5432/db?user=a@b | jdbc:postgresql://***@b",
        "jdbc:postgresql://host/db?user=a:b@c | jdbc:postgresql://***@c",
        "jdbc:postgresql://user:secret@host/db?user=a@b | jdbc:postgresql://user:***@b",
        "jdbc:postgresql://user:1234/a@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:my&pwd=1@host/db | jdbc:postgresql://user:***"})
    void whatCanBeAPasswordIsMasked(String url, String shown) {
        assertEquals(shown, JdbcUrlPassword.mask(url));
    }

    // TODO-CASE A password that begins like a port or a parameter, or holds an at sign before what looks like a parameter, is masked whole.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "jdbc:postgresql://user:?a=1@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:123?a=1@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:/secret?a=1@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:p@ss&foo=bar@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:p@ss?foo=bar@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:p@ss;foo=bar@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:,secret?a=1@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:;secret?a=1@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:;a=1@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:a@b@c@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user@host/db | jdbc:postgresql://user@host/db",
        "jdbc:postgresql://user:?a=1@host:5432/db?user=a@b | jdbc:postgresql://user:***@b",
        "jdbc:postgresql://user:123/x?a=1@host/db | jdbc:postgresql://user:***@host/db",
        "jdbc:postgresql://user:123;a=1@host | jdbc:postgresql://user:***@host",
        "jdbc:mysql://user:9;x=1@host:3306/db | jdbc:mysql://user:***@host:3306/db"})
    void aPasswordThatLooksLikeAPortOrAParameterIsMaskedWhole(String url, String shown) {
        assertEquals(shown, JdbcUrlPassword.mask(url));
    }

    // TODO-CASE A password parameter of a query ends at an ampersand and one of a property list at a semicolon, and the other of the two is part of it.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "jdbc:sqlserver://h;password={a}b&c;encrypt=true | jdbc:sqlserver://h;password=***;encrypt=true",
        "jdbc:sqlserver://h;password=a&b;encrypt=true | jdbc:sqlserver://h;password=***;encrypt=true",
        "jdbc:postgresql://h/db?password=foo;bar&ssl=true | jdbc:postgresql://h/db?password=***&ssl=true",
        "jdbc:postgresql://h/db?user=u&password=a;b;c | jdbc:postgresql://h/db?user=u&password=***",
        "jdbc:mysql://h/db?trustStorePassword=a;b&x=1 | jdbc:mysql://h/db?trustStorePassword=***&x=1"})
    void aPasswordParameterEndsAtTheDelimiterOfItsForm(String url, String shown) {
        assertEquals(shown, JdbcUrlPassword.mask(url));
    }

    // TODO-CASE No part of a password with a question mark, a slash, a semicolon or an at sign stays in a URL of any driver.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "jdbc:postgresql://user:my?secret@host:5432 | jdbc:postgresql://user:***@host:5432 | my?secret",
        "jdbc:postgresql://user:p@ss?foo@host:5432 | jdbc:postgresql://user:***@host:5432 | ss?foo",
        "jdbc:postgresql://user:secret?foo=bar@host:5432?ssl=true | jdbc:postgresql://user:***@host:5432?ssl=true | secret",
        "jdbc:postgresql://user:p@ss/123@host:5432 | jdbc:postgresql://user:***@host:5432 | ss/123",
        "jdbc:postgresql://user:p@ss/123?foo=bar@host:5432 | jdbc:postgresql://user:***@host:5432 | ss/123",
        "jdbc:mysql://user:sec?ret@localhost:3306 | jdbc:mysql://user:***@localhost:3306 | sec?ret",
        "jdbc:mariadb://user:p?x@[::1]:3306 | jdbc:mariadb://user:***@[::1]:3306 | p?x",
        "jdbc:postgresql://user:p?a=1@host1:5432,host2:5432 | jdbc:postgresql://user:***@host1:5432,host2:5432 | p?a",
        "jdbc:oracle:thin:user/my?secret@(DESCRIPTION=(ADDRESS=(HOST=db)(PORT=1521))) | "
                + "jdbc:oracle:thin:user/***@(DESCRIPTION=(ADDRESS=(HOST=db)(PORT=1521))) | my?secret",
        "jdbc:oracle:thin:user/p@ss/123@host:1521:orcl | jdbc:oracle:thin:user/***@host:1521:orcl | ss/123",
        "jdbc:oracle:thin:user/my?secret@host:1521:orcl | jdbc:oracle:thin:user/***@host:1521:orcl | my?secret",
        "jdbc:sqlserver://user:1234;a=1@host:1433;encrypt=true | jdbc:sqlserver://user:***@host:1433;encrypt=true | 1234",
        "jdbc:postgresql://user:sec?ret@host:5432?password=other | jdbc:postgresql://user:***@host:5432?password=*** | sec?ret",
        "jdbc:postgresql://user:p@ss/x@host | jdbc:postgresql://user:***@host | ss/x",
        "jdbc:postgresql://user:p@ss?foo@host | jdbc:postgresql://user:***@host | ss?foo",
        "jdbc:postgresql://user:123?a=1@host | jdbc:postgresql://user:***@host | 123",
        "jdbc:postgresql://user:1234/a?b=x@host | jdbc:postgresql://user:***@host | 1234",
        "jdbc:postgresql://user:p@ss/x?y=1@host | jdbc:postgresql://user:***@host | ss/x",
        "jdbc:sqlserver://user:1234;a=1@host | jdbc:sqlserver://user:***@host | 1234"})
    void noPartOfAPasswordWithDelimitersStays(String url, String shown, String secret) {
        assertEquals(shown, JdbcUrlPassword.mask(url));
        assertFalse(JdbcUrlPassword.mask(url).contains(secret), secret);
    }

    // TODO-CASE A URL whose parameter holds an at sign may be masked further, and no password parameter or user information stays in it.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "jdbc:postgresql://host:5432/db?user=a@b&sslrootcert=/etc/ca.pem | "
                + "jdbc:postgresql://host:***@b&sslrootcert=/etc/ca.pem | a@b",
        "jdbc:postgresql://host:5432/db?user=a@b&password=s3cret | jdbc:postgresql://host:***@b&password=*** | s3cret",
        "jdbc:postgresql://host:5432/db?password=s3cret&user=a@b | jdbc:postgresql://host:***@b | s3cret",
        "jdbc:postgresql://host:5432/db?password=se@cret&ssl=true | jdbc:postgresql://host:***&ssl=true | cret",
        "jdbc:mysql://host1,host2/db?password=a:b@c | jdbc:mysql://*** | b@c"})
    void anAtSignOfAParameterNeverShowsAPassword(String url, String shown, String secret) {
        assertEquals(shown, JdbcUrlPassword.mask(url));
        assertFalse(JdbcUrlPassword.mask(url).contains(secret), secret);
    }

    // TODO-CASE A URL of 40 KB with many at signs, braces or slashes is masked the same way.
    @Test
    void aLargeUrlIsMasked() {
        assertEquals("jdbc:postgresql://u:***@", JdbcUrlPassword.mask("jdbc:postgresql://u:" + "@".repeat(40_000)));
        String slashes = "jdbc:postgresql:" + "//a".repeat(14_000) + ":secret";
        assertEquals(slashes, JdbcUrlPassword.mask(slashes));
        assertEquals("jdbc:sqlserver://host;password=***", JdbcUrlPassword.mask("jdbc:sqlserver://host;password={" + "}}".repeat(20_000) + ";tail"));
    }

    // TODO-CASE No part of a password stays in any form of a JDBC URL, and every such URL is refused on a command line.
    @ParameterizedTest
    @ValueSource(strings = {
        "jdbc:oracle:thin:\"alice@corp.com\"/Zq7#Kx9v@//host:1521/svc",
        "jdbc:oracle:thin:alice@corp/Zq7#Kx9v@host:1521:orcl",
        " jdbc:oracle:thin:scott/Zq7#Kx9v@host:1521:orcl",
        "\t JDBC:Oracle:thin:scott/Zq7#Kx9v@//host:1521/svc",
        "jdbc:oracle:thin:/Zq7#Kx9v@host:1521:orcl",
        "jdbc:oracle:thin:scott:Zq7#Kx9v@host:1521:orcl",
        "jdbc:oracle:thin:scott//Zq7#Kx9v@host:1521:orcl",
        "jdbc:postgresql://[admin]:Zq7#Kx9v@host:5432/db",
        "jdbc:postgresql://user/Zq7#Kx9v@host:5432/db",
        "jdbc:postgresql://a@b@c:Zq7#Kx9v@host:5432/db",
        "jdbc:postgresql:user:Zq7#Kx9v@host",
        "jdbc:postgresql://host:5432/db?%70assword=Zq7#Kx9v&ssl=true",
        "jdbc:postgresql://host:5432/db?%2570assword=Zq7#Kx9v&ssl=true",
        "jdbc:postgresql://host:5432/db?\tpassword=Zq7#;Kx9v&ssl=true",
        "jdbc:postgresql://host:5432/db? PassWord%20=Zq7#;Kx9v",
        "jdbc:clickhouse://host:8123/db?pass=Zq7#Kx9v",
        "jdbc:mysql://host:3306/db?%50%41%53%53%57%4F%52%44=Zq7#Kx9v",
        "jdbc:postgresql://host/db?sslpassword=Zq7#Kx9v",
        "jdbc:mysql://host:3306/db?password1=Zq7#Kx9v",
        "jdbc:mysql://host:3306/db?user=a&password2=Zq7#Kx9v",
        "jdbc:mysql://host:3306/db?Password3%20=Zq7#Kx9v",
        "jdbc:sqlserver://host;accessToken=Zq7#Kx9v;encrypt=true",
        "jdbc:sqlserver://host;clientSecret=Zq7#;encrypt=true;user=a&password=Kx9v;x",
        "jdbc:sqlserver://host;user=a&password=Zq7#;Kx9v",
        "jdbc:postgresql://host/db?a=1;password=Zq7#&Kx9v",
        "jdbc:h2:mem:x;password=Zq7#\\;Kx9v",
        "jdbc:h2:mem:x;password=\"Zq7#;Kx9v\"",
        "jdbc:mysql://address=(host=h)(password=Zq7#)Kx9v)/db"})
    void noPartOfAPasswordStaysInAnyForm(String url) {
        String shown = JdbcUrlPassword.mask(url);
        assertTrue(shown.contains("***"), shown);
        assertFalse(shown.contains("Zq7"), shown);
        assertFalse(shown.contains("Kx9v"), shown);
        assertTrue(JdbcUrlPassword.possiblyCarriedBy(url));
    }

    // TODO-CASE A JDBC URL without a password is shown as it is and is not refused on a command line.
    @ParameterizedTest
    @ValueSource(strings = {
        "jdbc:postgresql://host/db",
        "jdbc:postgresql://[::1]:5432/db?ssl=true",
        "jdbc:postgresql://user@host:5432/db",
        "jdbc:postgresql://host/db?user=a@b",
        "jdbc:postgresql://host/db?passfile=/etc/pgpass&sslkey=/etc/client.pk8",
        "jdbc:snowflake://host/?user=a&private_key_file=/etc/key.p8",
        "jdbc:postgresql://host/db?ssl_key_file=/etc/client.pk8&user=a",
        "jdbc:sqlserver://host:1433;databaseName=ledger;user=sa;encrypt=true",
        "jdbc:oracle:thin:@//host:1521/service",
        "jdbc:oracle:thin:scott@host:1521:orcl",
        "jdbc:mysql://host1,host2:3306/db",
        "jdbc:h2:mem:x"})
    void aUrlWithoutAPasswordStays(String url) {
        assertEquals(url, JdbcUrlPassword.mask(url));
        assertFalse(JdbcUrlPassword.possiblyCarriedBy(url));
    }

    // TODO-CASE A secret parameter is masked and refused however the words of its name are joined.
    @ParameterizedTest
    @ValueSource(strings = {
        "api_key", "api-key", "API%5FKEY", "secret_key", "access_key", "password_1", "passphrase", "passcode",
        "private_key", "private.key", "privateKey", "private_key_base64", "private_key_file_pwd", "keyVaultProviderClientKey",
        "OAuthPvtKey"})
    void aSecretNameIsReadWithoutItsSeparators(String name) {
        String url = "jdbc:snowflake://host/db?" + name + "=Zq7#Kx9v";

        assertEquals("jdbc:snowflake://host/db?" + name + "=***", JdbcUrlPassword.mask(url));
        assertTrue(JdbcUrlPassword.possiblyCarriedBy(url));
    }

    // TODO-CASE A JDBC URL with a password is found: a parameter whose name ends like that of a password (any case, blanks ignored, URL decoded) after ? and & or after ;, or user:password@ up to the last at sign.
    @ParameterizedTest
    @ValueSource(strings = { "jdbc:postgresql://h/db?password=x", "jdbc:postgresql://h/db?user=a&PASSWORD=x",
        "jdbc:postgresql://h/db?user=a&Password=x&ssl=true", "JDBC:sqlserver://h:1433;databaseName=x;password=x",
        "  jdbc:postgresql://h/db?password=x  ", "jdbc:postgresql://h/db?%70assword=x", "jdbc:postgresql://h/db?pass%77ord=x",
        "jdbc:h2:mem:x;user=a; PassWord =x", "jdbc:derby:db;user=a;password=x", "jdbc:postgresql://h/db?password=",
        "jdbc:postgresql://u:p@h/db", "jdbc:postgresql://u:p@h", "jdbc:postgresql://u:p@h;x=y", "jdbc:postgresql://u:p@h?ssl=true",
        "jdbc:postgresql://u:p:q@h/db", "jdbc:postgresql://a:b@h1:5432,h2:5432/db", "jdbc:postgresql://u:p@h/db?password=y",
        "jdbc:postgresql://h/db?x=u:p@h", "jdbc:postgresql://h/db?mypassword=x", "jdbc:postgresql://h/db?sslpassword=x",
        "jdbc:postgresql://h/db?pass=x" })
    void urlsWithAPasswordAreFound(String value) {
        assertTrue(JdbcUrlPassword.possiblyCarriedBy(value));
    }

    // TODO-CASE A value that holds no password is not found: a JDBC URL without one (passwordFile, passfile, a similar name, a name without a value, user without a password), a value that is no JDBC URL, an empty value.
    @ParameterizedTest
    @ValueSource(strings = { "", "jdbc", "jdbc:", "jdbc:postgresql://h/db", "jdbc:postgresql://h/db?user=x&ssl=true",
        "jdbc:postgresql://h/db?passwordFile=/x", "jdbc:postgresql://h/db?passfile=/x", "jdbc:postgresql://h/db?user=x&Password",
        "jdbc:postgresql://h/db?passwordx=x", "jdbc:postgresql://h/db?pass%zzword=x",
        "jdbc:sqlserver://h;databaseName=x;user=a", "jdbc:postgresql://u@h/db", "jdbc:postgresql://u:@h/db",
        "jdbc:postgresql://[::1]:5432/db", "jdbc:h2:mem:x", "https://u:p@h/db?password=x",
        "postgresql://h/db?password=x", "password=x", "x" })
    void valuesWithoutAPasswordAreNotFound(String value) {
        assertFalse(JdbcUrlPassword.possiblyCarriedBy(value));
    }

    // TODO-CASE A password of the user information with a question mark, a slash, a semicolon or an at sign is found in a URL of any driver.
    @ParameterizedTest
    @ValueSource(strings = {
        "jdbc:postgresql://user:my?secret@host:5432",
        "jdbc:postgresql://user:p@ss?foo@host:5432",
        "jdbc:postgresql://user:secret?foo=bar@host:5432?ssl=true",
        "jdbc:postgresql://user:p@ss/123@host:5432",
        "jdbc:postgresql://user:p@ss/123?foo=bar@host:5432",
        "jdbc:mysql://user:sec?ret@localhost:3306",
        "jdbc:mariadb://user:p?x@[::1]:3306",
        "jdbc:postgresql://user:p?a=1@host1:5432,host2:5432",
        "jdbc:oracle:thin:user/my?secret@(DESCRIPTION=(ADDRESS=(HOST=db)(PORT=1521)))",
        "jdbc:oracle:thin:user/p@ss/123@host:1521:orcl",
        "jdbc:oracle:thin:user/my?secret@host:1521:orcl",
        "jdbc:sqlserver://user:1234;a=1@host:1433;encrypt=true",
        "jdbc:postgresql://user:sec?ret@host:5432?password=other",
        "jdbc:postgresql://user:1234/a?b=x@host",
        "jdbc:postgresql://user:p@ss/x?y=1@host",
        "jdbc:sqlserver://user:1234;a=1@host",
        "JDBC:postgresql://user:my;secret@host/db"})
    void aPasswordWithDelimitersIsFound(String value) {
        assertTrue(JdbcUrlPassword.possiblyCarriedBy(value));
    }
}
