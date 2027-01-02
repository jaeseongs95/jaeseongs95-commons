// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.test.FaultFileSystem;

/** A driver loaded from pinned jars: the digest, the private copy and the named class. The jars are those of {@link JdbcDriversTest}. */
class PinnedJdbcDriverTest {
    private static final String URL = FakeJdbcDriver.URL_PREFIX + "//127.0.0.1/app";

    /** The default copier, which remembers the copies it made. */
    private static final class Recording implements JarCopier {
        private final JarCopier files = JarCopier.temporaryFiles();
        private final List<Path> copies = new ArrayList<>();

        @Override
        public Path copy(Path source) throws IOException {
            Path copy = files.copy(source);
            copies.add(copy);
            return copy;
        }

        @Override
        public void discard(Path copy) throws IOException {
            files.discard(copy);
        }
    }

    // TODO-CASE the driver is read from a private copy, which closing the driver removes
    @Test
    void theDriverRunsFromACopyThatClosingRemoves(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", true);
        Recording copier = new Recording();
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", copier)) {
            LoadedJdbcDriver loaded = drivers.load(new DriverRequest(List.of(new PinnedJar(jar, drivers.digestOf(jar))), FakeJdbcDriver.class.getName(), URL));
            Path copy = copier.copies.getFirst();
            Files.delete(jar);
            assertTrue(Files.exists(copy));

            loaded.close();
            loaded.close();

            assertFalse(Files.exists(copy));
        }
    }

    // TODO-CASE two that hold the same driver share one copy, which stays until the second of them closes
    @Test
    void aSharedDriverEndsWithItsLastHolder(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", true);
        Recording copier = new Recording();
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", copier)) {
            DriverRequest request = new DriverRequest(List.of(new PinnedJar(jar, drivers.digestOf(jar))), null, URL);
            LoadedJdbcDriver first = drivers.load(request);
            LoadedJdbcDriver second = drivers.load(request);
            Path copy = copier.copies.getFirst();

            first.close();
            first.close();
            assertTrue(Files.exists(copy));

            second.close();
            assertFalse(Files.exists(copy));
        }
    }

    // TODO-CASE a jar without the pinned digest is refused and its copy removed
    @Test
    void anotherDigestIsRefused(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", true);
        Recording copier = new Recording();
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", copier)) {
            DriverRequest request = new DriverRequest(List.of(new PinnedJar(jar, "0".repeat(64))), null, URL);

            DatabaseException refused = assertThrows(DatabaseException.class, () -> drivers.load(request));

            assertEquals(DatabaseFailure.DB_DRIVER_DIGEST_MISMATCH, refused.code());
            assertFalse(Files.exists(copier.copies.getFirst()));
        }
    }

    // TODO-CASE a named class that is not in the jar or is no driver, and a relative or dotted path, are refused
    @Test
    void aClassThatIsNoDriverAndAPathThatIsNotNormalizedAreRefused(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", false);
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", JarCopier.temporaryFiles())) {
            String digest = drivers.digestOf(jar);
            for (String className : new String[] {"no.such.Driver", "java.lang.String"}) {
                DriverRequest request = new DriverRequest(List.of(new PinnedJar(jar, digest)), className, URL);
                assertEquals(DatabaseFailure.DB_DRIVER_NOT_FOUND, assertThrows(DatabaseException.class, () -> drivers.load(request), className).code());
            }
            Path dotted = folder.resolve(".").resolve("driver.jar");
            for (Path path : new Path[] {dotted, Path.of("driver.jar")}) {
                DriverRequest request = new DriverRequest(List.of(new PinnedJar(path, digest)), FakeJdbcDriver.class.getName(), URL);
                assertEquals(DatabaseFailure.DB_DRIVER_NOT_FOUND, assertThrows(DatabaseException.class, () -> drivers.load(request), path.toString()).code());
            }
        }
    }

    // TODO-CASE a folder, a missing file, a file that is no archive and an empty archive are refused
    @Test
    void whatIsNoJarIsRefused(@TempDir Path folder) throws IOException {
        Path text = Files.writeString(folder.resolve("not-a-zip.jar"), "plain text");
        Path empty = folder.resolve("empty.jar");
        new ZipOutputStream(Files.newOutputStream(empty)).close();
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", JarCopier.temporaryFiles())) {
            String noDigest = "0".repeat(64);
            for (PinnedJar pinned : new PinnedJar[] {new PinnedJar(folder, noDigest), new PinnedJar(folder.resolve("missing.jar"), noDigest),
                    new PinnedJar(text, drivers.digestOf(text)), new PinnedJar(empty, drivers.digestOf(empty))}) {
                DriverRequest request = new DriverRequest(List.of(pinned), FakeJdbcDriver.class.getName(), URL);
                assertEquals(DatabaseFailure.DB_DRIVER_NOT_FOUND, assertThrows(DatabaseException.class, () -> drivers.load(request), pinned.jar().toString()).code());
            }
        }
    }

    /** Copies a jar that {@code change} changes between the last byte read and the second look at the file. */
    private static void assertRefusedWhenChanged(Path jar, FaultFileSystem.Meanwhile change) throws IOException {
        Predicate<Path> secondLook = FaultFileSystem.nth(2, jar::equals);
        try (FaultFileSystem faults = new FaultFileSystem(FileSystems.getDefault())) {
            faults.failing(FaultFileSystem.Operation.READ_ATTRIBUTES, path -> {
                if (secondLook.test(path)) {
                    try {
                        change.on(path);
                    } catch (IOException failure) {
                        throw new UncheckedIOException(failure);
                    }
                }
                return false;
            });

            IOException refused = assertThrows(IOException.class, () -> JarCopier.temporaryFiles().copy(faults.wrap(jar)));

            assertTrue(refused.getMessage().contains("changed"), refused.getMessage());
        }
    }

    // TODO-CASE a jar whose modification time or size changes while it is copied is refused
    @Test
    void aJarThatChangesWhileItIsCopiedIsRefused(@TempDir Path folder) throws IOException {
        Path touched = Files.write(folder.resolve("touched.jar"), new byte[1024]);
        FileTime later = FileTime.fromMillis(Files.getLastModifiedTime(touched).toMillis() + 2_000);
        assertRefusedWhenChanged(touched, file -> Files.setLastModifiedTime(file, later));

        Path grown = Files.write(folder.resolve("grown.jar"), new byte[1024]);
        FileTime before = Files.getLastModifiedTime(grown);
        // The modification time is put back: only the size tells that the file changed.
        assertRefusedWhenChanged(grown, file -> {
            Files.write(file, new byte[] {1}, StandardOpenOption.APPEND);
            Files.setLastModifiedTime(file, before);
        });
    }

    // TODO-CASE a jar that cannot be read, or is no regular file once open, is not copied
    @Test
    void aJarThatCannotBeReadIsNotCopied(@TempDir Path folder) throws IOException {
        Path jar = Files.write(folder.resolve("driver.jar"), new byte[16]);
        try (FaultFileSystem unreadable = new FaultFileSystem(FileSystems.getDefault()).failing(FaultFileSystem.Operation.READ, jar::equals);
                FaultFileSystem swapped = new FaultFileSystem(FileSystems.getDefault()).others(jar::equals)) {
            assertThrows(IOException.class, () -> JarCopier.temporaryFiles().copy(unreadable.wrap(jar)));
            assertThrows(IOException.class, () -> JarCopier.temporaryFiles().copy(swapped.wrap(jar)));
        }
    }
}
