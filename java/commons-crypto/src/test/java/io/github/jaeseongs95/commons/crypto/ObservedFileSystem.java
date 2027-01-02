// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;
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
import java.nio.file.WatchService;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

import org.jspecify.annotations.Nullable;

/**
 * A file system with moments a test can use, over a real one: production code runs against the files of that one, and nothing changes but what a test asks for.
 *
 * <p>At the moment bytes are about to reach a file it records what that file looked like on disk (its size and whether only its owner may open it).
 * Each observation is taken at the instant itself and not by polling, so a test has no timing of its own.
 */
public final class ObservedFileSystem {
    record Observation(String file, long sizeBefore, boolean ownerOnly, String access) {
    }

    private final FileSystem real;
    private final Wrapper wrapper = new Wrapper();
    private final Provider provider = new Provider();
    private final List<Observation> observations = new CopyOnWriteArrayList<>();
    private final List<String> durability = new CopyOnWriteArrayList<>();
    private volatile boolean hardLinks = true;

    public ObservedFileSystem(FileSystem real) {
        this.real = real;
    }

    /** From now on this file system has no hard links, as FAT and exFAT have none: {@code Files.createLink} on it fails as it does there. */
    void withoutHardLinks() {
        hardLinks = false;
    }

    List<Observation> observations() {
        return List.copyOf(observations);
    }

    /**
     * What was forced to the device and what was named, in order: {@code force <size>} for a file, {@code force folder <name>} for a folder and {@code name <name>} for the name a
     * link or a move gave.
     */
    List<String> durability() {
        return List.copyOf(durability);
    }

    public Path wrap(Path path) {
        return (Path) Proxy.newProxyInstance(Path.class.getClassLoader(), new Class<?>[] {Path.class}, new PathHandler(path));
    }

    private static Path unwrap(Path path) {
        if (Proxy.isProxyClass(path.getClass()) && Proxy.getInvocationHandler(path) instanceof PathHandler handler) {
            return handler.real;
        }
        return path;
    }

    /** Whether the file system of a file has POSIX permissions; where it has none {@link Files#getFileAttributeView} gives null. */
    private static boolean posix(Path file) {
        return unwrap(file).getFileSystem().supportedFileAttributeViews().contains("posix");
    }

    /** Whether exactly the file's owner, and nobody else, has an allow entry on it. */
    static boolean ownerOnly(Path file) throws IOException {
        if (posix(file)) {
            return Files.getFileAttributeView(file, PosixFileAttributeView.class).readAttributes().permissions().equals(PosixFilePermissions.fromString("rw-------"));
        }
        // The access list names the owner that the file system gives to a file this process creates beside it.
        UserPrincipal owner = io.github.jaeseongs95.commons.files.OwnerOnly.ownerOfNewFiles(unwrap(file), ".test-owner-");
        List<AclEntry> entries = Files.getFileAttributeView(file, AclFileAttributeView.class).getAcl();
        return entries.size() == 1 && entries.getFirst().type() == AclEntryType.ALLOW && entries.getFirst().principal().equals(owner);
    }

    static String describeAccess(Path file) throws IOException {
        if (posix(file)) {
            return PosixFilePermissions.toString(Files.getFileAttributeView(file, PosixFileAttributeView.class).readAttributes().permissions());
        }
        List<String> principals = new ArrayList<>();
        for (AclEntry entry : Files.getFileAttributeView(file, AclFileAttributeView.class).getAcl()) {
            principals.add(entry.type() + ":" + entry.principal().getName());
        }
        return String.join(",", principals);
    }

