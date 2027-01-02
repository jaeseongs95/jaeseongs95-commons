// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIf;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.FileSystemFeatures;

@VeridgerKind("UNIT")
class AtomicFilesTest {
    @TempDir
    Path folder;

    private Path draftWith(Path target, String content) throws IOException {
        Path draft = AtomicFiles.createDraft(target);
        Files.writeString(draft, content, StandardCharsets.UTF_8);
        return draft;
    }

    private List<String> names() throws IOException {
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.map(entry -> entry.getFileName().toString()).sorted().toList();
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0594")
    void aDraftIsMadeBesideItsTargetAndNoTwoDraftsShareAName() throws IOException {
        Path target = folder.resolve("settings.json");
        Set<Path> drafts = new HashSet<>();
        for (int count = 0; count < 50; count++) {
            Path draft = AtomicFiles.createDraft(target);
            assertTrue(Files.isRegularFile(draft), draft.toString());
            assertEquals(folder, draft.getParent(), "on the same file system, where the move is a rename");
            assertNotEquals(target, draft);
            assertTrue(drafts.add(draft), draft.toString());
        }
        assertThrows(IllegalArgumentException.class, () -> AtomicFiles.createDraft(folder.getRoot()));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0595")
    void aRelativeTargetGetsItsDraftInTheWorkingDirectory() throws IOException {
        Path target = Path.of("settings.json");
        Path draft = AtomicFiles.createDraft(target);
        try {
            assertEquals(target.toAbsolutePath().getParent(), draft.toAbsolutePath().getParent());
        } finally {
            Files.delete(draft);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0596")
    void replaceTakesTheFileThatWasThereAndLeavesNoDraft() throws IOException {
        Path target = folder.resolve("a.json");
        Files.writeString(target, "old", StandardCharsets.UTF_8);
        AtomicFiles.replace(draftWith(target, "new"), target);
        assertEquals("new", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("a.json"), names());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0597")
    void replaceMakesTheFileWhenNoneWasThere() throws IOException {
        Path target = folder.resolve("a.json");
        AtomicFiles.replace(draftWith(target, "first"), target);
        assertEquals("first", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("a.json"), names());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0598")
    void replaceRemovesTheDraftAlsoWhenItCannotMoveIt() throws IOException {
        // A target that is a folder holding something cannot be replaced by a file on any file system.
        Path target = Files.createDirectory(folder.resolve("a.json"));
        Files.writeString(target.resolve("inside"), "x", StandardCharsets.UTF_8);
        Path draft = draftWith(target, "new");
        assertThrows(IOException.class, () -> AtomicFiles.replace(draft, target));
        assertFalse(Files.exists(draft), "a failed publication leaves no draft behind");
        assertEquals("x", Files.readString(target.resolve("inside"), StandardCharsets.UTF_8));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0599")
    void replaceOfADraftThatIsNotThereFails() {
        Path target = folder.resolve("a.json");
        assertThrows(NoSuchFileException.class, () -> AtomicFiles.replace(folder.resolve("no-draft.tmp"), target));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0600")
    void replaceWithPropertiesPreservesRuntimeExceptionOverDeleteFailure() {
        java.nio.file.spi.FileSystemProvider delegate = folder.getFileSystem().provider();
        java.nio.file.spi.FileSystemProvider failing = new java.nio.file.spi.FileSystemProvider() {
            private final java.nio.file.spi.FileSystemProvider self = this;
            private final FileSystem fs = new FileSystem() {
                @Override public java.nio.file.spi.FileSystemProvider provider() { return self; }
                @Override public void close() {}
                @Override public boolean isOpen() { return true; }
                @Override public boolean isReadOnly() { return false; }
                @Override public String getSeparator() { return folder.getFileSystem().getSeparator(); }
                @Override public Iterable<Path> getRootDirectories() { return folder.getFileSystem().getRootDirectories(); }
                @Override public Iterable<java.nio.file.FileStore> getFileStores() { return folder.getFileSystem().getFileStores(); }
                @Override public Set<String> supportedFileAttributeViews() { return folder.getFileSystem().supportedFileAttributeViews(); }
                @Override public Path getPath(String first, String... more) { return wrap(folder.getFileSystem().getPath(first, more)); }
                @Override public java.nio.file.PathMatcher getPathMatcher(String syntaxAndPattern) { return folder.getFileSystem().getPathMatcher(syntaxAndPattern); }
                @Override public java.nio.file.attribute.UserPrincipalLookupService getUserPrincipalLookupService() { return folder.getFileSystem().getUserPrincipalLookupService(); }
                @Override public java.nio.file.WatchService newWatchService() throws IOException { return folder.getFileSystem().newWatchService(); }
            };

            private Path wrap(Path real) {
                return (Path) java.lang.reflect.Proxy.newProxyInstance(
                        Path.class.getClassLoader(),
                        new Class<?>[] {Path.class},
                        (_, method, args) -> switch (method.getName()) {
                            case "getFileSystem" -> fs;
                            case "toAbsolutePath" -> wrap(real.toAbsolutePath());
                            case "normalize" -> wrap(real.normalize());
                            case "getParent" -> { Path p = real.getParent(); yield p == null ? null : wrap(p); }
                            case "getFileName" -> { Path p = real.getFileName(); yield p == null ? null : wrap(p); }
                            case "resolve" -> {
                                Object arg = args != null ? args[0] : null;
                                yield wrap(arg instanceof Path p ? real.resolve(unwrap(p)) : real.resolve(java.util.Objects.requireNonNull((String) arg)));
                            }
                            case "toString" -> real.toString();
                            case "equals" -> args != null && args.length == 1 && args[0] instanceof Path other && real.equals(unwrap(other));
                            case "hashCode" -> real.hashCode();
                            default -> method.invoke(real, args);
                        });
            }

            private Path unwrap(Path path) {
                return java.lang.reflect.Proxy.isProxyClass(path.getClass()) ? folder.getFileSystem().getPath(path.toString()) : path;
            }

            @Override public String getScheme() { return "atomicfail"; }
            @Override public FileSystem newFileSystem(java.net.URI uri, java.util.Map<String, ?> env) { return fs; }
            @Override public FileSystem getFileSystem(java.net.URI uri) { return fs; }
            @Override public Path getPath(java.net.URI uri) { return wrap(delegate.getPath(uri)); }
            @Override public java.nio.channels.SeekableByteChannel newByteChannel(Path path, Set<? extends java.nio.file.OpenOption> options, java.nio.file.attribute.FileAttribute<?>... attrs) throws IOException {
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
                    throw new IOException("CLEANUP_BOOM");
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
        Path target = failing.getFileSystem(java.net.URI.create("atomicfail:///")).getPath(folder.resolve("props.properties").toString());
        java.util.Properties failingProps = new java.util.Properties() {
            @Override
            public void store(java.io.Writer writer, String comments) {
                throw new IllegalStateException("PRIMARY_STORE_BOOM");
            }
        };
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> AtomicFiles.replaceWithProperties(target, failingProps, null));
        assertEquals("PRIMARY_STORE_BOOM", thrown.getMessage());
        assertEquals(1, thrown.getSuppressed().length);
        assertEquals("CLEANUP_BOOM", thrown.getSuppressed()[0].getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0601")
    void createNewGivesTheDraftTheNameWhenNoFileHasIt() throws IOException {
        Path target = folder.resolve("host-id");
        assertTrue(AtomicFiles.createNew(draftWith(target, "mine"), target));
        assertEquals("mine", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("host-id"), names(), "the draft is gone");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0602")
    void createNewNeverReplacesAFileThatHasTheName() throws IOException {
        Path target = folder.resolve("host-id");
        Files.writeString(target, "theirs", StandardCharsets.UTF_8);
        assertFalse(AtomicFiles.createNew(draftWith(target, "mine"), target));
        assertEquals("theirs", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("host-id"), names(), "the lost draft is gone");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0603")
    void createNewFailsAndRemovesTheDraftWhenTheFolderOfTheTargetIsNotThere() throws IOException {
        Path target = folder.resolve("missing").resolve("host-id");
        Path draft = draftWith(folder.resolve("host-id"), "mine");
        assertThrows(IOException.class, () -> AtomicFiles.createNew(draft, target));
        assertFalse(Files.exists(draft));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0604")
    void ofManyWritersThatRaceForOneNameExactlyOneWinsAndTheFileIsItsWholeContent() throws Exception {
        Path target = folder.resolve("host-id");
        int writers = 16;
        // Long, distinct contents: a file that mixed two writers, or showed a part of one, matches none of them.
        List<String> contents = new ArrayList<>();
        for (int writer = 0; writer < writers; writer++) {
            contents.add(("writer-" + writer + "-").repeat(2000));
        }
        CountDownLatch ready = new CountDownLatch(writers);
        CountDownLatch go = new CountDownLatch(1);
        // shutdownNow interrupts a writer still waiting at the gate when an assertion fails; close then waits until every writer has ended, so none outlives the test's folder.
        try (ExecutorService pool = Executors.newFixedThreadPool(writers)) {
            try {
                List<Future<Boolean>> results = new ArrayList<>();
                for (String content : contents) {
                    Callable<Boolean> writer = () -> {
                        Path draft = draftWith(target, content);
                        ready.countDown();
                        go.await();
                        return AtomicFiles.createNew(draft, target);
                    };
                    results.add(pool.submit(writer));
                }
                ready.await();
                go.countDown();
                int winners = 0;
                for (Future<Boolean> result : results) {
                    winners += result.get() ? 1 : 0;
                }
                assertEquals(1, winners);
            } finally {
                pool.shutdownNow();
            }
        }
        String stored = Files.readString(target, StandardCharsets.UTF_8);
        assertTrue(contents.contains(stored), "the file is one writer's whole content");
        assertEquals(List.of("host-id"), names(), "no writer left a draft");
    }

    /**
     * A reader that has the file open while it is replaced goes on reading the file it opened, and the name holds one whole file. Windows may refuse the rename over a name that
     * another handle has open with {@link AccessDeniedException}: then the file is as it was, and the draft is removed all the same.
     */
    @Test
    @VeridgerCase("CF-TC-UNIT-0605")
    void aReaderThatIsInTheMiddleOfAFileThatIsReplacedReadsThatFileToItsEnd() throws Exception {
        String older = "old-".repeat(50_000);
        String newer = "new-".repeat(50_000);
        Path target = Files.writeString(folder.resolve("state.json"), older, StandardCharsets.UTF_8);
        String stays = newer;
        try (InputStream reader = Files.newInputStream(target)) {
            byte[] start = reader.readNBytes(1_000);
            try {
                AtomicFiles.replace(draftWith(target, newer), target);
            } catch (AccessDeniedException refusedWhileRead) {
                stays = older;
            }
            String read = new String(start, StandardCharsets.UTF_8) + new String(reader.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(older, read, "the reader has the whole file it opened");
        }
        assertEquals(stays, Files.readString(target, StandardCharsets.UTF_8), "the name holds the new file, or the old one when the system refused");
        assertEquals(List.of("state.json"), names(), "no draft is left");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0606")
    @DisabledIf(value = FileSystemFeatures.MANDATORY_LOCKS, disabledReason = "an open file is not renamed over where the system enforces sharing modes")
    void aFileIsReplacedUnderItsReaderWhereTheSystemAllowsIt() throws Exception {
        Path target = Files.writeString(folder.resolve("state.json"), "old", StandardCharsets.UTF_8);
        try (InputStream reader = Files.newInputStream(target)) {
            AtomicFiles.replace(draftWith(target, "new"), target);
            assertEquals("old", new String(reader.readAllBytes(), StandardCharsets.UTF_8));
        }
        assertEquals("new", Files.readString(target, StandardCharsets.UTF_8));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0607")
    void createNewRefusesARootTargetAndDiscardsTheDraft() throws IOException {
        Path draft = draftWith(folder.resolve("seed.txt"), "data");
        assertThrows(IllegalArgumentException.class, () -> AtomicFiles.createNew(draft, folder.getRoot()));
        assertFalse(Files.exists(draft), "the draft is discarded even when target is a root");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0608")
    void rootAndDotSegmentTargetsAreRejectedAcrossAllOperations() throws IOException {
        Path empty = Path.of("");
        Path traversal = folder.resolve("sub").resolve("..").resolve("file.txt");
        Path dot = folder.resolve(".");
        Path dotDot = folder.resolve("..");
        Path normalizedRoot = folder.getRoot().resolve(".");
        for (Path bad : List.of(empty, traversal, dot, dotDot, normalizedRoot)) {
            assertThrows(IllegalArgumentException.class, () -> AtomicFiles.requireTargetFile(bad), bad.toString());
            assertThrows(IllegalArgumentException.class, () -> AtomicFiles.createDraft(bad), bad.toString());
            assertThrows(IllegalArgumentException.class, () -> AtomicFiles.replaceWithProperties(bad, new java.util.Properties(), null), bad.toString());
            Path draft1 = draftWith(folder.resolve("s1.tmp"), "x");
            assertThrows(IllegalArgumentException.class, () -> AtomicFiles.replace(draft1, bad), bad.toString());
            assertFalse(Files.exists(draft1));
            Path draft2 = draftWith(folder.resolve("s2.tmp"), "x");
            assertThrows(IllegalArgumentException.class, () -> AtomicFiles.createNew(draft2, bad), bad.toString());
            assertFalse(Files.exists(draft2));
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0609")
    void replaceReplacesAnExistingFileOnJimfsWithAtomicMoveAndReplaceExisting() throws IOException {
        try (FileSystem fs = Jimfs.newFileSystem(Configuration.unix())) {
            Path dir = Files.createDirectories(fs.getPath("/work/sub"));
            Path target = Files.writeString(dir.resolve("state.json"), "old", StandardCharsets.UTF_8);
            Path draft = AtomicFiles.createDraft(target);
            Files.writeString(draft, "new", StandardCharsets.UTF_8);

            AtomicFiles.replace(draft, target);

            assertEquals("new", Files.readString(target, StandardCharsets.UTF_8));
            assertFalse(Files.exists(draft));
        }
    }
}
