// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Driver;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.annotation.Isolation;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.TestPrivateStorage;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;

/**
 * How the product finds the driver of the user's database: the cases that need no database. The driver is a real {@link java.sql.Driver} ({@link FakeJdbcDriver}) packed into real
 * jars made here, and {@link JdbcDrivers} reads them. Cases:
 *
 * <pre>
 * d1  a jar with the java.sql.Driver service        the driver is found by ServiceLoader in a class loader of its own (not the application's), and takes its URL
 * d3  a URL no driver there takes                   DB_DRIVER_REJECTS_URL, which names the drivers that were found
 * d4  no driver at the path                         DB_DRIVER_NOT_FOUND for a path that is not there, a file that is no jar, a folder with no jar and a jar with no driver service
 * d5  the same path asked twice                     one class loader, the same driver instance
 * d6  the connection of the product                 ConfiguredDataSources.direct names the driver by the path and refuses a URL the driver does not take, before any connection
 * d7  the jars of a folder                         and no other file of it, are put on the class loader in the order of their names' code units, the order of every OS and file system (a Windows
 *                                                   Path sorts a before B, a Unix one B before a)
 * d9  two of them over one jar, one closed          the driver the closed one registered with DriverManager on loading is taken off, so nothing global holds its class loader; the other's driver, a class
 *                                                   of the same name, stays registered
 * d10 a search after the close                      refused: a class loader opened then would never be closed
 * </pre>
 */
@VeridgerKind("SEC")
class JdbcDriversTest {
    private static final String LOADER_NAME = "test-jdbc-driver";
    private static final String CLASS_ENTRY = "io/github/jaeseongs95/commons/database/jdbc/FakeJdbcDriver.class";
    private static final String FAKE_URL = FakeJdbcDriver.URL_PREFIX + "//127.0.0.1/app";

