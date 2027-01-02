// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipOutputStream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.base.Digests;
import io.github.jaeseongs95.commons.database.DatabaseException;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.test.FaultFileSystem;

/** A driver loaded from pinned jars: the digest, the private copy and the named class. The jars are those of {@link JdbcDriversTest}. */
@VeridgerKind("SEC")
class PinnedJdbcDriverTest {
    private static final String URL = FakeJdbcDriver.URL_PREFIX + "//127.0.0.1/app";

    /** The temporary copies, which remembers what it made. */
    private static final class Recording implements DriverCopies {
        private final DriverCopies files = DriverCopies.temporaryFiles();
        private final List<Path> folders = new ArrayList<>();
        private final List<Path> copies = new ArrayList<>();

        @Override
        public Path newFolder() throws IOException {
            Path folder = files.newFolder();
            folders.add(folder);
            return folder;
        }

        @Override
        public Path newFile(Path folder, String name) throws IOException {
            Path copy = files.newFile(folder, name);
            copies.add(copy);
            return copy;
        }

        @Override
        public void discard(Path fileOrFolder) throws IOException {
            files.discard(fileOrFolder);
        }

        private void assertNothingLeft() {
            for (Path made : copies) {
                assertFalse(Files.exists(made), made.toString());
            }
            for (Path made : folders) {
                assertFalse(Files.exists(made), made.toString());
            }
        }
    }