    private Observation observe(Path file) throws IOException {
        return new Observation(file.getFileName().toString(), Files.size(file), ownerOnly(file), describeAccess(file));
    }

    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private final class PathHandler implements InvocationHandler {
        final Path real;

        @Override
        public Object invoke(Object proxy, java.lang.reflect.Method method, Object @Nullable [] arguments) throws Throwable {
            if (method.getName().equals("getFileSystem") && method.getParameterCount() == 0) {
                return wrapper;
            }
            // the arguments are null only for a method without parameters
            if (arguments != null && method.getName().equals("equals") && method.getParameterCount() == 1) {
                return arguments[0] instanceof Path other && real.equals(unwrap(other));
            }
            Object[] plain = arguments == null ? null : arguments.clone();
            if (plain != null) {
                for (int i = 0; i < plain.length; i++) {
                    if (plain[i] instanceof Path path) {
                        plain[i] = unwrap(path);
                    }
                }
            }
            try {
                Object result = method.invoke(real, plain);
                return result instanceof Path path ? wrap(path) : result;
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        }
    }

    private final class Wrapper extends FileSystem {
        @Override
        public FileSystemProvider provider() {
            return provider;
        }

        @Override
        public void close() throws IOException {
            real.close();
        }

        @Override
        public boolean isOpen() {
            return real.isOpen();
        }

        @Override
        public boolean isReadOnly() {
            return real.isReadOnly();
        }

        @Override
        public String getSeparator() {
            return real.getSeparator();
        }

        @Override
        public Iterable<Path> getRootDirectories() {
            return real.getRootDirectories();
        }

        @Override
        public Iterable<FileStore> getFileStores() {
            return real.getFileStores();
        }

        @Override
        public Set<String> supportedFileAttributeViews() {
            return real.supportedFileAttributeViews();
        }

        @Override
        public Path getPath(String first, String... more) {
            return wrap(real.getPath(first, more));
        }

        @Override
        public PathMatcher getPathMatcher(String syntaxAndPattern) {
            return real.getPathMatcher(syntaxAndPattern);
        }

        @Override
        public UserPrincipalLookupService getUserPrincipalLookupService() {
            return real.getUserPrincipalLookupService();
        }

        @Override
        public WatchService newWatchService() throws IOException {
            return real.newWatchService();
        }
    }

    private final class Provider extends FileSystemProvider {
        private FileSystemProvider delegate() {
            return real.provider();
        }

        @Override
        public String getScheme() {
            return delegate().getScheme();
        }

        @Override
        public FileSystem newFileSystem(URI uri, Map<String, ?> environment) {
            throw new UnsupportedOperationException();
        }

        @Override
        public FileSystem getFileSystem(URI uri) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Path getPath(URI uri) {
            return wrap(delegate().getPath(uri));
        }

        /** A channel of the delegate that notes who may read the file before each write to it. */
        @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
        private final class ObservedChannel implements SeekableByteChannel {
            private final Path file;
            private final SeekableByteChannel channel;

            @Override
            public int read(ByteBuffer destination) throws IOException {
                return channel.read(destination);
            }

            @Override
            public int write(ByteBuffer source) throws IOException {
                if (source.hasRemaining()) {
                    observations.add(observe(file));
                }
                return channel.write(source);
            }

            @Override
            public long position() throws IOException {
                return channel.position();
            }

            @Override
            public SeekableByteChannel position(long newPosition) throws IOException {
                channel.position(newPosition);
                return this;
            }

            @Override
            public long size() throws IOException {
                return channel.size();
            }

            @Override
            public SeekableByteChannel truncate(long size) throws IOException {
                channel.truncate(size);
                return this;
            }

            @Override
            public boolean isOpen() {
                return channel.isOpen();
            }

            @Override
            public void close() throws IOException {
                channel.close();
            }
        }

        @Override
        public SeekableByteChannel newByteChannel(Path path, Set<? extends OpenOption> options, FileAttribute<?>... attributes) throws IOException {
            Path file = unwrap(path);
            return new ObservedChannel(file, delegate().newByteChannel(file, options, attributes));
        }

        /** A file channel of the delegate that notes who may read the file before each write to it, and each time it is forced to the device. */
        @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
        private final class ObservedFileChannel extends FileChannel {
            private final Path file;
            private final FileChannel channel;

            private void beforeWrite(ByteBuffer source) throws IOException {
                if (source.hasRemaining()) {
                    observations.add(observe(file));
                }
            }

            @Override
            public int read(ByteBuffer destination) throws IOException {
                return channel.read(destination);
            }

            @Override
            public long read(ByteBuffer[] destinations, int offset, int length) throws IOException {
                return channel.read(destinations, offset, length);
            }

            @Override
            public int read(ByteBuffer destination, long position) throws IOException {
                return channel.read(destination, position);
            }

            @Override
            public int write(ByteBuffer source) throws IOException {
                beforeWrite(source);
                return channel.write(source);
            }

            @Override
            public long write(ByteBuffer[] sources, int offset, int length) throws IOException {
                for (int i = offset; i < offset + length; i++) {
                    beforeWrite(sources[i]);
                }
                return channel.write(sources, offset, length);
            }

            @Override
            public int write(ByteBuffer source, long position) throws IOException {
                beforeWrite(source);
                return channel.write(source, position);
            }

            @Override
            public long position() throws IOException {
                return channel.position();
            }

            @Override
            public FileChannel position(long newPosition) throws IOException {
                channel.position(newPosition);
                return this;
            }

            @Override
            public long size() throws IOException {
                return channel.size();
            }

            @Override
            public FileChannel truncate(long size) throws IOException {
                channel.truncate(size);
                return this;
            }

            @Override
            public void force(boolean metaData) throws IOException {
                channel.force(metaData);
                durability.add(Files.isDirectory(file) ? "force folder " + file.getFileName() : "force " + channel.size());
            }

            @Override
            public long transferTo(long position, long count, WritableByteChannel target) throws IOException {
                return channel.transferTo(position, count, target);
            }

            @Override
            public long transferFrom(ReadableByteChannel source, long position, long count) {
                throw new UnsupportedOperationException("A transfer into a file would escape the observation.");
            }

            @Override
            public MappedByteBuffer map(MapMode mode, long position, long size) {
                throw new UnsupportedOperationException("A mapped file would escape the observation.");
            }

            @Override
            public FileLock lock(long position, long size, boolean shared) throws IOException {
                return channel.lock(position, size, shared);
            }

            @Override
            public FileLock tryLock(long position, long size, boolean shared) throws IOException {
                return channel.tryLock(position, size, shared);
            }

            @Override
            protected void implCloseChannel() throws IOException {
                channel.close();
            }
        }

        @Override
        public FileChannel newFileChannel(Path path, Set<? extends OpenOption> options, FileAttribute<?>... attributes) throws IOException {
            Path file = unwrap(path);
            return new ObservedFileChannel(file, delegate().newFileChannel(file, options, attributes));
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
        public DirectoryStream<Path> newDirectoryStream(Path directory, DirectoryStream.Filter<? super Path> filter) throws IOException {
            return new WrappedEntries(delegate().newDirectoryStream(unwrap(directory), entry -> filter.accept(wrap(entry))));
        }

        @Override
        public void createDirectory(Path directory, FileAttribute<?>... attributes) throws IOException {
            delegate().createDirectory(unwrap(directory), attributes);
        }

        @Override
        public void delete(Path path) throws IOException {
            delegate().delete(unwrap(path));
        }

        @Override
        public void copy(Path source, Path target, CopyOption... options) throws IOException {
            delegate().copy(unwrap(source), unwrap(target), options);
        }

        @Override
        public void move(Path source, Path target, CopyOption... options) throws IOException {
            delegate().move(unwrap(source), unwrap(target), options);
            durability.add("name " + unwrap(target).getFileName());
        }

        @Override
        public void createLink(Path link, Path existing) throws IOException {
            if (!hardLinks) {
                throw new UnsupportedOperationException("This file system has no hard links.");
            }
            delegate().createLink(unwrap(link), unwrap(existing));
            durability.add("name " + unwrap(link).getFileName());
        }

        @Override
        public boolean isSameFile(Path path, Path other) throws IOException {
            return delegate().isSameFile(unwrap(path), unwrap(other));
        }

        @Override
        public boolean isHidden(Path path) throws IOException {
            return delegate().isHidden(unwrap(path));
        }

        @Override
        public FileStore getFileStore(Path path) throws IOException {
            return delegate().getFileStore(unwrap(path));
        }

        @Override
        public void checkAccess(Path path, AccessMode... modes) throws IOException {
            delegate().checkAccess(unwrap(path), modes);
        }

        @Override
        public <V extends FileAttributeView> V getFileAttributeView(Path path, Class<V> type, LinkOption... options) {
            return delegate().getFileAttributeView(unwrap(path), type, options);
        }

        @Override
        public <A extends BasicFileAttributes> A readAttributes(Path path, Class<A> type, LinkOption... options) throws IOException {
            return delegate().readAttributes(unwrap(path), type, options);
        }

        @Override
        public Map<String, Object> readAttributes(Path path, String attributes, LinkOption... options) throws IOException {
            return delegate().readAttributes(unwrap(path), attributes, options);
        }

        @Override
        public void setAttribute(Path path, String attribute, Object value, LinkOption... options) throws IOException {
            delegate().setAttribute(unwrap(path), attribute, value, options);
        }
    }
}
