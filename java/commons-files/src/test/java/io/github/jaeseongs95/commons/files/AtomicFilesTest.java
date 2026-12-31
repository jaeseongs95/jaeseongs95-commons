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

import io.github.jaeseongs95.commons.test.FileSystemFeatures;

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
    void replaceTakesTheFileThatWasThereAndLeavesNoDraft() throws IOException {
        Path target = folder.resolve("a.json");
        Files.writeString(target, "old", StandardCharsets.UTF_8);
        AtomicFiles.replace(draftWith(target, "new"), target);
        assertEquals("new", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("a.json"), names());
    }

    @Test
    void replaceMakesTheFileWhenNoneWasThere() throws IOException {
        Path target = folder.resolve("a.json");
        AtomicFiles.replace(draftWith(target, "first"), target);
        assertEquals("first", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("a.json"), names());
    }

    @Test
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
    void replaceOfADraftThatIsNotThereFails() {
        Path target = folder.resolve("a.json");
        assertThrows(NoSuchFileException.class, () -> AtomicFiles.replace(folder.resolve("no-draft.tmp"), target));
    }

    @Test
    void createNewGivesTheDraftTheNameWhenNoFileHasIt() throws IOException {
        Path target = folder.resolve("host-id");
        assertTrue(AtomicFiles.createNew(draftWith(target, "mine"), target));
        assertEquals("mine", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("host-id"), names(), "the draft is gone");
    }

    @Test
    void createNewNeverReplacesAFileThatHasTheName() throws IOException {
        Path target = folder.resolve("host-id");
        Files.writeString(target, "theirs", StandardCharsets.UTF_8);
        assertFalse(AtomicFiles.createNew(draftWith(target, "mine"), target));
        assertEquals("theirs", Files.readString(target, StandardCharsets.UTF_8));
        assertEquals(List.of("host-id"), names(), "the lost draft is gone");
    }

    @Test
    void createNewFailsAndRemovesTheDraftWhenTheFolderOfTheTargetIsNotThere() throws IOException {
        Path target = folder.resolve("missing").resolve("host-id");
        Path draft = draftWith(folder.resolve("host-id"), "mine");
        assertThrows(IOException.class, () -> AtomicFiles.createNew(draft, target));
        assertFalse(Files.exists(draft));
    }

    @Test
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
    void createNewRefusesARootTargetAndDiscardsTheDraft() throws IOException {
        Path draft = draftWith(folder.resolve("seed.txt"), "data");
        assertThrows(IllegalArgumentException.class, () -> AtomicFiles.createNew(draft, folder.getRoot()));
        assertFalse(Files.exists(draft), "the draft is discarded even when target is a root");
    }

    @Test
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