    /** A jar that holds the fake driver and announces it as a {@code java.sql.Driver} service. */
    static Path driverJar(Path folder, String name, boolean withService) throws IOException {
        Path jar = folder.resolve(name);
        try (InputStream compiled = FakeJdbcDriver.class.getResourceAsStream("FakeJdbcDriver.class"); OutputStream file = Files.newOutputStream(jar);
                JarOutputStream out = new JarOutputStream(file)) {
            assertNotNull(compiled, "the compiled fake driver is on the test classpath");
            out.putNextEntry(new JarEntry(CLASS_ENTRY));
            out.write(compiled.readAllBytes());
            out.closeEntry();
            if (withService) {
                out.putNextEntry(new JarEntry("META-INF/services/java.sql.Driver"));
                out.write(FakeJdbcDriver.class.getName().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return jar;
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0267")
    void d1ADriverJarIsReadByAClassLoaderOfItsOwnAndTheDriverTakesItsUrl(@TempDir Path folder) throws Exception {
        Path jar = driverJar(folder, "fake-driver.jar", true);
        try (JdbcDrivers drivers = new JdbcDrivers(LOADER_NAME, DriverCopies.temporaryFiles())) {
            Driver driver = drivers.find(jar, FAKE_URL);
            assertEquals(FakeJdbcDriver.class.getName(), driver.getClass().getName());
            assertNotSame(FakeJdbcDriver.class, driver.getClass(), "the driver is the jar's class, not the application's");
            assertEquals(LOADER_NAME, driver.getClass().getClassLoader().getName());
            assertTrue(driver.acceptsURL(FAKE_URL));
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0268")
    void d3AUrlNoDriverThereTakesIsRefusedAndTheDriversThatWereFoundAreNamed(@TempDir Path folder) throws IOException {
        Path jar = driverJar(folder, "fake-driver.jar", true);
        try (JdbcDrivers drivers = new JdbcDrivers(LOADER_NAME, DriverCopies.temporaryFiles())) {
            DatabaseException refused = assertThrows(DatabaseException.class, () -> drivers.find(jar, "jdbc:postgresql://127.0.0.1/app"));
            assertEquals(DatabaseFailure.DB_DRIVER_REJECTS_URL, refused.code());
            assertTrue(refused.getMessage().contains(FakeJdbcDriver.class.getName()), refused.getMessage());
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0269")
    void d4NoDriverAtThePathIsRefusedWithTheReason(@TempDir Path folder) throws IOException {
        Path plainFile = folder.resolve("notes.txt");
        Files.writeString(plainFile, "not a jar");
        Path emptyFolder = Files.createDirectory(folder.resolve("empty"));
        Path noService = driverJar(folder, "no-service.jar", false);
        try (JdbcDrivers drivers = new JdbcDrivers(LOADER_NAME, DriverCopies.temporaryFiles())) {
            for (Path path : new Path[] {folder.resolve("missing.jar"), emptyFolder}) {
                assertEquals(DatabaseFailure.DB_DRIVER_NOT_FOUND, assertThrows(DatabaseException.class, () -> drivers.find(path, FAKE_URL), path.toString()).code(), path.toString());
            }
            // A file is a jar whatever its name: the class loader reads what is in it, and a file that holds no driver service is a path with no driver.
            assertEquals(DatabaseFailure.DB_DRIVER_NOT_FOUND, assertThrows(DatabaseException.class, () -> drivers.find(plainFile, FAKE_URL)).code());
            assertEquals(DatabaseFailure.DB_DRIVER_NOT_FOUND, assertThrows(DatabaseException.class, () -> drivers.find(noService, FAKE_URL)).code());
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0270")
    void d5TheSamePathAskedTwiceIsReadOnce(@TempDir Path folder) throws IOException {
        Path jar = driverJar(folder, "fake-driver.jar", true);
        try (JdbcDrivers drivers = new JdbcDrivers(LOADER_NAME, DriverCopies.temporaryFiles())) {
            Driver first = drivers.find(jar, FAKE_URL);
            assertSame(first.getClass(), drivers.find(jar, FAKE_URL).getClass(), "the jar's driver class is loaded once");
            assertSame(first.getClass().getClassLoader(), drivers.find(folder.resolve(".").resolve("fake-driver.jar"), FAKE_URL).getClass().getClassLoader(), "the same location, spelled otherwise");
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0271")
    void d6TheConnectionOfTheProductRefusesAUrlTheDriverAtThePathDoesNotTake(@TempDir Path folder) throws IOException {
        Path jar = driverJar(folder, "fake-driver.jar", true);
        Path password = Files.writeString(folder.resolve("account.pw"), "secret\n");
        try (JdbcDrivers drivers = new JdbcDrivers(LOADER_NAME, DriverCopies.temporaryFiles())) {
            ConfiguredDataSources factory = new ConfiguredDataSources(drivers, new TestPrivateStorage(),
                    new DataSourceFactory(Isolation.DEFAULT, new DataSourceFactory.PoolSettings("test-pool", Duration.ofSeconds(1), Duration.ofSeconds(10))));
            DatabaseConnectionConfig config = new DatabaseConnectionConfig("jdbc:postgresql://127.0.0.1:5432/app", "app_owner", password, jar, DatabaseConnectionConfig.TlsPolicy.LOOPBACK_PLAINTEXT, 2, Set.of());
            DatabaseException refused = assertThrows(DatabaseException.class, () -> factory.direct(config));
            assertEquals(DatabaseFailure.DB_DRIVER_REJECTS_URL, refused.code());
            DatabaseException noPool = assertThrows(DatabaseException.class, () -> {
                try (var _ = factory.create(config, DataSourceFactory.PoolOptions.defaults())) {
                    fail("a pool was made for a URL the driver does not take");
                }
            });
            assertEquals(DatabaseFailure.DB_DRIVER_REJECTS_URL, noPool.code());
        }
    }

    /** The jars a class loader of {@link JdbcDrivers} reads, in its order; the drivers own the loader and close it. */
    private static List<String> jarNames(URLClassLoader driversLoader) {
        return java.util.Arrays.stream(driversLoader.getURLs()).map(url -> Path.of(java.net.URI.create(url.toString())).getFileName().toString()).toList();
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0272")
    void d7TheJarsOfAFolderAreReadInTheOrderOfTheirNamesCodeUnits(@TempDir Path folder) throws Exception {
        for (String name : List.of("a.jar", "B.jar", "_c.jar", "Z.jar", "B2.jar")) {
            driverJar(folder, name, true);
        }
        Files.writeString(folder.resolve("0-not-a-jar.txt"), "not a jar");
        try (JdbcDrivers drivers = new JdbcDrivers(LOADER_NAME, DriverCopies.temporaryFiles())) {
            List<String> read = jarNames(assertInstanceOf(URLClassLoader.class, drivers.find(folder, FAKE_URL).getClass().getClassLoader()));
            assertEquals(List.of("B.jar", "B2.jar", "Z.jar", "_c.jar", "a.jar"), read);
        }
    }

    /** Asks the driver's own class whether an instance of it is registered with {@link java.sql.DriverManager} ({@link FakeJdbcDriver#registeredHere()}), from its class loader. */
    private static boolean registered(Driver driver) throws ReflectiveOperationException {
        return (Boolean) driver.getClass().getMethod("registeredHere").invoke(null);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0273")
    void d10ASearchAfterTheCloseOpensNothing(@TempDir Path folder) throws IOException {
        Path jar = driverJar(folder, "fake-driver.jar", true);
        JdbcDrivers drivers = new JdbcDrivers(LOADER_NAME, DriverCopies.temporaryFiles());
        drivers.close();

        assertThrows(IllegalStateException.class, () -> drivers.find(jar, FAKE_URL));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0274")
    void d9OnlyTheDriversOfTheClosedOneAreTakenOff(@TempDir Path folder) throws Exception {
        Path jar = driverJar(folder, "fake-driver.jar", true);
        try (JdbcDrivers staying = new JdbcDrivers(LOADER_NAME, DriverCopies.temporaryFiles())) {
            Driver stays = staying.find(jar, FAKE_URL);
            Driver closed;
            try (JdbcDrivers closing = new JdbcDrivers(LOADER_NAME, DriverCopies.temporaryFiles())) {
                closed = closing.find(jar, FAKE_URL);
                assertTrue(registered(closed), "the jar's driver registered itself on loading, as a JDBC 4 driver does");
                assertNotSame(stays.getClass(), closed.getClass(), "two class loaders, two classes of the same name");
            }
            assertFalse(registered(closed));
            assertTrue(registered(stays), "the driver of the one still open stays registered");
        }
    }
}