    private static String digest(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return HexFormat.of().formatHex(Digests.sha256(in));
        }
    }

    private static DriverRequest request(Path jar, String digest, @Nullable String className, @Nullable String url) {
        return new DriverRequest(List.of(new PinnedJar(jar, digest)), className, url);
    }

    private static void assertRefused(DriverFailure reason, JdbcDrivers drivers, DriverRequest request) {
        assertReason(reason, assertThrows(DatabaseException.class, () -> drivers.load(request), reason.name()));
    }

    /** The refusal of the request, after checking that it gives {@code reason}. */
    private static DatabaseException refusal(DriverFailure reason, JdbcDrivers drivers, DriverRequest request) {
        DatabaseException refused = assertThrows(DatabaseException.class, () -> drivers.load(request), reason.name());
        assertReason(reason, refused);
        return refused;
    }

    private static void assertReason(DriverFailure reason, DatabaseException refused) {
        assertEquals(reason, refused.details().get("reason"), refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0080")
    void theDriverRunsFromACopyThatClosingRemoves(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", true);
        Recording copier = new Recording();
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", copier)) {
            LoadedJdbcDriver loaded = drivers.load(new DriverRequest(List.of(new PinnedJar(jar, digest(jar))), FakeJdbcDriver.class.getName(), URL));
            Path copy = copier.copies.getFirst();
            Files.delete(jar);
            assertTrue(Files.exists(copy));

            loaded.close();
            loaded.close();

            assertFalse(Files.exists(copy));
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0081")
    void aSharedDriverEndsWithItsLastHolder(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", true);
        Recording copier = new Recording();
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", copier)) {
            DriverRequest request = new DriverRequest(List.of(new PinnedJar(jar, digest(jar))), null, URL);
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

    @Test
    @VeridgerCase("CF-TC-SEC-0082")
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

    @Test
    @VeridgerCase("CF-TC-SEC-0083")
    void aClassThatIsNoDriverAndAPathThatIsNotNormalizedAreRefused(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", false);
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", DriverCopies.temporaryFiles())) {
            String digest = digest(jar);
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

    @Test
    @VeridgerCase("CF-TC-SEC-0084")
    void whatIsNoJarIsRefused(@TempDir Path folder) throws IOException {
        Path text = Files.writeString(folder.resolve("not-a-zip.jar"), "plain text");
        Path empty = folder.resolve("empty.jar");
        new ZipOutputStream(Files.newOutputStream(empty)).close();
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", DriverCopies.temporaryFiles())) {
            String noDigest = "0".repeat(64);
            for (PinnedJar pinned : new PinnedJar[] {new PinnedJar(folder, noDigest), new PinnedJar(folder.resolve("missing.jar"), noDigest),
                    new PinnedJar(text, digest(text)), new PinnedJar(empty, digest(empty))}) {
                DriverRequest request = new DriverRequest(List.of(pinned), FakeJdbcDriver.class.getName(), URL);
                assertEquals(DatabaseFailure.DB_DRIVER_NOT_FOUND, assertThrows(DatabaseException.class, () -> drivers.load(request), pinned.jar().toString()).code());
            }
        }
    }

    /** Loads a jar that {@code change} changes between the last byte read and the second look at the open file. */
    private static void assertRefusedWhenChanged(Path jar, FaultFileSystem.Meanwhile change) {
        AtomicBoolean opened = new AtomicBoolean();
        Predicate<Path> secondLook = FaultFileSystem.nth(2, path -> opened.get() && jar.equals(path));
        try (FaultFileSystem faults = new FaultFileSystem(FileSystems.getDefault());
                JdbcDrivers drivers = new JdbcDrivers("pinned", DriverCopies.temporaryFiles())) {
            faults.failing(FaultFileSystem.Operation.READ, path -> {
                opened.compareAndSet(false, jar.equals(path));
                return false;
            });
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

            DatabaseException refused = refusal(DriverFailure.CHANGED_WHILE_READ, drivers, request(faults.wrap(jar), "0".repeat(64), null, URL));

            assertTrue(refused.getMessage().contains("changed"), refused.getMessage());
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0085")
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

    @Test
    @VeridgerCase("CF-TC-SEC-0086")
    void aJarThatCannotBeReadIsNotCopied(@TempDir Path folder) throws IOException {
        Path jar = Files.write(folder.resolve("driver.jar"), new byte[16]);
        Recording copier = new Recording();
        try (FaultFileSystem unreadable = new FaultFileSystem(FileSystems.getDefault()).failing(FaultFileSystem.Operation.READ, jar::equals);
                FaultFileSystem swapped = new FaultFileSystem(FileSystems.getDefault()).others(jar::equals);
                JdbcDrivers drivers = new JdbcDrivers("pinned", copier)) {
            assertRefused(DriverFailure.CANNOT_READ, drivers, request(unreadable.wrap(jar), "0".repeat(64), null, URL));
            assertRefused(DriverFailure.MISSING, drivers, request(swapped.wrap(jar), "0".repeat(64), null, URL));
            copier.assertNothingLeft();
        }
    }

    // TODO-CASE 열고 난 뒤 일반 파일이 아닌 것은 읽지 않음
    @Test
    void whatIsNoRegularFileOnceOpenedIsRefused(@TempDir Path folder) throws IOException {
        Path jar = Files.write(folder.resolve("driver.jar"), new byte[16]);
        Recording copier = new Recording();
        try (FaultFileSystem swapped = new FaultFileSystem(FileSystems.getDefault()).others(FaultFileSystem.nth(3, jar::equals));
                JdbcDrivers drivers = new JdbcDrivers("pinned", copier)) {
            assertRefused(DriverFailure.NOT_REGULAR, drivers, request(swapped.wrap(jar), "0".repeat(64), null, URL));
            copier.assertNothingLeft();
        }
    }

    // TODO-CASE 읽을 권한이 없는 jar 거절
    @Test
    void aJarWithoutReadAccessIsRefused(@TempDir Path folder) throws IOException {
        Path jar = Files.write(folder.resolve("driver.jar"), new byte[16]);
        try (FaultFileSystem denied = new FaultFileSystem(FileSystems.getDefault()).failing(FaultFileSystem.Operation.ACCESS, jar::equals);
                JdbcDrivers drivers = new JdbcDrivers("pinned", DriverCopies.temporaryFiles())) {
            assertRefused(DriverFailure.UNREADABLE, drivers, request(denied.wrap(jar), "0".repeat(64), null, URL));
        }
    }

    // TODO-CASE 사본 폴더를 못 만들거나 사본을 못 쓰면 원본을 건드리지 않고 남김없이 거절
    @Test
    void aCopyThatCannotBeMadeOrWrittenLeavesTheJarAsItWas(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", true);
        byte[] before = Files.readAllBytes(jar);
        DriverRequest request = request(jar, digest(jar), null, URL);
        Recording recording = new Recording();
        DriverCopies noFolder = new DriverCopies() {
            @Override
            public Path newFolder() throws IOException {
                throw new IOException("no folder");
            }

            @Override
            public Path newFile(Path made, String name) throws IOException {
                return recording.newFile(made, name);
            }

            @Override
            public void discard(Path made) throws IOException {
                recording.discard(made);
            }
        };
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", noFolder)) {
            assertRefused(DriverFailure.COPY_NOT_MADE, drivers, request);
        }

        try (FaultFileSystem faults = new FaultFileSystem(FileSystems.getDefault()).failing(FaultFileSystem.Operation.WRITE, _ -> true)) {
            DriverCopies unwritable = new DriverCopies() {
                @Override
                public Path newFolder() throws IOException {
                    return recording.newFolder();
                }

                @Override
                public Path newFile(Path made, String name) throws IOException {
                    return faults.wrap(recording.newFile(made, name));
                }

                @Override
                public void discard(Path made) throws IOException {
                    recording.discard(made);
                }
            };
            try (JdbcDrivers drivers = new JdbcDrivers("pinned", unwritable)) {
                assertRefused(DriverFailure.COPY_NOT_WRITTEN, drivers, request);
            }
        }

        recording.assertNothingLeft();
        assertArrayEquals(before, Files.readAllBytes(jar));
    }

    // TODO-CASE 거절마다 사유와 세부 값을 알림
    @Test
    void everyRefusalSaysWhy(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", true);
        Path silent = JdbcDriversTest.driverJar(folder, "silent.jar", false);
        Path broken = jarOf(folder.resolve("broken.jar"), null, BrokenDriver.class, BrokenDriver.NoConstructor.class, BrokenDriver.Failing.class,
                BrokenDriver.Unsure.class);
        Path text = Files.writeString(folder.resolve("text.jar"), "plain text");
        Path empty = folder.resolve("empty.jar");
        new ZipOutputStream(Files.newOutputStream(empty)).close();
        String fake = FakeJdbcDriver.class.getName();
        String none = "0".repeat(64);
        Recording copier = new Recording();
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", copier)) {
            assertRefused(DriverFailure.NOT_ABSOLUTE, drivers, request(Path.of("driver.jar"), none, fake, URL));
            assertRefused(DriverFailure.DOT_SEGMENTS, drivers, request(folder.resolve(".").resolve("driver.jar"), none, fake, URL));
            assertRefused(DriverFailure.IS_DIRECTORY, drivers, request(folder, none, fake, URL));
            assertRefused(DriverFailure.MISSING, drivers, request(folder.resolve("missing.jar"), none, fake, URL));
            assertRefused(DriverFailure.MISSING, drivers, new DriverRequest(List.of(), fake, URL));
            DatabaseException other = refusal(DriverFailure.DIGEST_MISMATCH, drivers, request(jar, none, fake, URL));
            assertEquals(none, other.details().get("expected"));
            assertEquals(digest(jar), other.details().get("actual"));
            assertEquals(jar, other.details().get("jar"));
            assertRefused(DriverFailure.NOT_ARCHIVE, drivers, request(text, digest(text), fake, URL));
            assertRefused(DriverFailure.EMPTY_ARCHIVE, drivers, request(empty, digest(empty), fake, URL));
            assertRefused(DriverFailure.CLASS_NOT_IN_JAR, drivers, request(jar, digest(jar), "no.such.Driver", URL));
            assertRefused(DriverFailure.NOT_A_DRIVER, drivers, request(jar, digest(jar), "java.lang.String", URL));
            assertRefused(DriverFailure.NO_CONSTRUCTOR, drivers, request(broken, digest(broken), BrokenDriver.NoConstructor.class.getName(), URL));
            assertRefused(DriverFailure.NOT_INSTANTIABLE, drivers, request(broken, digest(broken), BrokenDriver.Failing.class.getName(), URL));
            assertRefused(DriverFailure.URL_UNREADABLE, drivers, request(broken, digest(broken), BrokenDriver.Unsure.class.getName(), URL));
            assertRefused(DriverFailure.NO_SERVICE, drivers, request(silent, digest(silent), null, URL));
            DatabaseException refused = refusal(DriverFailure.URL_REFUSED, drivers, request(jar, digest(jar), null, "jdbc:other:x?password=hidden"));
            assertEquals(DatabaseFailure.DB_DRIVER_REJECTS_URL, refused.code());
            assertNotNull(refused.details().get("url"), "the refused URL is told");
            assertFalse(String.valueOf(refused.details().get("url")).contains("hidden"), "the URL is shown masked");
            copier.assertNothingLeft();

            // a refused request is not kept: the same jar serves the next one
            drivers.load(request(jar, digest(jar), null, URL)).close();
            copier.assertNothingLeft();
        }
    }

    // TODO-CASE URL 없이 지정한 드라이버 클래스를 적재
    @Test
    void aNamedDriverIsLoadedWithoutAUrlAndARequestWithNeitherIsNone(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", false);
        String digest = digest(jar);
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", DriverCopies.temporaryFiles());
                LoadedJdbcDriver loaded = drivers.load(request(jar, digest, FakeJdbcDriver.class.getName(), null))) {
            assertEquals(FakeJdbcDriver.class.getName(), loaded.driver().getClass().getName());
        }
        assertThrows(IllegalArgumentException.class, () -> request(jar, digest, null, null));
    }

    // TODO-CASE 한 요청의 jar를 원래 이름으로 한 폴더에 복사하고 그 안을 가리키는 Class-Path만 받음
    @Test
    void theJarsOfARequestShareOneFolderAndAClassPathStaysInIt(@TempDir Path folder) throws IOException {
        Path main = jarOf(folder.resolve("main.jar"), "helper.jar absent.jar sub/../helper.jar", FakeJdbcDriver.class);
        Path helper = jarOf(folder.resolve("helper.jar"), null);
        Recording copier = new Recording();
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", copier);
                LoadedJdbcDriver loaded = drivers.load(new DriverRequest(List.of(new PinnedJar(main, digest(main)), new PinnedJar(helper, digest(helper))),
                        FakeJdbcDriver.class.getName(), URL))) {
            assertEquals(FakeJdbcDriver.class.getName(), loaded.driver().getClass().getName());
            assertEquals(1, copier.folders.size());
            assertEquals(List.of("main.jar", "helper.jar"), copier.copies.stream().map(copy -> String.valueOf(copy.getFileName())).toList());
            assertTrue(copier.copies.stream().allMatch(copy -> copier.folders.getFirst().equals(copy.getParent())));
        }
    }

    // TODO-CASE 사본 폴더 밖을 가리키는 Class-Path 거절
    @ParameterizedTest
    @ValueSource(strings = {"../x.jar", "/abs.jar", "file:///x.jar", "http://example.invalid/x.jar", "%2e%2e/x.jar", "sub/../../x.jar", "..%2Fx.jar"})
    void aClassPathThatLeavesTheFolderIsRefused(String name, @TempDir Path folder) throws IOException {
        Path jar = jarOf(folder.resolve("driver.jar"), name, FakeJdbcDriver.class);
        Recording copier = new Recording();
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", copier)) {
            assertRefused(DriverFailure.CLASS_PATH_OUTSIDE, drivers, request(jar, digest(jar), FakeJdbcDriver.class.getName(), URL));
            copier.assertNothingLeft();
        }
    }

    // TODO-CASE 등록용 확인은 사본의 digest를 돌려주고 아무것도 남기지 않음
    @Test
    void describingAJarGivesItsDigestAndKeepsNothing(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", true);
        Recording copier = new Recording();
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", copier)) {
            assertEquals(List.of(new PinnedJar(jar, digest(jar))), drivers.describe(List.of(jar), null, URL));
            copier.assertNothingLeft();
            DatabaseException refused = assertThrows(DatabaseException.class, () -> drivers.describe(List.of(jar), null, "jdbc:other:x"));
            assertEquals(DriverFailure.URL_REFUSED, refused.details().get("reason"));
            copier.assertNothingLeft();
        }
    }

    // TODO-CASE 사본을 못 지워도 거절의 원래 이유를 지킴
    @Test
    void aCopyThatCannotBeRemovedDoesNotHideTheReason(@TempDir Path folder) throws IOException {
        Path jar = JdbcDriversTest.driverJar(folder, "driver.jar", true);
        Recording recording = new Recording();
        DriverCopies kept = unremovable(recording);
        try (JdbcDrivers drivers = new JdbcDrivers("pinned", kept)) {
            DatabaseException refused = refusal(DriverFailure.DIGEST_MISMATCH, drivers, request(jar, "0".repeat(64), null, URL));

            assertEquals(DatabaseFailure.DB_DRIVER_DIGEST_MISMATCH, refused.code());
            assertEquals(1, refused.getSuppressed().length);
        }
    }

    // TODO-CASE 드라이버 위치의 jar 목록과 빈 위치 거절, 없는 사본 지우기
    @Test
    void aLocationWithoutAJarIsRefusedAndAGoneCopyIsNoFailure(@TempDir Path folder) throws IOException {
        for (Path location : new Path[] {folder, folder.resolve("missing.jar")}) {
            DatabaseException refused = assertThrows(DatabaseException.class, () -> JdbcDrivers.jarsAt(location));
            assertEquals(DriverFailure.MISSING, refused.details().get("reason"));
        }
        DriverCopies.temporaryFiles().discard(folder.resolve("gone.jar"));
    }

    /** Copies that are made and removed, and whose removal then reports a failure. */
    private static DriverCopies unremovable(Recording recording) {
        return new DriverCopies() {
            @Override
            public Path newFolder() throws IOException {
                return recording.newFolder();
            }

            @Override
            public Path newFile(Path made, String name) throws IOException {
                return recording.newFile(made, name);
            }

            @Override
            public void discard(Path made) throws IOException {
                recording.discard(made);
                throw new IOException("cannot remove");
            }
        };
    }

    /** A jar of the classes, with {@code classPath} as the {@code Class-Path} of its manifest. */
    private static Path jarOf(Path jar, @Nullable String classPath, Class<?>... classes) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (classPath != null) {
            manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, classPath);
        }
        try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file, manifest)) {
            for (Class<?> type : classes) {
                String entry = type.getName().replace('.', '/') + ".class";
                try (InputStream compiled = type.getClassLoader().getResourceAsStream(entry)) {
                    assertNotNull(compiled, entry);
                    out.putNextEntry(new JarEntry(entry));
                    compiled.transferTo(out);
                    out.closeEntry();
                }
            }
        }
        return jar;
    }
}
