// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The settings of the test database and the ends of its resources, on nothing but fakes. */
@VeridgerKind("UNIT")
class DatabasePlumbingUnitTest {
    private static TestDatabaseSettings settings(String url) {
        return new TestDatabaseSettings(url, "owner", Path.of("password"), Path.of("driver"), Optional.empty(), Optional.empty());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0421")
    void theDatabaseOfAUrlIsReplacedOnlyInAPlainPostgresqlUrl() {
        TestDatabaseSettings plain = settings("jdbc:postgresql://h:5432/db?sslmode=require");
        assertEquals(Optional.of("db"), plain.baseDatabase());
        assertEquals("jdbc:postgresql://h:5432/db_c1?sslmode=require", plain.urlOf("db_c1"));
        assertThrows(IllegalArgumentException.class, () -> plain.urlOf("a/b"));

        for (String url : List.of("jdbc:mariadb://h/db", "jdbc:postgresql:db", "jdbc:postgresql://h/")) {
            assertEquals(Optional.empty(), settings(url).baseDatabase(), url);
            assertThrows(IllegalStateException.class, () -> settings(url).urlOf("x"), url);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0422")
    void theApplicationAccountIsCompleteAndPlain() {
        Path file = Path.of("password");
        assertThrows(IllegalStateException.class, () -> new TestDatabaseSettings("u", "o", file, file, Optional.of("app"), Optional.empty()));
        assertThrows(IllegalStateException.class, () -> new TestDatabaseSettings("u", "o", file, file, Optional.empty(), Optional.of(file)));
        assertThrows(IllegalStateException.class, () -> new TestDatabaseSettings("u", "o", file, file, Optional.of("a; DROP"), Optional.of(file)));
        assertDoesNotThrow(() -> new TestDatabaseSettings("u", "o", file, file, Optional.of("app_1"), Optional.of(file)));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0423")
    void aMissingPasswordFileIsNamed(@TempDir Path folder) throws IOException {
        Path missing = folder.resolve("absent");
        Map<String, String> values = Map.of("p.url", "jdbc:postgresql://h/db", "p.user", "owner", "p.passwordFile", missing.toString(), "p.driverPath", folder.toString());

        String message = assertThrows(IllegalStateException.class, () -> TestDatabaseSettings.from("p", "P", values::get, _ -> null)).getMessage();
        assertTrue(message.contains("p.passwordFile") && message.contains(missing.toString()), message);

        Files.createFile(missing);
        assertEquals(missing, TestDatabaseSettings.from("p", "P", values::get, _ -> null).passwordFile());
    }

    private static <T> T fake(Class<T> type, Map<String, SQLException> failing, List<String> calls) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (_, method, _) -> {
            calls.add(method.getName());
            SQLException failure = failing.get(method.getName());
            if (failure != null) {
                throw failure;
            }
            return "next".equals(method.getName()) ? false : null;
        }));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0424")
    void aFailedChoiceOfTheSchemaIsNotHiddenByTheClose() {
        SQLException choice = new SQLException("no such schema");
        SQLException close = new SQLException("close failed");
        List<String> calls = new ArrayList<>();
        Connection connection = fake(Connection.class, Map.of("setSchema", choice, "close", close), calls);
        DataSource target = (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(), new Class<?>[] {DataSource.class}, (_, _, _) -> connection);

        SQLException thrown = assertThrows(SQLException.class, () -> SchemaDataSource.of(target, "s").getConnection());

        assertSame(choice, thrown);
        assertArrayEquals(new Throwable[] {close}, thrown.getSuppressed());
        assertEquals(List.of("setSchema", "close"), calls);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0425")
    void aFailedReleaseDoesNotReplaceTheFailureOfTheWork() {
        SQLException release = new SQLException("release failed");
        Connection connection = fake(Connection.class, Map.of("prepareStatement", release), new ArrayList<>());
        IllegalStateException work = new IllegalStateException("work failed");

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> {
            try (SessionLock _ = new SessionLock(connection, 1, false)) {
                throw work;
            }
        });

        assertSame(work, thrown);
        assertArrayEquals(new Throwable[] {release}, thrown.getSuppressed());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0426")
    void aMissingRowIsAFailure() {
        ResultSet none = fake(ResultSet.class, Map.of(), new ArrayList<>());

        assertEquals("the query returned no row", assertThrows(SQLException.class, () -> SessionLock.requireRow(none)).getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0427")
    void everyStepRunsAndTheFirstFailureCarriesTheLaterOnes() {
        List<String> ran = new ArrayList<>();
        RuntimeException first = new RuntimeException("first");
        IOException later = new IOException("later");

        RuntimeException thrown = assertThrows(RuntimeException.class, () -> Closing.runAll(List.of(() -> {
            ran.add("a");
            throw first;
        }, () -> {
            ran.add("b");
            throw later;
        }, () -> ran.add("c"))));

        assertSame(first, thrown);
        assertArrayEquals(new Throwable[] {later}, thrown.getSuppressed());
        assertEquals(List.of("a", "b", "c"), ran);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0428")
    void aLeaseIsGivenBackAlthoughAResourceDoesNotClose() {
        List<String> ran = new ArrayList<>();
        RuntimeException stuck = new RuntimeException("pool stuck");
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), settings("jdbc:postgresql://h/db"))) {
            Lease lease = new Lease(databases, "jdbc:postgresql://h/db", () -> ran.add("released"));
            lease.closedAtTheEnd(() -> ran.add("opened first"));
            lease.closedAtTheEnd(() -> {
                throw stuck;
            });

            assertSame(stuck, assertThrows(RuntimeException.class, lease::close));
            assertEquals(List.of("opened first", "released"), ran);
            assertDoesNotThrow(lease::close);
            assertEquals(2, ran.size());
            assertThrows(IllegalStateException.class, lease::owner);
        }
    }
}
