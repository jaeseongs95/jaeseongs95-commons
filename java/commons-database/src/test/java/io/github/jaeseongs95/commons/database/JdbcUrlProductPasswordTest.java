// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerCase;

import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.JdbcUrlPassword;

/**
 * The judgment of a password in a JDBC URL, against the form each product the {@link DatabaseProduct} list names documents for it. The documents are PostgreSQL
 * pgjdbc "Connection Parameters", MySQL Connector/J and MariaDB Connector/J "Connection URL", Microsoft JDBC "Building the connection URL", Oracle JDBC "Database URLs and
 * Database Specifiers", Db2 "IBM Data Server Driver for JDBC URL syntax" and H2 "Database URL Overview". Every product has a URL that carries one and a URL that does not.
 */
@VeridgerKind("UNIT")
class JdbcUrlProductPasswordTest {
    private static final Map<DatabaseProduct,List<String>> CARRYING = new EnumMap<>(DatabaseProduct.class);
    private static final Map<DatabaseProduct,List<String>> CLEAN = new EnumMap<>(DatabaseProduct.class);

    static {
        CARRYING.put(DatabaseProduct.POSTGRESQL, List.of(
                "jdbc:postgresql://h:5432/db?user=u&password=secret", "jdbc:postgresql://h/db?PASSWORD=secret", "jdbc:postgresql://h/db?user=u&passfile=/home/u/.pgpass",
                "jdbc:postgresql://u:secret@h/db", "jdbc:postgresql://h/db?user=u&pwd=secret", "jdbc:postgresql://h/db?user=u&passwd=secret"));
        CLEAN.put(DatabaseProduct.POSTGRESQL, List.of(
                "jdbc:postgresql://127.0.0.1:5432/app", "jdbc:postgresql://[::1]:5432/app?x=a@b", "jdbc:postgresql://h/app?user=u&sslmode=verify-full&sslrootcert=/etc/app/root.crt",
                "jdbc:postgresql://h/passwords", "jdbc:postgresql://h/app?ApplicationName=password-check", "jdbc:postgresql://h/app?passwordless=true"));
        CARRYING.put(DatabaseProduct.MYSQL, List.of(
                "jdbc:mysql://h:3306/db?user=u&password=secret", "jdbc:mysql://u:secret@h:3306/db", "jdbc:mysql://h/db?user=u&Password=secret",
                "jdbc:mysql://h:3306/db?password1=secret", "jdbc:mysql://h:3306/db?password2=secret", "jdbc:mysql://h:3306/db?password3=secret"));
        CLEAN.put(DatabaseProduct.MYSQL, List.of("jdbc:mysql://h:3306/app?sslMode=VERIFY_IDENTITY", "jdbc:mysql://h/app?user=u"));
        CARRYING.put(DatabaseProduct.MARIADB, List.of(
                "jdbc:mariadb://h:3306/db?user=u&password=secret", "jdbc:mariadb://u:secret@h:3306/db", "jdbc:mariadb://h/db?user=u&pwd=secret"));
        CLEAN.put(DatabaseProduct.MARIADB, List.of("jdbc:mariadb://h:3306/app?sslMode=verify-full", "jdbc:mariadb://h/app?user=u"));
        CARRYING.put(DatabaseProduct.SQLSERVER, List.of(
                "jdbc:sqlserver://h:1433;databaseName=db;user=u;password=secret;encrypt=true", "jdbc:sqlserver://h:1433;databaseName=db;user=u;Password = secret",
                "jdbc:sqlserver://h:1433;password=secret"));
        CLEAN.put(DatabaseProduct.SQLSERVER, List.of("jdbc:sqlserver://h:1433;databaseName=db;encrypt=true", "jdbc:sqlserver://h:1433;databaseName=db;user=u;trustServerCertificate=false"));
        CARRYING.put(DatabaseProduct.ORACLE, List.of(
                "jdbc:oracle:thin:scott/tiger@//h:1521/svc", "jdbc:oracle:thin:scott/tiger@h:1521:sid", "jdbc:oracle:oci:scott/tiger@db",
                "jdbc:oracle:thin:@//h:1521/svc?password=secret",
                "jdbc:oracle:thin:@//h:1521/svc?newPassword=secret",
                "jdbc:oracle:thin:@//h:1521/svc?oracle.net.radius_password=secret",
                "jdbc:oracle:thin:@//h:1521/svc?clientSecret=secret",
                "jdbc:oracle:thin:@(DESCRIPTION=(ADDRESS=(PROTOCOL=tcp)(HOST=h)(PORT=1521))(CONNECT_DATA=(SERVICE_NAME=svc)))?oracle.jdbc.password=secret"));
        CLEAN.put(DatabaseProduct.ORACLE, List.of(
                "jdbc:oracle:thin:@//h:1521/svc", "jdbc:oracle:thin:@h:1521:sid", "jdbc:oracle:thin:/@//h:1521/svc",
                "jdbc:oracle:thin:@(DESCRIPTION=(ADDRESS=(PROTOCOL=tcp)(HOST=h)(PORT=1521))(CONNECT_DATA=(SERVICE_NAME=svc)))"));
        CARRYING.put(DatabaseProduct.DB2, List.of(
                "jdbc:db2://h:50000/db:password=secret;", "jdbc:db2://h:50000/db:user=u;password=secret;", "jdbc:db2://h:50000/db:user=u;pwd=secret;",
                "jdbc:db2://h:50000/db:user=u;Password = secret;"));
        CLEAN.put(DatabaseProduct.DB2, List.of("jdbc:db2://h:50000/db", "jdbc:db2://h:50000/db:user=u;sslConnection=true;"));
        CARRYING.put(DatabaseProduct.H2, List.of("jdbc:h2:tcp://h/db;USER=u;PASSWORD=secret", "jdbc:h2:mem:x;PASSWORD=secret", "jdbc:h2:file:./x;user=u;password=secret"));
        CLEAN.put(DatabaseProduct.H2, List.of("jdbc:h2:mem:x", "jdbc:h2:tcp://h/db;USER=u"));
    }

    private static Stream<Arguments> cases(Map<DatabaseProduct,List<String>> urls) {
        return urls.entrySet().stream().flatMap(product -> product.getValue().stream().map(url -> Arguments.of(product.getKey(), url)));
    }

    static Stream<Arguments> carrying() {
        return cases(CARRYING);
    }

    static Stream<Arguments> clean() {
        return cases(CLEAN);
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0774")
    @EnumSource
    void everyProductNamedIsCoveredByAFormThatCarriesAndAFormThatDoesNot(DatabaseProduct product) {
        assertTrue(CARRYING.containsKey(product) && CLEAN.containsKey(product), "a URL case is missing for " + product);
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0775")
    @MethodSource("carrying")
    void theUrlOfEachProductThatCarriesAPasswordIsJudgedSo(DatabaseProduct product, String url) {
        assertEquals(product, DatabaseProduct.ofJdbcUrl(url), "the case belongs to the product it is listed under");
        assertTrue(JdbcUrlPassword.carriedBy(url));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0776")
    @MethodSource("clean")
    void theUrlOfEachProductWithNoPasswordIsNotJudgedToCarryOne(DatabaseProduct product, String url) {
        assertEquals(product, DatabaseProduct.ofJdbcUrl(url), "the case belongs to the product it is listed under");
        assertFalse(JdbcUrlPassword.carriedBy(url));
    }
}
