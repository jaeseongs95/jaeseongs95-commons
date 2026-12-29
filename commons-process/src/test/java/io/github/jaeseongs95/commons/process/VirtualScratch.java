// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.channels.SeekableByteChannel;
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
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.FileOwnerAttributeView;
import java.nio.file.attribute.FileStoreAttributeView;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.attribute.UserPrincipalNotFoundException;
import java.nio.file.spi.FileSystemProvider;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * A file system for the scratch tests, backed by a real folder, whose owners, permission bits, access lists and failures each test sets. It lets the same test run
 * the POSIX and the access-list checks on every platform.
 *
 * <p>The scratch root is {@code /home/user} and maps to the backing folder; {@code /} and {@code /home} are the folders above it. A path below the root maps to
 * the same name below the backing folder.
 */
@NullMarked
final class VirtualScratch {
    final Path backingDir;
    final boolean posix;
    final boolean acl;
    UserPrincipal rootOwner = new NamedPrincipal("owner");
    UserPrincipal systemOwner = new NamedPrincipal("root");
    UserPrincipal ancestorOwner = new NamedPrincipal("root");
    UserPrincipal probeOwner = new NamedPrincipal("owner");
    Set<PosixFilePermission> rootPermissions = PosixFilePermissions.fromString("rwx------");
    Set<PosixFilePermission> ancestorPermissions = PosixFilePermissions.fromString("rwxr-xr-x");
    Set<PosixFilePermission> createdDirPermissions = PosixFilePermissions.fromString("rwx------");
    Set<PosixFilePermission> createdFilePermissions = PosixFilePermissions.fromString("rw-------");
    /** A Unix mode, written the way the system writes it: in octal digits. */
    final int ancestorUnixMode = Integer.parseInt("0755", 8);
    boolean unixModeUnsupported;
    boolean failAtomicCreateDir;
    boolean failAtomicCreateFile;
    boolean returnNullAclView;
    boolean createdAsSymlink;
    boolean createdAsOther;
    /** A file whose name ends with this cannot be opened (an I/O error); empty for none. */
    String failToOpenSuffix = "";
    List<AclEntry> aclForRoot = List.of();
    List<AclEntry> aclForCreated = List.of();

    VirtualScratch(Path backingDir, boolean posix, boolean acl) {
        this.backingDir = backingDir;
        this.posix = posix;
        this.acl = acl;
    }

    /** The scratch root of a new file system over this setup. */
    Path virtualRoot() {
        return new VirtualPath(new VirtualFileSystem(this), true, List.of("home", "user"));
    }

    record NamedPrincipal(String name) implements UserPrincipal {
        @Override public String getName() { return name; }
    }

    private static final class VirtualFileSystem extends FileSystem {
        final VirtualScratch config;
        final VirtualProvider provider;

        VirtualFileSystem(VirtualScratch config) {
            this.config = config;
            this.provider = new VirtualProvider(this);
        }

        Path toReal(VirtualPath path) {
            Path real = config.backingDir;
            for (int i = 2; i < path.parts().size(); i++) {
                real = real.resolve(path.parts().get(i));
            }
            return real;
        }

        @Override public FileSystemProvider provider() { return provider; }
        @Override public void close() { }
        @Override public boolean isOpen() { return true; }
        @Override public boolean isReadOnly() { return false; }
        @Override public String getSeparator() { return "/"; }
        @Override public Iterable<Path> getRootDirectories() { return List.of(new VirtualPath(this, true, List.of())); }
        @Override public Iterable<FileStore> getFileStores() { return List.of(provider.store); }
        @Override public Set<String> supportedFileAttributeViews() {
            if (config.posix) {
                return Set.of("basic", "owner", "posix");
            }
            return config.acl ? Set.of("basic", "owner", "acl") : Set.of("basic");
        }
        @Override public Path getPath(String first, String... more) {
            List<String> names = new ArrayList<>(names(first));
            for (String next : more) {
                names.addAll(names(next));
            }
            return new VirtualPath(this, first.startsWith("/"), names);
        }
        @Override public PathMatcher getPathMatcher(String syntaxAndPattern) { throw new UnsupportedOperationException(); }
        @Override public UserPrincipalLookupService getUserPrincipalLookupService() {
            return new UserPrincipalLookupService() {
                @Override public UserPrincipal lookupPrincipalByName(String name) throws IOException {
                    throw new UserPrincipalNotFoundException(name);
                }
                @Override public GroupPrincipal lookupPrincipalByGroupName(String group) throws IOException {
                    throw new UserPrincipalNotFoundException(group);
                }
            };
        }
        @Override public WatchService newWatchService() { throw new UnsupportedOperationException(); }
    }

    private static List<String> names(String text) {
        List<String> names = new ArrayList<>();
        for (String name : text.split("/")) {
            if (!name.isEmpty()) {
                names.add(name);
            }
        }
        return names;
    }

    private record VirtualPath(VirtualFileSystem fs, boolean absolute, List<String> parts) implements Path {
        VirtualPath {
            parts = List.copyOf(parts);
        }

