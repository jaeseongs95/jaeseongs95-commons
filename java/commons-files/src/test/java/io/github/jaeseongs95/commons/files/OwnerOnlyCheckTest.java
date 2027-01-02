// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** The check of a folder or a file that holds a secret: looking ({@link OwnerOnly#inspect}) changes nothing and fixing ({@link OwnerOnly#repair}) is its own call. */
@VeridgerKind("UNIT")
class OwnerOnlyCheckTest {
    private static final String PREFIX = ".owner-probe-test-";

    @TempDir
    Path temporary;

    private static OwnerOnly userAlone(Path path) throws IOException {
        return new OwnerOnly(AccessPolicy.ownedBy(OwnerOnly.ownerOfNewFiles(path, PREFIX), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0655")
    void aFileThatAnotherAccountWasGivenAccessToIsFoundAndSetBackToTheUserAlone() throws IOException {
        Path file = Files.writeString(temporary.resolve("token"), "secret");
        OwnerOnly protection = userAlone(file);
        protection.repair(file, false);
        assertEquals(List.of(), protection.inspect(file, false));
        ForeignAccess.grantRead(file);

        assertFalse(protection.inspect(file, false).isEmpty());
        assertTrue(ForeignAccess.isOpenToOthers(file), "looking changes nothing");

        PathProtection.Settlement repaired = protection.repair(file, false);

        assertFalse(repaired.removed().isEmpty(), "the repair tells what it removed");
        assertFalse(ForeignAccess.isOpenToOthers(file), "the access of the other account is gone");
        assertEquals("secret", Files.readString(file), "the user still reads it");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0656")
    void aFolderThatAnotherAccountWasGivenAccessToIsSetBackToTheUserAlone() throws IOException {
        Path folder = Files.createDirectory(temporary.resolve("state"));
        ForeignAccess.grantReadWrite(folder);

        userAlone(folder.resolve("any")).repair(folder, true);

        assertFalse(ForeignAccess.isOpenToOthers(folder));
        Files.writeString(folder.resolve("after"), "the user still writes in it");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0657")
    void aLinkToAPrivateFolderIsRefused() throws IOException {
        Path target = Files.createDirectory(temporary.resolve("target"));
        Path link = temporary.resolve("link");
        LinkFixtures.directoryLink(link, target);
        OwnerOnly protection = userAlone(target.resolve("any"));

        PathGuards.LinkException refused = assertThrows(PathGuards.LinkException.class, () -> protection.inspect(link, true));

        assertTrue(refused.getMessage().contains("symbolic link or reparse point"));
        assertThrows(PathGuards.LinkException.class, () -> protection.repair(link, true));
        assertThrows(PathGuards.LinkException.class, () -> protection.settleNew(link));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0658")
    void prefixValidationRejectsShortAndUnsafePrefixes() {
        Path file = temporary.resolve("file");
        for (String bad : new String[] {"", "a", "ab", "a/b", "a\\b", "a..b", "a\0b"}) {
            assertThrows(IllegalArgumentException.class, () -> OwnerOnly.ownerOfNewFiles(file, bad), bad);
        }
        assertThrows(NullPointerException.class, () -> OwnerOnly.ownerOfNewFiles(file, nullValue()));
        assertThrows(NullPointerException.class, () -> OwnerOnly.ownerOfNewFiles(nullValue(), PREFIX));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0659")
    void lookingWithAGivenOwnerMakesNoProbeFile() throws IOException {
        UserPrincipal owner = OwnerOnly.ownerOfNewFiles(temporary.resolve("any"), PREFIX);
        OwnerOnly protection = new OwnerOnly(AccessPolicy.ownedBy(owner, AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        Path folder = Files.createDirectory(temporary.resolve("owned"));
        Path file = Files.writeString(folder.resolve("secret"), "value");
        protection.repair(folder, true);
        protection.repair(file, false);

        assertEquals(List.of(), protection.inspect(folder, true));
        assertEquals(List.of(), protection.inspect(file, false));
        try (Stream<Path> left = Files.list(folder)) {
            assertEquals(1, left.count(), "no probe file should be created");
        }
        OwnerOnly stranger = new OwnerOnly(AccessPolicy.ownedBy(() -> "definitely-another-owner", AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
        assertInstanceOf(Exposure.NotOwner.class, stranger.inspect(folder, true).getFirst());
        assertInstanceOf(Exposure.NotOwner.class, stranger.inspect(file, false).getFirst());
        assertThrows(ExposedPathException.class, () -> stranger.repair(file, false));
        assertEquals(List.of(), protection.inspect(file, false), "the path of another owner is not changed");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0660")
    void readOnlyOwnedFolderAndModifiedTimeAreHandledSymmetrically() throws IOException {
        boolean posix = Files.getFileStore(temporary).supportsFileAttributeView("posix");
        Path folder = Files.createDirectory(temporary.resolve("mtime-dir"));
        OwnerOnly protection = userAlone(folder.resolve("any"));
        protection.repair(folder, true);
        FileTime earlier = FileTime.from(Instant.parse("2025-01-01T00:00:00Z"));
        Files.setLastModifiedTime(folder, earlier);
        assertEquals(List.of(), protection.inspect(folder, true));
        assertEquals(earlier.toInstant().getEpochSecond(), Files.getLastModifiedTime(folder).toInstant().getEpochSecond());

        // ownerOfNewFiles must also preserve the directory modification time.
        Files.setLastModifiedTime(folder, earlier);
        OwnerOnly.ownerOfNewFiles(folder.resolve("probe-target"), PREFIX);
        assertEquals(earlier.toInstant().getEpochSecond(), Files.getLastModifiedTime(folder).toInstant().getEpochSecond());

        // Read-only owned directory (POSIX mode or Windows ACL / relative path).
        Path cwd = Path.of("").toAbsolutePath().normalize();
        boolean sameRoot = cwd.getRoot() != null && cwd.getRoot().equals(temporary.toAbsolutePath().getRoot());
        Path cwdBuild = cwd.resolve("build");
        boolean createdBuild = !sameRoot && !Files.exists(cwdBuild);
        Path localDir = sameRoot
                ? Files.createTempDirectory(temporary, "owner-ro-rel-")
                : Files.createTempDirectory(Files.createDirectories(cwdBuild), "owner-ro-rel-");
        try {
            protection.repair(localDir, true);
            Path relative = cwd.relativize(localDir);
            if (posix) {
                Files.setPosixFilePermissions(localDir, PosixFilePermissions.fromString("r-x------"));
                try {
                    assertEquals(List.of(), userAlone(localDir.resolve("any")).inspect(localDir, true));
                    assertEquals(List.of(), userAlone(relative.resolve("any")).inspect(relative, true));
                } finally {
                    Files.setPosixFilePermissions(localDir, PosixFilePermissions.fromString("rwx------"));
                }
            } else {
                java.nio.file.attribute.AclFileAttributeView view = Files.getFileAttributeView(localDir, java.nio.file.attribute.AclFileAttributeView.class);
                java.util.List<java.nio.file.attribute.AclEntry> saved = view.getAcl();
                java.nio.file.attribute.UserPrincipal owner = Files.getOwner(localDir);
                try {
                    java.nio.file.attribute.AclEntry readOnly = java.nio.file.attribute.AclEntry.newBuilder()
                            .setType(java.nio.file.attribute.AclEntryType.ALLOW)
                            .setPrincipal(owner)
                            .setPermissions(java.util.EnumSet.of(
                                    java.nio.file.attribute.AclEntryPermission.READ_DATA,
                                    java.nio.file.attribute.AclEntryPermission.READ_ATTRIBUTES,
                                    java.nio.file.attribute.AclEntryPermission.READ_NAMED_ATTRS,
                                    java.nio.file.attribute.AclEntryPermission.READ_ACL,
                                    java.nio.file.attribute.AclEntryPermission.SYNCHRONIZE))
                            .build();
                    view.setAcl(java.util.List.of(readOnly));
                    assertEquals(List.of(), userAlone(localDir.resolve("any")).inspect(localDir, true));
                    assertEquals(List.of(), userAlone(relative.resolve("any")).inspect(relative, true));
                } finally {
                    view.setAcl(saved);
                }
            }
        } finally {
            if (!sameRoot && Files.exists(localDir)) {
                try (Stream<Path> walk = Files.walk(localDir)) {
                    for (Path entry : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                        Files.deleteIfExists(entry);
                    }
                }
            }
            if (createdBuild) {
                Files.deleteIfExists(cwdBuild);
            }
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0661")
    void ownerOfNewFilesRejectsNormalizedRootAndPreservesPrimaryExceptionOverDeleteFailure() {
        Path root = temporary.toAbsolutePath().getRoot();
        assertThrows(OwnerOnly.OwnerUnknownException.class, () -> OwnerOnly.ownerOfNewFiles(root.resolve("."), PREFIX));

        java.nio.file.spi.FileSystemProvider delegate = temporary.getFileSystem().provider();
        java.nio.file.spi.FileSystemProvider failing = new java.nio.file.spi.FileSystemProvider() {
            private final java.nio.file.spi.FileSystemProvider self = this;
            private final java.nio.file.FileSystem fs = new java.nio.file.FileSystem() {
                @Override public java.nio.file.spi.FileSystemProvider provider() { return self; }
                @Override public void close() {}
                @Override public boolean isOpen() { return true; }
                @Override public boolean isReadOnly() { return false; }
                @Override public String getSeparator() { return temporary.getFileSystem().getSeparator(); }
                @Override public Iterable<Path> getRootDirectories() { return temporary.getFileSystem().getRootDirectories(); }
                @Override public Iterable<java.nio.file.FileStore> getFileStores() { return temporary.getFileSystem().getFileStores(); }
                @Override public java.util.Set<String> supportedFileAttributeViews() { return temporary.getFileSystem().supportedFileAttributeViews(); }
                @Override public Path getPath(String first, String... more) { return wrap(temporary.getFileSystem().getPath(first, more)); }
                @Override public java.nio.file.PathMatcher getPathMatcher(String syntaxAndPattern) { return temporary.getFileSystem().getPathMatcher(syntaxAndPattern); }
                @Override public java.nio.file.attribute.UserPrincipalLookupService getUserPrincipalLookupService() { return temporary.getFileSystem().getUserPrincipalLookupService(); }
                @Override public java.nio.file.WatchService newWatchService() throws IOException { return temporary.getFileSystem().newWatchService(); }
            };

            private Path wrap(Path real) {
                return (Path) java.lang.reflect.Proxy.newProxyInstance(
                        Path.class.getClassLoader(),
                        new Class<?>[] {Path.class},
                        (_, method, args) -> {
                            switch (method.getName()) {
                                case "getFileSystem" -> { return fs; }
                                case "toAbsolutePath" -> { return wrap(real.toAbsolutePath()); }
                                case "normalize" -> { return wrap(real.normalize()); }
                                case "getParent" -> { Path p = real.getParent(); return p == null ? null : wrap(p); }
                                case "getFileName" -> { Path p = real.getFileName(); return p == null ? null : wrap(p); }
                                case "resolve" -> {
                                    Object arg = args != null ? args[0] : null;
                                    return wrap(arg instanceof Path p ? real.resolve(unwrap(p)) : real.resolve(java.util.Objects.requireNonNull((String) arg)));
                                }
                                case "toString" -> { return real.toString(); }
                                case "equals" -> { return args != null && args.length == 1 && args[0] instanceof Path other && real.equals(unwrap(other)); }
                                case "hashCode" -> { return real.hashCode(); }
                                default -> { return method.invoke(real, args); }
                            }
                        });
            }

            private Path unwrap(Path path) {
                if (java.lang.reflect.Proxy.isProxyClass(path.getClass())) {
                    return temporary.getFileSystem().getPath(path.toString());
                }
                return path;
            }

            @Override public String getScheme() { return "failprobe"; }
            @Override public java.nio.file.FileSystem newFileSystem(java.net.URI uri, java.util.Map<String, ?> env) { return fs; }
            @Override public java.nio.file.FileSystem getFileSystem(java.net.URI uri) { return fs; }
            @Override public Path getPath(java.net.URI uri) { return wrap(delegate.getPath(uri)); }
            @Override public java.nio.channels.SeekableByteChannel newByteChannel(Path path, java.util.Set<? extends java.nio.file.OpenOption> options, java.nio.file.attribute.FileAttribute<?>... attrs) throws IOException {
                return delegate.newByteChannel(unwrap(path), options, attrs);
            }
            @Override public java.nio.file.DirectoryStream<Path> newDirectoryStream(Path dir, java.nio.file.DirectoryStream.Filter<? super Path> filter) throws IOException {
                return delegate.newDirectoryStream(unwrap(dir), filter);
            }
            @Override public void createDirectory(Path dir, java.nio.file.attribute.FileAttribute<?>... attrs) throws IOException {
                delegate.createDirectory(unwrap(dir), attrs);
            }
            @Override public void delete(Path path) throws IOException {
                if (path.toString().endsWith(".tmp")) {
                    throw new IOException("CLEANUP_DELETE_FAILED");
                }
                delegate.delete(unwrap(path));
            }
            @Override public void copy(Path source, Path target, java.nio.file.CopyOption... options) throws IOException {
                delegate.copy(unwrap(source), unwrap(target), options);
            }
            @Override public void move(Path source, Path target, java.nio.file.CopyOption... options) throws IOException {
                delegate.move(unwrap(source), unwrap(target), options);
            }
            @Override public boolean isSameFile(Path path, Path path2) throws IOException {
                return delegate.isSameFile(unwrap(path), unwrap(path2));
            }
            @Override public boolean isHidden(Path path) throws IOException {
                return delegate.isHidden(unwrap(path));
            }
            @Override public java.nio.file.FileStore getFileStore(Path path) throws IOException {
                return delegate.getFileStore(unwrap(path));
            }
            @Override public void checkAccess(Path path, java.nio.file.AccessMode... modes) throws IOException {
                delegate.checkAccess(unwrap(path), modes);
            }
            @Override public <V extends java.nio.file.attribute.FileAttributeView> V getFileAttributeView(Path path, Class<V> type, java.nio.file.LinkOption... options) {
                if (type == java.nio.file.attribute.FileOwnerAttributeView.class && path.toString().endsWith(".tmp")) {
                    java.lang.reflect.InvocationHandler handler = (proxyObj, m, callArgs) -> switch (m.getName()) {
                        case "getOwner" -> throw new IOException("PRIMARY_GET_OWNER_FAILED");
                        case "name" -> "owner";
                        case "equals" -> callArgs != null && callArgs.length == 1 && proxyObj == callArgs[0];
                        case "hashCode" -> System.identityHashCode(proxyObj);
                        case "toString" -> "FailingFileOwnerAttributeView";
                        default -> throw new UnsupportedOperationException(m.getName());
                    };
                    return type.cast(java.lang.reflect.Proxy.newProxyInstance(
                            type.getClassLoader(),
                            new Class<?>[] {type},
                            handler));
                }
                return delegate.getFileAttributeView(unwrap(path), type, options);
            }
            @Override public <A extends java.nio.file.attribute.BasicFileAttributes> A readAttributes(Path path, Class<A> type, java.nio.file.LinkOption... options) throws IOException {
                return delegate.readAttributes(unwrap(path), type, options);
            }
            @Override public java.util.Map<String, Object> readAttributes(Path path, String attributes, java.nio.file.LinkOption... options) throws IOException {
                return delegate.readAttributes(unwrap(path), attributes, options);
            }
            @Override public void setAttribute(Path path, String attribute, Object value, java.nio.file.LinkOption... options) throws IOException {
                delegate.setAttribute(unwrap(path), attribute, value, options);
            }
        };

        Path wrappedTarget = failing.getFileSystem(java.net.URI.create("failprobe:///")).getPath(temporary.resolve("target").toString());
        IOException thrown = assertThrows(IOException.class, () -> OwnerOnly.ownerOfNewFiles(wrappedTarget, PREFIX));
        assertEquals("PRIMARY_GET_OWNER_FAILED", thrown.getMessage());
        assertEquals(1, thrown.getSuppressed().length);
        assertEquals("CLEANUP_DELETE_FAILED", thrown.getSuppressed()[0].getMessage());
    }

    /** A null where the signature forbids it: the one slot of a copy that is longer than its empty source. */
    @SafeVarargs
    private static <T> T nullValue(T... none) {
        return Arrays.copyOf(none, 1)[0];
    }

    // TODO-CASE A folder where a file is expected is refused on the host.
    @Test
    void aFolderWhereAFileIsExpectedIsRefused() throws IOException {
        Path folder = Files.createDirectory(temporary.resolve("state"));

        assertEquals(List.of(new Exposure.WrongKind(false)), userAlone(folder.resolve("any")).inspect(folder, false));
    }

    /** The root of the file system is the superuser's: to anyone else it is another account's folder, however the system says who may use it. */
    @Test
    @VeridgerCase("CF-TC-UNIT-0662")
    void theFolderOfTheSuperuserIsNotTheUsers() throws IOException {
        Path root = temporary.toAbsolutePath().getRoot();
        Path own = Files.writeString(temporary.resolve("own"), "");
        // A process of the superuser is the user of that folder, and then only its access of others is wrong. Looking changes nothing, whoever runs this.
        boolean superuser = Files.getOwner(own).equals(Files.getOwner(root));

        Exposure first = userAlone(own).inspect(root, true).getFirst();

        assertEquals(!superuser, first instanceof Exposure.NotOwner);
    }
}
