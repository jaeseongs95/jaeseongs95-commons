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
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;

import javax.sql.DataSource;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.Awaiting;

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
        assertThrows(IllegalArgumentException.class, () -> plain.urlOf("base; DROP"));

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

        Files.writeString(missing, "public-test-value");
        assertEquals(missing, TestDatabaseSettings.from("p", "P", values::get, _ -> null).passwordFile());
    }

    /** What a fake does when one of its interface's methods is called. */
    private interface Answer {
        @Nullable Object to(Method method, Object @Nullable [] arguments) throws Throwable;
    }

    /** A fake of {@code type}: it is equal to itself alone, and {@code answer} takes the calls of the interface's own methods. */
    private static <T> T fake(Class<T> type, Answer answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, arguments) -> switch (method.getName()) {
            case "equals" -> proxy == arguments[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> "fake " + type.getSimpleName();
            default -> answer.to(method, arguments);
        }));
    }

    private static <T> T fake(Class<T> type, Map<String, SQLException> failing, List<String> calls) {
        return fake(type, (method, _) -> {
            calls.add(method.getName());
            SQLException failure = failing.get(method.getName());
            if (failure != null) {
                throw failure;
            }
            return "next".equals(method.getName()) ? false : null;
        });
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0424")
    void aFailedChoiceOfTheSchemaIsNotHiddenByTheClose() {
        SQLException choice = new SQLException("no such schema");
        SQLException close = new SQLException("close failed");
        List<String> calls = new ArrayList<>();
        DataSource target = fake(DataSource.class, (_, _) -> fake(Connection.class, Map.of("setSchema", choice, "close", close), calls));

        SQLException thrown = assertThrows(SQLException.class, () -> SchemaDataSource.of(target, "s").getConnection());

        assertSame(choice, thrown);
        assertArrayEquals(new Throwable[] {close}, thrown.getSuppressed());
        assertEquals(List.of("setSchema", "close"), calls);
    }

    // TODO-CASE 계정을 준 getConnection에서도 스키마 거절이 그대로 던져지고 연결을 닫음
    @Test
    void aRefusedSchemaIsThrownForAConnectionOfAnotherAccountToo() {
        SQLException choice = new SQLException("no such schema");
        List<String> calls = new ArrayList<>();
        DataSource target = fake(DataSource.class, (_, _) -> fake(Connection.class, Map.of("setSchema", choice), calls));

        assertSame(choice, assertThrows(SQLException.class, () -> SchemaDataSource.of(target, "s").getConnection("another", "word")));
        assertEquals(List.of("setSchema", "close"), calls);
    }

    // TODO-CASE 데이터베이스 목록을 읽지 못한 청소는 아무것도 버리지 않고 그 실패를 던짐
    @Test
    void aSweepThatCannotReadTheListDropsNothing() throws SQLException {
        SQLException unread = new SQLException("the list cannot be read");
        List<String> calls = new ArrayList<>();
        // One name is read, of a copy that a sweep would drop, and then the list fails.
        int[] rows = {0};
        try (ResultSet names = fake(ResultSet.class, (method, _) -> switch (method.getName()) {
                    case "next" -> {
                        if (rows[0]++ == 0) {
                            yield true;
                        }
                        throw unread;
                    }
                    case "getString" -> "db_c0000000000000001";
                    default -> null;
                });
                PreparedStatement query = fake(PreparedStatement.class, (method, _) -> "executeQuery".equals(method.getName()) ? names : null);
                Connection connection = fake(Connection.class, (method, _) -> {
                    calls.add(method.getName());
                    return "prepareStatement".equals(method.getName()) ? query : null;
                });
                TestDatabases databases = new TestDatabases(new LeaseTestProfile(), settings("jdbc:postgresql://h/db"))) {
            assertSame(unread, assertThrows(SQLException.class, () -> new PostgresClones(databases, "db").sweep(connection)));

            // The one call on the connection asked for the list: no lock was taken and nothing was dropped.
            assertEquals(List.of("prepareStatement"), calls);
        }
    }

    // TODO-CASE 스키마를 고를 때의 unchecked 실패도 연결을 닫고 원래 실패를 던짐
    @Test
    void anUncheckedFailureOfTheSchemaClosesTheConnection() {
        IllegalStateException choice = new IllegalStateException("no such schema");
        List<String> calls = new ArrayList<>();
        DataSource target = fake(DataSource.class, (_, _) -> fake(Connection.class, (method, _) -> {
            calls.add(method.getName());
            if ("setSchema".equals(method.getName())) {
                throw choice;
            }
            return null;
        }));

        assertSame(choice, assertThrows(IllegalStateException.class, () -> SchemaDataSource.of(target, "s").getConnection()));
        assertEquals(List.of("setSchema", "close"), calls);
    }

    // TODO-CASE 계정을 준 getConnection도 스키마를 고르고 계정을 대상에 넘김
    @Test
    void aConnectionOfAnotherAccountIsPutIntoTheSchemaToo() throws SQLException {
        List<String> calls = new ArrayList<>();
        Connection connection = fake(Connection.class, Map.of(), calls);
        List<Object> given = new ArrayList<>();
        DataSource target = fake(DataSource.class, (_, arguments) -> {
            given.addAll(List.of(Objects.requireNonNull(arguments, "arguments")));
            return connection;
        });

        assertSame(connection, SchemaDataSource.of(target, "s").getConnection("another", "word"));
        assertEquals(List.of("another", "word"), given);
        assertEquals(List.of("setSchema"), calls);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0425")
    void aFailedReleaseDoesNotReplaceTheFailureOfTheWork() {
        SQLException release = new SQLException("release failed");
        IllegalStateException work = new IllegalStateException("work failed");

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> {
            try (Connection connection = fake(Connection.class, Map.of("prepareStatement", release), new ArrayList<>());
                    SessionLock _ = new SessionLock(connection, 1, false)) {
                throw work;
            }
        });

        assertSame(work, thrown);
        assertArrayEquals(new Throwable[] {release}, thrown.getSuppressed());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0426")
    void aMissingRowIsAFailure() throws SQLException {
        try (ResultSet none = fake(ResultSet.class, Map.of(), new ArrayList<>())) {
            assertEquals("the query returned no row", assertThrows(SQLException.class, () -> SessionLock.requireRow(none)).getMessage());
        }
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

    @Test
    // TODO-CASE A lease closes its pools, then gives the database back, and returns its reserved connections last.
    void theReservedConnectionsAreReturnedAfterTheDatabase() {
        List<String> ran = new ArrayList<>();
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), settings("jdbc:postgresql://h/db"))) {
            Lease lease = new Lease(databases, "jdbc:postgresql://h/db", () -> ran.add("database"));
            lease.returnsAtTheEnd(() -> ran.add("connections"));
            lease.closedAtTheEnd(() -> ran.add("pool"));

            lease.close();

            assertEquals(List.of("pool", "database", "connections"), ran);
        }
    }

    @Test
    // TODO-CASE A second close of a lease returns only when the first has given the database back.
    void aSecondCloseWaitsForTheFirst() throws InterruptedException {
        List<String> ran = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch giving = new CountDownLatch(1);
        CountDownLatch mayEnd = new CountDownLatch(1);
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), settings("jdbc:postgresql://h/db"))) {
            Lease lease = new Lease(databases, "jdbc:postgresql://h/db", () -> {
                giving.countDown();
                mayEnd.await();
                ran.add("database");
            });
            Thread first = Thread.ofPlatform().start(lease::close);
            giving.await();
            Thread second = Thread.ofPlatform().start(() -> {
                lease.close();
                ran.add("second returned");
            });
            Awaiting.until(() -> second.getState() == Thread.State.WAITING || second.getState() == Thread.State.TERMINATED, Duration.ofSeconds(60), "the second close");

            mayEnd.countDown();
            first.join();
            second.join();

            assertEquals(List.of("database", "second returned"), ran);
        }
    }

    @Test
    // TODO-CASE The pool of the application account counts against that account's limit, not the owner's.
    void eachAccountHasItsOwnCountOfConnections() {
        Path file = Path.of("password");
        TestDatabaseSettings both = new TestDatabaseSettings("jdbc:postgresql://h/db", "owner", file, Path.of("driver"), Optional.of("app"), Optional.of(file));
        LeaseTestProfile profile = new LeaseTestProfile();
        // Exactly what one lease needs of each account: together they are more than either limit.
        ConnectionLimits limits = new ConnectionLimits(3 + profile.poolSize(), profile.appPoolSize(), Integer.MAX_VALUE);
        try (TestDatabases databases = new TestDatabases(profile, both, true, limits)) {
            assertDoesNotThrow(() -> databases.reserveForLease().close());
            String message = assertThrows(IllegalStateException.class, () -> databases.reserve(0, profile.appPoolSize() + 1)).getMessage();
            assertTrue(message.contains("the account app"), message);
        }
    }

    @Test
    // TODO-CASE The limits of PostgreSQL keep two connections free, and a database's limit counts only for a lease on that database.
    void theLimitsOfTheServerAreReadForWhereTheLeaseIs() {
        assertEquals(new ConnectionLimits(8, 3, Integer.MAX_VALUE), ConnectionLimits.of(10, 5, 5, false));
        assertEquals(new ConnectionLimits(Integer.MAX_VALUE, Integer.MAX_VALUE, 3), ConnectionLimits.of(-1, -1, 5, true));
        assertEquals(new ConnectionLimits(0, 0, Integer.MAX_VALUE), ConnectionLimits.of(1, 0, -1, true));
    }

    @Test
    // TODO-CASE The database of a JDBC URL is named for messages without anything of the URL's options.
    void theDatabaseOfAUrlIsNamedWithoutItsOptions() {
        Map<String, String> names = Map.of(
                "jdbc:postgresql://h:5432/db?password=a/b", "db",
                "jdbc:db2://h:50000/DB:currentSchema=S;", "DB",
                "jdbc:sqlserver://h:1433;databaseName=db;password=x", "db",
                "jdbc:oracle:thin:@//h:1521/SERVICE", "SERVICE",
                "jdbc:h2:mem:memory", "memory");

        names.forEach((url, name) -> assertEquals(name, TestDatabaseSettings.databaseName(url), url));
    }

    @Test
    // TODO-CASE closePools는 임대가 연 것만 닫고 DB와 임대의 예약 연결은 close까지 둠
    void closingThePoolsKeepsTheDatabaseAndTheReservedConnections() {
        List<String> ran = new ArrayList<>();
        try (TestDatabases databases = new TestDatabases(new LeaseTestProfile(), settings("jdbc:postgresql://h/db"))) {
            Lease lease = new Lease(databases, "jdbc:postgresql://h/db", () -> ran.add("database"));
            lease.returnsAtTheEnd(() -> ran.add("connections"));
            lease.closedAtTheEnd(() -> ran.add("pool"));

            lease.closePools();

            assertEquals(List.of("pool"), ran);
            lease.close();
            assertEquals(List.of("pool", "database", "connections"), ran);
            assertThrows(IllegalStateException.class, lease::closePools);
        }
    }
}
