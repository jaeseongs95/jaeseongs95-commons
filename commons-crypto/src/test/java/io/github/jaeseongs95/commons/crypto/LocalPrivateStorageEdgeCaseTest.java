// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessMode;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.WatchService;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;

class LocalPrivateStorageEdgeCaseTest {
    private static final String PROBE = ".test-owner-";

    private static FileSystem posixFs() {
        return Jimfs.newFileSystem(Configuration.unix().toBuilder()
                .setAttributeViews("basic", "owner", "posix")
                .build());
    }

    /** A drive as Windows has it; the access list view, which Jimfs does not have, is {@link SimulatedAclFs}'s. */
    private static FileSystem windowsFs() {
        return Jimfs.newFileSystem(Configuration.windows().toBuilder().setAttributeViews("basic", "owner").build());
    }

    @Test
    void posixCreateFolderFileAndSecretWalksExistingParentsAndSetsPrivateModes() throws Exception {
        try (FileSystem fs = posixFs()) {
            LocalPrivateStorage storage = new LocalPrivateStorage(PROBE);
            Path deep = fs.getPath("/work/a/b/c");
            storage.createFolder(deep);
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(deep)));
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(deep.getParent())));

            Path file = deep.resolve("secret.bin");
            storage.createFile(file);
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
            Files.writeString(file, "token-value", StandardCharsets.UTF_8);
            assertArrayEquals("token-value".getBytes(StandardCharsets.UTF_8), storage.readSecret(file).revealBytes());
        }
    }

    @Test
    void unsupportedFileStoreRefusesCreation() throws Exception {
        try (FileSystem fs = Jimfs.newFileSystem(Configuration.unix())) {
            LocalPrivateStorage storage = new LocalPrivateStorage(PROBE);
            Path dir = fs.getPath("/only-basic/sub");
            SecretStorageException dirError = assertThrows(SecretStorageException.class, () -> storage.createFolder(dir));
            assertEquals(SecretStorageFailure.PRIVATE_STORAGE_UNSUPPORTED, dirError.failure());
            assertEquals(dir.toString(), dirError.path());

            Path file = fs.getPath("/only-basic-file");
            SecretStorageException fileError = assertThrows(SecretStorageException.class, () -> storage.createFile(file));
            assertEquals(SecretStorageFailure.PRIVATE_STORAGE_UNSUPPORTED, fileError.failure());
        }
    }

    /** The home is the user's: its group and others may write it, and another account may own it. */
    @Test
    void theAccessAndTheOwnerOfTheHomeAreNotJudged() throws Exception {
        try (FileSystem fs = posixFs()) {
            LocalPrivateStorage storage = new LocalPrivateStorage(PROBE);
            Path home = Files.createDirectory(fs.getPath("/home"));
            Files.setPosixFilePermissions(home, PosixFilePermissions.fromString("rwxrwx---"));
            var objects = storage.lifecycleObjects(home, "ctrl", "lock");
            Object[] made = objects.identities();

            Files.setPosixFilePermissions(home, PosixFilePermissions.fromString("rwx----w-"));
            Files.setOwner(home, fs.getUserPrincipalLookupService().lookupPrincipalByName("other-user"));
            assertArrayEquals(made, objects.identities());
            assertEquals(objects.file(), storage.lifecycleObjects(home, "ctrl", "lock").file());
        }
    }

    /** What lies below the home is the product's: it was made private, so another mode means that someone changed it. */
    @ParameterizedTest
    @CsvSource({"/home/ctrl/lock, rw-r--r--", "/home/ctrl, rwxr-x---"})
    void aControlObjectThatOthersMayUseIsRefusedAndNotRepaired(String changed, String mode) throws Exception {
        try (FileSystem fs = posixFs()) {
            LocalPrivateStorage storage = new LocalPrivateStorage(PROBE);
            Path home = Files.createDirectory(fs.getPath("/home"));
            var objects = storage.lifecycleObjects(home, "ctrl", "lock");
            Files.setPosixFilePermissions(fs.getPath(changed), PosixFilePermissions.fromString(mode));
            assertThrows(IOException.class, objects::identities);
            assertThrows(IOException.class, () -> storage.lifecycleObjects(home, "ctrl", "lock"));
            assertEquals(mode, PosixFilePermissions.toString(Files.getPosixFilePermissions(fs.getPath(changed))));
        }
    }

    @Test
    void aControlObjectThatIsGoneIsNoticed() throws Exception {
        try (FileSystem fs = posixFs()) {
            var objects = new LocalPrivateStorage(PROBE).lifecycleObjects(Files.createDirectory(fs.getPath("/home")), "ctrl", "lock");
            Files.delete(objects.file());
            assertThrows(IOException.class, objects::identities);
        }
    }

    /** A file system that gives no file key (the Windows provider is one) is not a reason to refuse: no check depends on a key, so the same objects are accepted with and without one. */
    @Test
    void lifecycleObjectsAreAcceptedWhateverTheFileSystemGivesAsFileKey() throws Exception {
        try (FileSystem base = posixFs()) {
            Path home = Files.createDirectory(base.getPath("/home"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            SimulatedFs withoutKeys = new SimulatedFs(base) {
                @Override
                BasicFileAttributes wrapBasic(Path path, BasicFileAttributes delegate) {
                    return withFileKey(delegate, null);
                }
            };
            LocalPrivateStorage storage = new LocalPrivateStorage(PROBE);
            var objects = storage.lifecycleObjects(withoutKeys.wrap(home), "ctrl", "lock");
            assertArrayEquals(objects.identities(), objects.identities());
            assertTrue(Files.isRegularFile(home.resolve("ctrl").resolve("lock")));

            SimulatedFs changingKeys = new SimulatedFs(base) {
                private final AtomicInteger reads = new AtomicInteger();

                @Override
                BasicFileAttributes wrapBasic(Path path, BasicFileAttributes delegate) {
                    return withFileKey(delegate, "key-" + reads.incrementAndGet());
                }
            };
            var again = storage.lifecycleObjects(changingKeys.wrap(home), "ctrl", "lock");
            assertArrayEquals(again.identities(), again.identities(), "a key that is different at every reading does not matter");
        }
    }

    @Test
    void whereThereIsAnAccessListAHomeOfAnotherAccountIsUsed() throws Exception {
        try (FileSystem base = windowsFs()) {
            Path home = Files.createDirectory(base.getPath("C:\\home"));
            Files.setOwner(home, base.getUserPrincipalLookupService().lookupPrincipalByName("bob"));
            var objects = new LocalPrivateStorage(PROBE).lifecycleObjects(new SimulatedAclFs(base).wrap(home), "ctrl", "lock");
            assertArrayEquals(objects.identities(), objects.identities());
            assertTrue(Files.isRegularFile(home.resolve("ctrl").resolve("lock")));
        }
    }

    @Test
    void aControlObjectWhoseAccessListCanNoLongerBeReadIsRefused() throws Exception {
        try (FileSystem base = windowsFs()) {
            Path home = Files.createDirectory(base.getPath("C:\\home"));
            AtomicBoolean hideAclView = new AtomicBoolean();
            SimulatedAclFs files = new SimulatedAclFs(base) {
                @Override
                <V extends FileAttributeView> V onGetView(Path path, Class<V> type, V delegate) {
                    return hideAclView.get() && type == AclFileAttributeView.class ? null : super.onGetView(path, type, delegate);
                }
            };
            var objects = new LocalPrivateStorage(PROBE).lifecycleObjects(files.wrap(home), "ctrl", "lock");
            objects.identities();
            hideAclView.set(true);
            assertThrows(IOException.class, objects::identities);
        }
    }

    /** The owner of a new file is learnt in the nearest folder that exists; here the root itself is no folder. */
    @Test
    void whereTheOwnerOfANewFileCannotBeLearntNothingIsMade() throws Exception {
        try (FileSystem base = windowsFs()) {
            Path file = base.getPath("C:\\new-file");
            SimulatedAclFs files = new SimulatedAclFs(base) {
                @Override
                BasicFileAttributes onReadAttributes(Path path, BasicFileAttributes attrs) {
                    return path.getParent() == null ? asNoDirectory(attrs) : attrs;
                }
            };
            SecretStorageException refused = assertThrows(SecretStorageException.class, () -> new LocalPrivateStorage(PROBE).createFile(files.wrap(file)));
            assertEquals(SecretStorageFailure.PRIVATE_STORAGE_USER_UNKNOWN, refused.failure());
            assertFalse(Files.exists(file));
        }
    }

    /** The access is part of the creating call, for every folder on the way too: one entry, for the owner that the file system gives to a new file (not the owner of the folder above). */
    @Test
    void whereThereIsAnAccessListWhatIsCreatedNamesItsOwnerAndNobodyElse() throws Exception {
        try (FileSystem base = windowsFs()) {
            Path root = Files.createDirectory(base.getPath("C:\\acl-work"));
            Files.setOwner(root, base.getUserPrincipalLookupService().lookupPrincipalByName("alice"));
            UserPrincipal creator = Files.getOwner(Files.createFile(root.resolve("a-new-file")));
            Map<Path, Object> accessGiven = new HashMap<>();
            SimulatedAclFs files = new SimulatedAclFs(base) {
                @Override
                void onCreate(Path path, boolean directory, FileAttribute<?>[] attrs) throws IOException {
                    Arrays.stream(attrs).filter(attribute -> attribute.name().equals("acl:acl")).forEach(attribute -> accessGiven.put(path, attribute.value()));
                    super.onCreate(path, directory, attrs);
                }
            };
            Path nested = root.resolve("nested");
            Path deep = nested.resolve("sub");
            Path secret = deep.resolve("key.bin");
            LocalPrivateStorage storage = new LocalPrivateStorage(PROBE);
            storage.createFolder(files.wrap(deep));
            storage.createFile(files.wrap(secret));

            assertEquals(Set.of(nested, deep, secret), accessGiven.keySet());
            assertNotEquals(Files.getOwner(root), creator);
            for (Map.Entry<Path, Object> given : accessGiven.entrySet()) {
                AclEntry only = assertInstanceOf(AclEntry.class, assertInstanceOf(List.class, given.getValue()).getFirst(), given.toString());
                assertEquals(1, ((List<?>) given.getValue()).size(), given.toString());
                assertEquals(AclEntryType.ALLOW, only.type(), given.toString());
                assertEquals(creator, only.principal(), given.toString());
            }
            assertTrue(Files.isRegularFile(secret));
        }
    }

    private static BasicFileAttributes withFileKey(BasicFileAttributes delegate, Object fileKey) {
        return (BasicFileAttributes) Proxy.newProxyInstance(
                BasicFileAttributes.class.getClassLoader(),
                new Class<?>[] {BasicFileAttributes.class},
                (_, m, a) -> m.getName().equals("fileKey") ? fileKey : m.invoke(delegate, a));
    }

    private static BasicFileAttributes asNoDirectory(BasicFileAttributes delegate) {
        return (BasicFileAttributes) Proxy.newProxyInstance(
                BasicFileAttributes.class.getClassLoader(),
                new Class<?>[] {BasicFileAttributes.class},
                (_, m, a) -> m.getName().equals("isDirectory") ? false : m.invoke(delegate, a));
    }

    private static class SimulatedFs {
        final FileSystem delegate;
        final FileSystem wrapper;
        final Provider provider = new Provider();

        SimulatedFs(FileSystem delegate) {
            this.delegate = delegate;
            this.wrapper = new WrappedFileSystem();
        }

        Path wrap(Path path) {
            return path == null ? null : (Path) Proxy.newProxyInstance(
                    Path.class.getClassLoader(),
                    new Class<?>[] {Path.class},
                    new PathHandler(path));
        }

        static Path unwrap(Path path) {
            if (path != null && Proxy.isProxyClass(path.getClass())
                    && Proxy.getInvocationHandler(path) instanceof PathHandler handler) {
                return handler.real;
            }
            return path;
        }

        BasicFileAttributes wrapBasic(Path path, BasicFileAttributes attrs) {
            return attrs;
        }

        <V extends FileAttributeView> V onGetView(Path path, Class<V> type, V view) {
            return view;
        }

        FileStore wrapStore(FileStore store) {
            return store;
        }

        void onCreate(Path path, boolean directory, FileAttribute<?>[] attrs) throws IOException {
            if (directory) {
                delegate.provider().createDirectory(path, attrs);
            } else {
                delegate.provider().newByteChannel(path,
                        Set.of(java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE),
                        attrs).close();
            }
        }

        private final class WrappedFileSystem extends FileSystem {
            @Override public FileSystemProvider provider() { return provider; }
            @Override public void close() throws IOException { delegate.close(); }
            @Override public boolean isOpen() { return delegate.isOpen(); }
            @Override public boolean isReadOnly() { return delegate.isReadOnly(); }
            @Override public String getSeparator() { return delegate.getSeparator(); }
            @Override public Iterable<Path> getRootDirectories() {
                List<Path> roots = new ArrayList<>();
                delegate.getRootDirectories().forEach(root -> roots.add(wrap(root)));
                return roots;
            }
            @Override public Iterable<FileStore> getFileStores() {
                List<FileStore> stores = new ArrayList<>();
                delegate.getFileStores().forEach(store -> stores.add(wrapStore(store)));
                return stores;
            }
            @Override public Set<String> supportedFileAttributeViews() { return delegate.supportedFileAttributeViews(); }
            @Override public @NonNull Path getPath(@NonNull String first, String @NonNull ... more) { return wrap(delegate.getPath(first, more)); }
            @Override public PathMatcher getPathMatcher(String syntaxAndPattern) { return delegate.getPathMatcher(syntaxAndPattern); }
            @Override public UserPrincipalLookupService getUserPrincipalLookupService() { return delegate.getUserPrincipalLookupService(); }
            @Override public WatchService newWatchService() throws IOException { return delegate.newWatchService(); }
        }

        @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
        private final class PathHandler implements InvocationHandler {
            final Path real;

            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                if (method.getName().equals("getFileSystem") && method.getParameterCount() == 0) {
                    return wrapper;
                }
                if (method.getName().equals("equals") && method.getParameterCount() == 1) {
                    return args[0] instanceof Path other && real.equals(unwrap(other));
                }
                Object[] plain = args == null ? null : args.clone();
                if (plain != null) {
                    for (int i = 0; i < plain.length; i++) {
                        if (plain[i] instanceof Path p) {
                            plain[i] = unwrap(p);
                        }
                    }
                }
                try {
                    Object res = method.invoke(real, plain);
                    return res instanceof Path p ? wrap(p) : res;
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }

        private final class Provider extends FileSystemProvider {
            @Override
            public String getScheme() {
                return delegate.provider().getScheme();
            }

            @Override
            public FileSystem newFileSystem(URI uri, Map<String, ?> env) {
                throw new UnsupportedOperationException();
            }

            @Override
            public FileSystem getFileSystem(URI uri) {
                throw new UnsupportedOperationException();
            }

            @Override
            public @NonNull Path getPath(@NonNull URI uri) {
                return wrap(delegate.provider().getPath(uri));
            }

            @Override
            public SeekableByteChannel newByteChannel(Path path, Set<? extends OpenOption> options, FileAttribute<?>... attrs) throws IOException {
                Path target = unwrap(path);
                if (options.contains(java.nio.file.StandardOpenOption.CREATE_NEW) && Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
                    onCreate(target, false, attrs);
                    Set<OpenOption> openExisting = new java.util.HashSet<>(options);
                    openExisting.remove(java.nio.file.StandardOpenOption.CREATE_NEW);
                    return delegate.provider().newByteChannel(target, openExisting);
                }
                return delegate.provider().newByteChannel(target, options, attrs);
            }

            /** The entries of a folder of the delegate, each in the wrapping of this file system; closing it closes the delegate's stream. */
            @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
            private final class WrappedEntries implements DirectoryStream<Path> {
                private final DirectoryStream<Path> entries;

                @Override
                public java.util.@NonNull Iterator<Path> iterator() {
                    java.util.Iterator<Path> inner = entries.iterator();
                    return new java.util.Iterator<>() {
                        @Override
                        public boolean hasNext() {
                            return inner.hasNext();
                        }

                        @Override
                        public Path next() {
                            return wrap(inner.next());
                        }
                    };
                }

                @Override
                public void close() throws IOException {
                    entries.close();
                }
            }

            @Override
            public DirectoryStream<Path> newDirectoryStream(Path dir, DirectoryStream.Filter<? super Path> filter) throws IOException {
                return new WrappedEntries(delegate.provider().newDirectoryStream(unwrap(dir), entry -> filter.accept(wrap(entry))));
            }

            @Override
            public void createDirectory(Path dir, FileAttribute<?>... attrs) throws IOException {
                onCreate(unwrap(dir), true, attrs);
            }

            @Override
            public void delete(Path path) throws IOException {
                delegate.provider().delete(unwrap(path));
            }

            @Override
            public void copy(Path source, Path target, CopyOption... options) throws IOException {
                delegate.provider().copy(unwrap(source), unwrap(target), options);
            }

            @Override
            public void move(Path source, Path target, CopyOption... options) throws IOException {
                delegate.provider().move(unwrap(source), unwrap(target), options);
            }

            @Override
            public boolean isSameFile(Path path, Path path2) throws IOException {
                return delegate.provider().isSameFile(unwrap(path), unwrap(path2));
            }

            @Override
            public boolean isHidden(Path path) throws IOException {
                return delegate.provider().isHidden(unwrap(path));
            }

            @Override
            public FileStore getFileStore(Path path) throws IOException {
                return wrapStore(delegate.provider().getFileStore(unwrap(path)));
            }

            @Override
            public void checkAccess(Path path, AccessMode... modes) throws IOException {
                delegate.provider().checkAccess(unwrap(path), modes);
            }

            @Override
            public <V extends FileAttributeView> V getFileAttributeView(Path path, Class<V> type, LinkOption... options) {
                Path real = unwrap(path);
                return onGetView(real, type, delegate.provider().getFileAttributeView(real, type, options));
            }

            @Override
            public <A extends BasicFileAttributes> A readAttributes(Path path, Class<A> type, LinkOption... options) throws IOException {
                Path real = unwrap(path);
                A attrs = delegate.provider().readAttributes(real, type, options);
                if (type == BasicFileAttributes.class) {
                    return type.cast(wrapBasic(real, attrs));
                }
                return attrs;
            }

            @Override
            public Map<String, Object> readAttributes(Path path, String attributes, LinkOption... options) throws IOException {
                return delegate.provider().readAttributes(unwrap(path), attributes, options);
            }

            @Override
            public void setAttribute(Path path, String attribute, Object value, LinkOption... options) throws IOException {
                delegate.provider().setAttribute(unwrap(path), attribute, value, options);
            }
        }
    }

    private static class SimulatedAclFs extends SimulatedFs {
        SimulatedAclFs(FileSystem delegate) {
            super(delegate);
        }

        @Override
        BasicFileAttributes wrapBasic(Path path, BasicFileAttributes attrs) {
            return onReadAttributes(path, attrs);
        }

        BasicFileAttributes onReadAttributes(Path path, BasicFileAttributes attrs) {
            return attrs;
        }

        @Override
        FileStore wrapStore(FileStore store) {
            return new FileStore() {
                @Override public String name() { return store.name(); }
                @Override public String type() { return store.type(); }
                @Override public boolean isReadOnly() { return store.isReadOnly(); }
                @Override public long getTotalSpace() throws IOException { return store.getTotalSpace(); }
                @Override public long getUsableSpace() throws IOException { return store.getUsableSpace(); }
                @Override public long getUnallocatedSpace() throws IOException { return store.getUnallocatedSpace(); }
                @Override public boolean supportsFileAttributeView(Class<? extends FileAttributeView> type) {
                    return type == AclFileAttributeView.class || store.supportsFileAttributeView(type);
                }
                @Override public boolean supportsFileAttributeView(String name) {
                    if ("posix".equals(name)) return false;
                    if ("acl".equals(name)) return true;
                    return store.supportsFileAttributeView(name);
                }
                @Override public <V extends java.nio.file.attribute.FileStoreAttributeView> V getFileStoreAttributeView(Class<V> type) {
                    return store.getFileStoreAttributeView(type);
                }
                @Override public Object getAttribute(String attribute) throws IOException {
                    return store.getAttribute(attribute);
                }
            };
        }

        @Override
        void onCreate(Path path, boolean directory, FileAttribute<?>[] attrs) throws IOException {
            // Strip acl:acl attribute since Jimfs does not implement acl view directly
            FileAttribute<?>[] withoutAcl = Arrays.stream(attrs)
                    .filter(a -> !"acl:acl".equals(a.name()))
                    .toArray(FileAttribute<?>[]::new);
            super.onCreate(path, directory, withoutAcl);
        }

        @Override
        <V extends FileAttributeView> V onGetView(Path path, Class<V> type, V view) {
            if (type == AclFileAttributeView.class) {
                UserPrincipal currentOwner;
                try {
                    currentOwner = Files.getOwner(path, LinkOption.NOFOLLOW_LINKS);
                } catch (IOException e) {
                    currentOwner = () -> "unknown";
                }
                UserPrincipal finalOwner = currentOwner;
                return type.cast(new AclFileAttributeView() {
                    @Override public String name() { return "acl"; }
                    @Override public UserPrincipal getOwner() { return finalOwner; }
                    @Override public void setOwner(UserPrincipal owner) { }
                    @Override public List<AclEntry> getAcl() {
                        return List.of(AclEntry.newBuilder()
                                .setType(AclEntryType.ALLOW)
                                .setPrincipal(finalOwner)
                                .setPermissions(AclEntryPermission.READ_DATA, AclEntryPermission.WRITE_DATA)
                                .build());
                    }
                    @Override public void setAcl(List<AclEntry> acl) { }
                });
            }
            return super.onGetView(path, type, view);
        }
    }
}