        @Override public FileSystem getFileSystem() { return fs; }
        @Override public boolean isAbsolute() { return absolute; }
        @Override public @Nullable Path getRoot() { return absolute ? new VirtualPath(fs, true, List.of()) : null; }
        @Override public @Nullable Path getFileName() { return parts.isEmpty() ? null : new VirtualPath(fs, false, List.of(parts.getLast())); }
        @Override public @Nullable Path getParent() {
            if (parts.isEmpty() || (!absolute && parts.size() == 1)) {
                return null;
            }
            return new VirtualPath(fs, absolute, parts.subList(0, parts.size() - 1));
        }
        @Override public int getNameCount() { return parts.size(); }
        @Override public Path getName(int index) { return new VirtualPath(fs, false, List.of(parts.get(index))); }
        @Override public Path subpath(int beginIndex, int endIndex) { return new VirtualPath(fs, false, parts.subList(beginIndex, endIndex)); }
        @Override public boolean startsWith(Path other) { return toString().startsWith(other.toString()); }
        @Override public boolean endsWith(Path other) { return toString().endsWith(other.toString()); }
        @Override public Path normalize() { return this; }
        @Override public Path resolve(Path other) { return resolve(other.toString()); }
        @Override public Path resolve(String other) {
            List<String> next = new ArrayList<>(parts);
            next.addAll(names(other));
            return new VirtualPath(fs, absolute, next);
        }
        @Override public Path relativize(Path other) { throw new UnsupportedOperationException(); }
        @Override public URI toUri() { return URI.create("virtual://" + this); }
        @Override public Path toAbsolutePath() { return this; }
        @Override public Path toRealPath(LinkOption... options) { return this; }
        @Override public File toFile() { return fs.toReal(this).toFile(); }
        @Override public WatchKey register(WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers) {
            throw new UnsupportedOperationException();
        }
        @Override public int compareTo(Path other) { return toString().compareTo(other.toString()); }
        @Override public String toString() { return (absolute ? "/" : "") + String.join("/", parts); }
    }

    private static final class VirtualProvider extends FileSystemProvider {
        final VirtualFileSystem fs;
        final VirtualScratch config;
        final FileStore store;

        VirtualProvider(VirtualFileSystem fs) {
            this.fs = fs;
            this.config = fs.config;
            this.store = new FileStore() {
                @Override public String name() { return "virtual"; }
                @Override public String type() { return "virtual"; }
                @Override public boolean isReadOnly() { return false; }
                @Override public long getTotalSpace() { return 1024 * 1024; }
                @Override public long getUsableSpace() { return 1024 * 1024; }
                @Override public long getUnallocatedSpace() { return 1024 * 1024; }
                @Override public boolean supportsFileAttributeView(Class<? extends FileAttributeView> type) { return false; }
                @Override public boolean supportsFileAttributeView(String name) {
                    return ("posix".equals(name) && config.posix) || ("acl".equals(name) && config.acl);
                }
                @Override public <V extends FileStoreAttributeView> @Nullable V getFileStoreAttributeView(Class<V> type) { return null; }
                @Override public @Nullable Object getAttribute(String attribute) { return null; }
            };
        }

        private UserPrincipal ownerOf(VirtualPath path) {
            List<String> parts = path.parts();
            if (parts.isEmpty()) {
                return config.systemOwner;
            }
            if (parts.size() == 1) {
                return config.ancestorOwner;
            }
            if (parts.size() == 2) {
                return config.rootOwner;
            }
            String leaf = parts.getLast();
            return leaf.startsWith(".tool-scratch-owner-") || leaf.startsWith("owner-") ? config.probeOwner : config.rootOwner;
        }

        private Set<PosixFilePermission> permissionsOf(VirtualPath path) {
            int depth = path.parts().size();
            if (depth < 2) {
                return config.ancestorPermissions;
            }
            if (depth == 2) {
                return config.rootPermissions;
            }
            return depth == 3 ? config.createdDirPermissions : config.createdFilePermissions;
        }

