// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.test.LinkFixtures;
import io.github.jaeseongs95.commons.test.PathNames;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * A sorted walk reads the entries of a folder in the order of their names, the same on every file system: the bytes it may hash and the files it may count are spent in that
 * order, so the same folder must not be read to another end on another platform.
 */
@NullMarked
@VeridgerKind("SEC")
class SortedWalkTest {
    @TempDir
    Path work;

    /** What a walk meets, as {@code kind relative/path}, in the order it meets it. */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class Recording extends SimpleFileVisitor<Path> {
        private final Path root;
        private final List<String> events = new ArrayList<>();

        private String name(Path path) {
            return root.equals(path) ? "." : PathNames.slashed(root.relativize(path));
        }

        @Override
        public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
            events.add("pre " + name(directory));
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
            events.add("file " + name(file));
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult visitFileFailed(Path file, IOException failure) {
            events.add("failed " + name(file));
            return FileVisitResult.CONTINUE;
        }

        @Override
        public FileVisitResult postVisitDirectory(Path directory, @Nullable IOException failure) {
            events.add((failure == null ? "post " : "post-failed ") + name(directory));
            return FileVisitResult.CONTINUE;
        }
    }

    private void tree() throws IOException {
        // Made in an order that no listing gives back: neither the names' nor the reverse of it. No two names differ only in case, so the folder holds all of them on a file system
        // that folds case, and the upper-case names sort before the lower-case ones by code unit but not by a folded comparison.
        for (String name : List.of("m.txt", "B.txt", "a.txt", "z.txt", "~.txt", "d.txt", "C.txt")) {
            Files.writeString(work.resolve(name), name, StandardCharsets.UTF_8);
        }
        Files.createDirectories(work.resolve("sub").resolve("inner"));
        Files.writeString(work.resolve("sub").resolve("y"), "y");
        Files.writeString(work.resolve("sub").resolve("X"), "x");
        Files.writeString(work.resolve("sub").resolve("inner").resolve("1"), "1");
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0158")
    void theEntriesOfAFolderAreVisitedByTheCodeUnitsOfTheirNamesFoldersAmongThem() throws IOException {
        tree();
        Recording walk = new Recording(work);
        SortedWalk.walk(work, walk);
        assertEquals(List.of("pre .", "file B.txt", "file C.txt", "file a.txt", "file d.txt", "file m.txt", "pre sub", "file sub/X", "pre sub/inner", "file sub/inner/1", "post sub/inner",
                "file sub/y", "post sub", "file z.txt", "file ~.txt", "post ."), walk.events);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0159")
    void aFileIsWalkedAsItself() throws IOException {
        Path file = Files.writeString(work.resolve("only.txt"), "x");
        Recording walk = new Recording(file);
        SortedWalk.walk(file, walk);
        assertEquals(List.of("file ."), walk.events);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0160")
    void aStartThatIsNotThereIsOneFailure() throws IOException {
        Path gone = work.resolve("gone");
        Recording walk = new Recording(gone);
        SortedWalk.walk(gone, walk);
        assertEquals(List.of("failed ."), walk.events);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0161")
    void skipSubtreeLeavesAFolderWithoutItsPostVisitAndTheRestGoesOn() throws IOException {
        tree();
        List<String> events = new ArrayList<>();
        SortedWalk.walk(work, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                events.add("pre " + directory.getFileName());
                return directory.getFileName().toString().equals("sub") ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                events.add("file " + file.getFileName());
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, @Nullable IOException failure) {
                events.add("post " + directory.getFileName());
                return FileVisitResult.CONTINUE;
            }
        });
        assertTrue(events.contains("pre sub"));
        assertTrue(events.stream().noneMatch(event -> event.equals("post sub") || event.equals("pre inner") || event.equals("file y")), events.toString());
        assertTrue(events.contains("file z.txt"), "the siblings after the skipped folder are visited");
        assertEquals("post " + work.getFileName(), events.getLast());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0162")
    void skipSiblingsLeavesTheRestOfTheFolderAndTerminateEndsTheWalk() throws IOException {
        tree();
        List<String> skipped = new ArrayList<>();
        SortedWalk.walk(work, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                skipped.add(file.getFileName().toString());
                return file.getFileName().toString().equals("C.txt") ? FileVisitResult.SKIP_SIBLINGS : FileVisitResult.CONTINUE;
            }
        });
        assertEquals(List.of("B.txt", "C.txt"), skipped, "nothing after C.txt in its folder, the folders after it included");

        List<String> terminated = new ArrayList<>();
        SortedWalk.walk(work, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                terminated.add(file.getFileName().toString());
                return terminated.size() == 3 ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, @Nullable IOException failure) {
                terminated.add("post");
                return FileVisitResult.CONTINUE;
            }
        });
        assertEquals(List.of("B.txt", "C.txt", "a.txt"), terminated);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0007")
    void directoryLinksToExternalAndCyclicTargetsAreVisitedAsFilesAndNeverDescended() throws IOException {
        Path root = Files.createDirectory(work.resolve("root"));
        Path external = Files.createDirectory(work.resolve("external"));
        Files.writeString(external.resolve("secret.txt"), "outside", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("a.txt"), "a", StandardCharsets.UTF_8);

        Path extLink = root.resolve("ext-link");
        Path cycleLink = root.resolve("loop-link");
        LinkFixtures.directoryLink(extLink, external);
        LinkFixtures.directoryLink(cycleLink, root);
        try {
            Recording walk = new Recording(root);
            SortedWalk.walk(root, walk);
            assertEquals(List.of("pre .", "file a.txt", "file ext-link", "file loop-link", "post ."), walk.events);

            Recording direct = new Recording(extLink);
            SortedWalk.walk(extLink, direct);
            assertEquals(List.of("file ."), direct.events, "starting directly at a directory link does not descend");
        } finally {
            Files.deleteIfExists(cycleLink);
            Files.deleteIfExists(extLink);
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0163")
    void junctionsToExternalAndCyclicTargetsAreVisitedAsFilesAndNeverDescended() throws IOException {
        Path root = Files.createDirectory(work.resolve("jroot"));
        Path external = Files.createDirectory(work.resolve("jext"));
        Files.writeString(external.resolve("secret.txt"), "outside", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("a.txt"), "a", StandardCharsets.UTF_8);

        Path extJunction = LinkFixtures.junctionOrSkip(root.resolve("ext-j"), external);
        Path cycleJunction = LinkFixtures.junctionOrSkip(root.resolve("loop-j"), root);
        try {
            Recording walk = new Recording(root);
            SortedWalk.walk(root, walk);
            assertEquals(List.of("pre .", "file a.txt", "file ext-j", "file loop-j", "post ."), walk.events);
        } finally {
            Files.deleteIfExists(cycleJunction);
            Files.deleteIfExists(extJunction);
        }
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0164")
    void symbolicLinksToExternalAndCyclicFoldersAreVisitedAsFilesAndNeverDescended() throws IOException {
        Path root = Files.createDirectory(work.resolve("sroot"));
        Path external = Files.createDirectory(work.resolve("sext"));
        Files.writeString(external.resolve("secret.txt"), "outside", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("a.txt"), "a", StandardCharsets.UTF_8);

        Path extSym = LinkFixtures.symbolicLink(root.resolve("ext-s"), external);
        Path cycleSym = LinkFixtures.symbolicLink(root.resolve("loop-s"), root);
        try {
            Recording walk = new Recording(root);
            SortedWalk.walk(root, walk);
            assertEquals(List.of("pre .", "file a.txt", "file ext-s", "file loop-s", "post ."), walk.events);
        } finally {
            Files.deleteIfExists(cycleSym);
            Files.deleteIfExists(extSym);
        }
    }
}
