// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;

import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;
import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("SEC")
class LocalPrivateStorageEdgeCaseTest {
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
    @VeridgerCase("CF-TC-SEC-0204")
    void posixCreateFolderFileAndSecretWalksExistingParentsAndSetsPrivateModes() throws Exception {
        try (FileSystem fs = posixFs()) {
            Path deep = fs.getPath("/work/a/b/c");
            LocalPrivateStorage storage = TestStorages.trusting(deep);
            storage.createFolder(deep);
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(deep)));
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(deep.getParent())));

            Path file = deep.resolve("secret.bin");
            storage.writeSecret(file, "token-value".getBytes(StandardCharsets.UTF_8), AtomicFiles.Existing.NOTHING);
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
            assertArrayEquals("token-value".getBytes(StandardCharsets.UTF_8), storage.readSecret(file).revealBytes());
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0205")
    void unsupportedFileStoreRefusesCreation() throws Exception {
        try (FileSystem fs = Jimfs.newFileSystem(Configuration.unix())) {
            LocalPrivateStorage storage = new LocalPrivateStorage(new OwnerOnly(new AccessPolicy(Set.of(), Set.of(), Set.of(), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING),
                    LocalPrivateStorage.ReadCheck.NONE, TestStorages.MAX_BYTES, PinnedDirectory::fileKey);
            Path dir = fs.getPath("/only-basic/sub");
            SecretStorageException dirError = assertThrows(SecretStorageException.class, () -> storage.createFolder(dir));
            assertEquals(SecretStorageFailure.PRIVATE_STORAGE_UNSUPPORTED, dirError.failure());
            assertEquals(dir.toString(), dirError.path());

            Path file = fs.getPath("/only-basic-file");
            SecretStorageException fileError = assertThrows(SecretStorageException.class, () -> storage.writeSecret(file, new byte[] {1}, AtomicFiles.Existing.NOTHING));
            assertEquals(SecretStorageFailure.PRIVATE_STORAGE_UNSUPPORTED, fileError.failure());
        }
    }

    /** The access is part of the creating call, for every folder on the way too: one entry, for the owner that the file system gives to a new file (not the owner of the folder above). */
    @Test
    @VeridgerCase("CF-TC-SEC-0206")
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
            LocalPrivateStorage storage = TestStorages.trusting(deep);
            storage.createFolder(files.wrap(deep));
            storage.writeSecret(files.wrap(secret), new byte[] {1}, AtomicFiles.Existing.PLAIN_FILE);

            // the folders, and the one file that was written beside the secret and then took its name
            assertEquals(3, accessGiven.size(), accessGiven.toString());
            assertTrue(accessGiven.keySet().containsAll(Set.of(nested, deep)), accessGiven.toString());
            assertTrue(accessGiven.keySet().stream().anyMatch(path -> deep.equals(path.getParent())), accessGiven.toString());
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

    /** The accounts of an installed secret: the installing account owns it, and two services and the system read it. */
    private record Installed(UserPrincipal owner, UserPrincipal first, UserPrincipal second, UserPrincipal system, Path file) {
    }

    private static Installed installed(FileSystem base) throws IOException {
        Path file = Files.createDirectory(base.getPath("C:\\installed")).resolve("key");
        Files.writeString(file, "installed-secret\n");
        var accounts = base.getUserPrincipalLookupService();
        return new Installed(Files.getOwner(file), accounts.lookupPrincipalByName("service-one"), accounts.lookupPrincipalByName("service-two"),
                accounts.lookupPrincipalByName("system"), file);
    }

    private static AclEntry allow(UserPrincipal principal, Set<AclEntryPermission> rights) {
        return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(principal).setPermissions(rights).build();
    }

    private static List<AclEntry> installedEntries(Installed installed) {
        return List.of(allow(installed.owner(), EnumSet.allOf(AclEntryPermission.class)), allow(installed.first(), AccessPolicy.READ_FILE),
                allow(installed.second(), AccessPolicy.READ_FILE), allow(installed.system(), AccessPolicy.READ_FILE));
    }

    private static LocalPrivateStorage refusing(Set<UserPrincipal> owners, Installed installed) {
        AccessPolicy policy = new AccessPolicy(owners, Set.of(installed.first(), installed.second(), installed.system()), Set.of(), AccessPolicy.OwnerCheck.ONE_OF_OWNERS);
        return new LocalPrivateStorage(new OwnerOnly(policy, OwnerOnly.AdministratorEntries.KEEP_EXISTING), LocalPrivateStorage.ReadCheck.REFUSE, TestStorages.MAX_BYTES, PinnedDirectory::fileKey);
    }

    private static SimulatedAclFs withAcl(FileSystem base, List<AclEntry> entries, List<List<AclEntry>> written) {
        return new SimulatedAclFs(base) {
            @Override
            List<AclEntry> onGetAcl(Path path, UserPrincipal owner) {
                return path.endsWith("key") ? entries : super.onGetAcl(path, owner);
            }

            @Override
            void onSetAcl(List<AclEntry> acl) {
                written.add(acl);
            }
        };
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0058")
    void theReadersOfThePolicyKeepTheirEntriesThroughARead() throws Exception {
        try (FileSystem base = windowsFs()) {
            Installed installed = installed(base);
            List<List<AclEntry>> written = new ArrayList<>();
            List<AclEntry> entries = installedEntries(installed);
            Path file = withAcl(base, entries, written).wrap(installed.file());

            byte[] read = refusing(Set.of(installed.owner()), installed).readSecret(file).revealBytes();

            assertArrayEquals("installed-secret\n".getBytes(StandardCharsets.UTF_8), read);
            assertEquals(List.of(), written, "reading writes no access list");
            assertEquals(entries, Files.getFileAttributeView(file, AclFileAttributeView.class).getAcl());
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0059")
    void moreThanAReadAndAnotherOwnerAreRefusedWithTheirOwnReasons() throws Exception {
        try (FileSystem base = windowsFs()) {
            Installed installed = installed(base);
            List<List<AclEntry>> written = new ArrayList<>();
            List<AclEntry> entries = new ArrayList<>(installedEntries(installed));
            Set<AclEntryPermission> readAndWrite = EnumSet.copyOf(AccessPolicy.READ_FILE);
            readAndWrite.add(AclEntryPermission.WRITE_DATA);
            entries.set(1, allow(installed.first(), readAndWrite));
            Path file = withAcl(base, entries, written).wrap(installed.file());
            LocalPrivateStorage storage = refusing(Set.of(installed.owner()), installed);
            LocalPrivateStorage otherOwner = refusing(Set.of(installed.system()), installed);

            SecretStorageException exposed = assertThrows(SecretStorageException.class, () -> storage.readSecret(file));
            SecretStorageException notOwned = assertThrows(SecretStorageException.class, () -> otherOwner.readSecret(file));

            assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EXPOSED, exposed.failure());
            assertEquals(List.of(new Exposure.Principal("service-one", Set.of(AclEntryPermission.WRITE_DATA))), exposed.exposures());
            assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_OWNED, notOwned.failure());
            assertEquals(List.of(), written);
        }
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
            return (Path) Proxy.newProxyInstance(
                    Path.class.getClassLoader(),
                    new Class<?>[] {Path.class},
                    new PathHandler(path));
        }

        static Path unwrap(Path path) {
            if (Proxy.isProxyClass(path.getClass())
                    && Proxy.getInvocationHandler(path) instanceof PathHandler handler) {
                return handler.real;
            }
            return path;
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
            @Override public Path getPath(String first, String... more) { return wrap(delegate.getPath(first, more)); }
            @Override public PathMatcher getPathMatcher(String syntaxAndPattern) { return delegate.getPathMatcher(syntaxAndPattern); }
            @Override public UserPrincipalLookupService getUserPrincipalLookupService() { return delegate.getUserPrincipalLookupService(); }
            @Override public WatchService newWatchService() throws IOException { return delegate.newWatchService(); }
        }

        @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
        private final class PathHandler implements InvocationHandler {
            final Path real;

            @Override
            public Object invoke(Object proxy, Method method, Object @Nullable [] args) throws Throwable {
                if (method.getName().equals("getFileSystem") && method.getParameterCount() == 0) {
                    return wrapper;
                }
                // the arguments are null only for a method without parameters
                if (args != null && method.getName().equals("equals") && method.getParameterCount() == 1) {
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
            public Path getPath(URI uri) {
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

            @Override
            public java.nio.channels.FileChannel newFileChannel(Path path, Set<? extends OpenOption> options, FileAttribute<?>... attrs) throws IOException {
                return delegate.provider().newFileChannel(unwrap(path), options, attrs);
            }

            /** The entries of a folder of the delegate, each in the wrapping of this file system; closing it closes the delegate's stream. */
            @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
            private final class WrappedEntries implements DirectoryStream<Path> {
                private final DirectoryStream<Path> entries;

                @Override
                public java.util.Iterator<Path> iterator() {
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
                return delegate.provider().readAttributes(unwrap(path), type, options);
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

        List<AclEntry> onGetAcl(Path path, UserPrincipal owner) {
            return List.of(AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(AclEntryPermission.READ_DATA, AclEntryPermission.WRITE_DATA)
                    .build());
        }

        void onSetAcl(List<AclEntry> acl) {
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
                    @Override public List<AclEntry> getAcl() { return onGetAcl(path, finalOwner); }
                    @Override public void setAcl(List<AclEntry> acl) { onSetAcl(acl); }
                });
            }
            return super.onGetView(path, type, view);
        }
    }
}