        @Override public String getScheme() { return "virtual"; }
        @Override public FileSystem newFileSystem(URI uri, Map<String, ?> env) { return fs; }
        @Override public FileSystem getFileSystem(URI uri) { return fs; }
        @Override public Path getPath(URI uri) { return fs.getPath(uri.getPath()); }
        @Override public SeekableByteChannel newByteChannel(Path path, Set<? extends OpenOption> options, FileAttribute<?>... attrs) throws IOException {
            VirtualPath file = (VirtualPath) path;
            if (!config.failToOpenSuffix.isEmpty() && file.parts().getLast().endsWith(config.failToOpenSuffix)) {
                throw new IOException("simulated " + config.failToOpenSuffix + " failure");
            }
            if (config.failAtomicCreateFile && attrs.length > 0) {
                throw new UnsupportedOperationException("atomic file attributes unsupported");
            }
            return Files.newByteChannel(fs.toReal(file), options);
        }
        @Override public DirectoryStream<Path> newDirectoryStream(Path dir, DirectoryStream.Filter<? super Path> filter) {
            return new DirectoryStream<>() {
                @Override public Iterator<Path> iterator() { return Collections.emptyIterator(); }
                @Override public void close() { }
            };
        }
        @Override public void createDirectory(Path dir, FileAttribute<?>... attrs) throws IOException {
            if (config.failAtomicCreateDir && attrs.length > 0) {
                throw new UnsupportedOperationException("atomic dir attributes unsupported");
            }
            Files.createDirectory(fs.toReal((VirtualPath) dir));
        }
        @Override public void delete(Path path) throws IOException { Files.delete(fs.toReal((VirtualPath) path)); }
        @Override public void copy(Path source, Path target, CopyOption... options) { throw new UnsupportedOperationException(); }
        @Override public void move(Path source, Path target, CopyOption... options) { throw new UnsupportedOperationException(); }
        @Override public boolean isSameFile(Path path, Path path2) { return path.equals(path2); }
        @Override public boolean isHidden(Path path) { return false; }
        @Override public FileStore getFileStore(Path path) { return store; }
        @Override public void checkAccess(Path path, AccessMode... modes) { }

        @Override public <V extends FileAttributeView> @Nullable V getFileAttributeView(Path path, Class<V> type, LinkOption... options) {
            VirtualPath file = (VirtualPath) path;
            if (type == FileOwnerAttributeView.class) {
                return type.cast(new FileOwnerAttributeView() {
                    @Override public String name() { return "owner"; }
                    @Override public UserPrincipal getOwner() { return ownerOf(file); }
                    @Override public void setOwner(UserPrincipal owner) { }
                });
            }
            if (type == AclFileAttributeView.class && !config.returnNullAclView) {
                return type.cast(new AclFileAttributeView() {
                    @Override public String name() { return "acl"; }
                    @Override public UserPrincipal getOwner() { return ownerOf(file); }
                    @Override public void setOwner(UserPrincipal owner) { }
                    @Override public List<AclEntry> getAcl() { return file.parts().size() <= 2 ? config.aclForRoot : config.aclForCreated; }
                    @Override public void setAcl(List<AclEntry> entries) { }
                });
            }
            return null;
        }

        @Override public <A extends BasicFileAttributes> A readAttributes(Path path, Class<A> type, LinkOption... options) throws IOException {
            VirtualPath file = (VirtualPath) path;
            BasicFileAttributes real = Files.readAttributes(fs.toReal(file), BasicFileAttributes.class, options);
            boolean created = file.parts().size() >= 3;
            boolean symlink = created && config.createdAsSymlink;
            boolean other = created && config.createdAsOther;
            if (type != PosixFileAttributes.class) {
                if (!symlink && !other) {
                    return type.cast(real);
                }
                return type.cast(new BasicFileAttributes() {
                    @Override public FileTime lastModifiedTime() { return real.lastModifiedTime(); }
                    @Override public FileTime lastAccessTime() { return real.lastAccessTime(); }
                    @Override public FileTime creationTime() { return real.creationTime(); }
                    @Override public boolean isRegularFile() { return !symlink && !other && real.isRegularFile(); }
                    @Override public boolean isDirectory() { return !symlink && !other && real.isDirectory(); }
                    @Override public boolean isSymbolicLink() { return symlink || real.isSymbolicLink(); }
                    @Override public boolean isOther() { return other || real.isOther(); }
                    @Override public long size() { return real.size(); }
                    @Override public @Nullable Object fileKey() { return real.fileKey(); }
                });
            }
            Set<PosixFilePermission> permissions = permissionsOf(file);
            UserPrincipal owner = ownerOf(file);
            return type.cast(new PosixFileAttributes() {
                @Override public UserPrincipal owner() { return owner; }
                @Override public GroupPrincipal group() { return () -> "group"; }
                @Override public Set<PosixFilePermission> permissions() { return permissions; }
                @Override public FileTime lastModifiedTime() { return real.lastModifiedTime(); }
                @Override public FileTime lastAccessTime() { return real.lastAccessTime(); }
                @Override public FileTime creationTime() { return real.creationTime(); }
                @Override public boolean isRegularFile() { return !symlink && !other && real.isRegularFile(); }
                @Override public boolean isDirectory() { return !symlink && !other && real.isDirectory(); }
                @Override public boolean isSymbolicLink() { return symlink || real.isSymbolicLink(); }
                @Override public boolean isOther() { return other || real.isOther(); }
                @Override public long size() { return real.size(); }
                @Override public @Nullable Object fileKey() { return real.fileKey(); }
            });
        }

        @Override public Map<String, Object> readAttributes(Path path, String attributes, LinkOption... options) {
            if (!"unix:mode".equals(attributes) || config.unixModeUnsupported) {
                throw new UnsupportedOperationException(attributes);
            }
            return Map.of("mode", config.ancestorUnixMode);
        }

        @Override public void setAttribute(Path path, String attribute, Object value, LinkOption... options) { }
    }
}
