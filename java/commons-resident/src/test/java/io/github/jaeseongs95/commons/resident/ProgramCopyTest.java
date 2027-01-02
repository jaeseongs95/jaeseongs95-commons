// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.resident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.Closeable;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.FileLocks;
import io.github.jaeseongs95.commons.files.PathGuards;
import io.github.jaeseongs95.commons.securefiles.FileProtection;
import io.github.jaeseongs95.commons.test.FaultFileSystem;
import io.github.jaeseongs95.commons.test.FaultFileSystem.Operation;
import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;
import io.github.jaeseongs95.commons.test.Parallel;

/** The copies that a program runs from: installing, replacing, pruning, their links and their races. */
@VeridgerKind("UNIT")
class ProgramCopyTest {

    private static final FileTime OF_THE_OTHER_CLIENT = FileTime.from(Instant.parse("2020-01-01T00:00:00Z"));
    private static final String NAME = "program.jar";

    @TempDir
    Path home;

    private Path root() {
        return home.resolve(".state").resolve("runtime");
    }

    private ProgramCopy copies() {
        return new ProgramCopy(home, new FileProtection.Unprotected());
    }

    private Path source(String content) throws IOException {
        return Files.writeString(home.resolve("source.jar"), content, StandardCharsets.UTF_8);
    }

    private Path install(ProgramCopy copies, Path source, String build) throws IOException {
        return copies.install(source, root().resolve(build), NAME);
    }

    private static List<String> names(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    // TODO-CASE An install makes the copy below the base with the bytes of the source and uses a copy that is there again.
    @Test
    @DisplayName("a copy is made once and used again")
    void aCopyIsMadeAndUsedAgain() throws IOException {
        Path source = source("program");

        Path copy = install(copies(), source, "build-a");

        assertThat(copy).isEqualTo(root().resolve("build-a").resolve(NAME)).hasContent("program");
        assertThat(install(copies(), source, "build-a")).isEqualTo(copy);
    }

    // TODO-CASE Installing from a missing source throws and leaves no temporary file behind.
    @Test
    @DisplayName("a missing source leaves nothing behind")
    void aMissingSourceLeavesNothing() throws IOException {
        assertThatThrownBy(() -> install(copies(), home.resolve("does-not-exist.jar"), "build-missing")).isInstanceOf(NoSuchFileException.class);

        assertThat(names(root().resolve("build-missing"))).isEmpty();
    }

    // TODO-CASE A copy that is not byte for byte the program file is refused and stays as it is.
    @Test
    @DisplayName("a copy of another program is refused")
    void aCopyOfAnotherProgramIsRefused() throws IOException {
        Path source = source("program");
        Path copy = install(copies(), source, "build-a");
        Files.writeString(copy, "progrom");

        assertThatThrownBy(() -> install(copies(), source, "build-a")).isInstanceOf(FileSystemException.class).hasMessageContaining(copy.toString())
                .hasMessageContaining("not the program of this version");
        assertThat(copy).hasContent("progrom");
    }

    // TODO-CASE A copy that another account can change is refused, and so is a copy in a folder that another account can change.
    @Test
    @DisplayName("a copy that another account can change is refused")
    void aCopyThatAnotherAccountCanChangeIsRefused() throws IOException {
        assumeTrue(ForeignAccess.supported(home), "another account is kept out by permissions or ACLs");
        Path source = source("program");
        ForeignAccess.grantReadWrite(install(copies(), source, "build-a"));

        assertThatThrownBy(() -> install(copies(), source, "build-a")).isInstanceOf(FileSystemException.class)
                .hasMessageContaining("another account can change it");

        ForeignAccess.grantReadWrite(install(copies(), source, "build-b").getParent().getParent());
        assertThatThrownBy(() -> install(copies(), source, "build-b")).isInstanceOf(FileSystemException.class)
                .hasMessageContaining("another account can change it");
    }

    // TODO-CASE A linked build folder is refused, and pruning unlinks a directory link without touching what is behind it.
    @Test
    @DisplayName("links are refused by install and unlinked by prune")
    void linkDefenseInInstallAndPrune() throws IOException {
        Path source = source("jar-bytes");
        install(copies(), source, "build-keep");
        Path outside = Files.createDirectory(home.resolve("outside-target"));
        Path outsideFile = Files.writeString(outside.resolve("precious.txt"), "do-not-delete");
        Path linkedBuild = root().resolve("build-linked");
        LinkFixtures.directoryLink(linkedBuild, outside);

        assertThatThrownBy(() -> install(copies(), source, "build-linked")).isInstanceOf(FileSystemException.class);
        assertThat(copies().pruneOtherBuilds(root(), "build-keep")).isZero();
        assertThat(linkedBuild).doesNotExist();
        assertThat(outsideFile).hasContent("do-not-delete");
    }

    // TODO-CASE Install and prune do not go through a state folder that is a link; a base that is a link is used.
    @Test
    @DisplayName("a linked state folder is not used, a linked base is")
    void aLinkedStateFolderIsNotUsed() throws IOException {
        Path source = source("jar-bytes");
        Path realHome = Files.createDirectory(home.resolve("real-home"));
        Path linkedHome = home.resolve("linked-home");
        LinkFixtures.directoryLink(linkedHome, realHome);
        ProgramCopy throughLink = new ProgramCopy(linkedHome, new FileProtection.Unprotected());
        assertThat(throughLink.install(source, linkedHome.resolve(".state").resolve("runtime").resolve("build-a"), NAME)).hasContent("jar-bytes");

        Path user = Files.createDirectory(home.resolve("user"));
        LinkFixtures.directoryLink(user.resolve(".state"), realHome.resolve(".state"));
        ProgramCopy linkedState = new ProgramCopy(user, new FileProtection.Unprotected());
        Path runtime = user.resolve(".state").resolve("runtime");
        for (String build : List.of("build-a", "build-b")) {
            assertThatThrownBy(() -> linkedState.install(source, runtime.resolve(build), NAME)).isInstanceOf(PathGuards.LinkException.class);
        }
        assertThat(linkedState.pruneOtherBuilds(runtime, "build-b")).isZero();
        assertThat(names(realHome.resolve(".state").resolve("runtime"))).containsExactly("build-a");
    }

    // TODO-CASE Prune removes the other builds and counts the ones it cannot remove.
    @Test
    @DisplayName("prune counts and keeps what cannot be removed")
    void pruneCountsUnremovableBuilds() throws IOException {
        Path source = source("jar-bytes");
        Path kept = install(copies(), source, "build-keep");
        Path removable = install(copies(), source, "build-removable");
        Path blocked = install(copies(), source, "build-blocked");
        Path nested = Files.createDirectories(blocked.getParent().resolve("nested-in-use"));
        Files.writeString(nested.resolve("marker"), "busy");

        assertThat(copies().pruneOtherBuilds(root(), "build-keep")).isEqualTo(1);

        assertThat(kept).isRegularFile();
        assertThat(removable.getParent()).doesNotExist();
        assertThat(nested.resolve("marker")).isRegularFile();
    }

    // TODO-CASE A copy that an ended program still holds for a moment is removed after a pause.
    @Test
    @DisplayName("prune waits for a holder that lets go")
    void pruneWaitsForAHolderThatLetsGo() throws IOException {
        Path copy = install(copies(), source("jar-bytes"), "build-old");
        FaultFileSystem held = new FaultFileSystem(FileSystems.getDefault()).failing(Operation.DELETE, FaultFileSystem.nth(1, copy::equals));
        FakeTicker ticker = new FakeTicker();

        assertThat(new ProgramCopy(held.wrap(home), new FileProtection.Unprotected(), ticker).pruneOtherBuilds(held.wrap(root()), "keep")).isZero();

        assertThat(copy.getParent()).doesNotExist();
        assertThat(ticker.nanoTime()).isPositive();
    }

    // TODO-CASE An interrupt during the pauses of a removal keeps the copy and the interrupt.
    @Test
    @DisplayName("an interrupted removal keeps the interrupt")
    void anInterruptedRemoval() throws IOException {
        Path copy = install(copies(), source("jar-bytes"), "build-old");
        FaultFileSystem held = new FaultFileSystem(FileSystems.getDefault()).failing(Operation.DELETE, _ -> true);
        Ticker interrupted = new Ticker() {
            @Override
            public long nanoTime() {
                return 0;
            }

            @Override
            public void sleep(long millis) throws InterruptedException {
                throw new InterruptedException();
            }

            @Override
            public Closeable awaitLock(Path file, long millis) throws IOException {
                throw new IOException("no lock is taken here");
            }
        };

        try {
            assertThat(new ProgramCopy(held.wrap(home), new FileProtection.Unprotected(), interrupted).pruneOtherBuilds(held.wrap(root()), "keep"))
                    .isEqualTo(1);
            assertThat(copy).exists();
        } finally {
            // the flag is the test's own to clear
            assertThat(Thread.interrupted()).isTrue();
        }
    }

    // TODO-CASE Prune returns zero for a missing, empty, non-directory or linked root, removes stray entries and unlinks link entries.
    @Test
    @DisplayName("prune handles unusual roots and entries")
    void pruneHandlesUnusualRootsAndEntries() throws IOException {
        ProgramCopy copies = copies();
        assertThat(copies.pruneOtherBuilds(root(), "keep")).isZero();

        Files.createDirectories(root().getParent());
        Files.writeString(root(), "not-a-directory");
        assertThat(copies.pruneOtherBuilds(root(), "keep")).isZero();
        Files.delete(root());
        Files.createDirectory(root());
        assertThat(copies.pruneOtherBuilds(root(), "keep")).isZero();

        Path stray = Files.writeString(root().resolve("stray.txt"), "junk");
        assertThat(copies.pruneOtherBuilds(root(), "keep")).isZero();
        assertThat(stray).doesNotExist();

        Path keepMe = Files.writeString(root().resolve("keep-me.txt"), "safe");
        FaultFileSystem linkedRoot = new FaultFileSystem(FileSystems.getDefault()).links(root()::equals);
        assertThat(faulty(linkedRoot).pruneOtherBuilds(linkedRoot.wrap(root()), "keep")).isZero();
        FaultFileSystem otherRoot = new FaultFileSystem(FileSystems.getDefault()).others(root()::equals);
        assertThat(faulty(otherRoot).pruneOtherBuilds(otherRoot.wrap(root()), "keep")).isZero();
        assertThat(keepMe).exists();

        FaultFileSystem noDelete = new FaultFileSystem(FileSystems.getDefault()).failing(Operation.DELETE, _ -> true);
        ProgramCopy undeletable = new ProgramCopy(noDelete.wrap(home), new FileProtection.Unprotected(), new FakeTicker());
        assertThat(undeletable.pruneOtherBuilds(noDelete.wrap(root()), "keep")).isEqualTo(1);
        assertThat(keepMe).exists();

        FaultFileSystem vanished = new FaultFileSystem(FileSystems.getDefault()).vanished(keepMe::equals);
        assertThat(faulty(vanished).pruneOtherBuilds(vanished.wrap(root()), "keep")).isZero();

        FaultFileSystem linkedEntry = new FaultFileSystem(FileSystems.getDefault()).links(keepMe::equals);
        assertThat(faulty(linkedEntry).pruneOtherBuilds(linkedEntry.wrap(root()), "keep")).isZero();
        assertThat(keepMe).doesNotExist();
    }

    private ProgramCopy faulty(FaultFileSystem files) {
        return new ProgramCopy(files.wrap(home), new FileProtection.Unprotected());
    }

    // TODO-CASE Install refuses a linked root or copy and a directory at the copy.
    @Test
    @DisplayName("install refuses links and a directory at the copy")
    void installRefusesLinksAndADirectory() throws IOException {
        Path source = source("jar-bytes");
        Path copy = install(copies(), source, "build-a");

        for (Path linked : List.of(root(), copy)) {
            FaultFileSystem files = new FaultFileSystem(FileSystems.getDefault()).links(linked::equals);
            assertThatThrownBy(() -> faulty(files).install(files.wrap(source), files.wrap(root().resolve("build-a")), NAME))
                    .isInstanceOf(FileSystemException.class);
        }
        Files.delete(copy);
        Files.createDirectory(copy);
        assertThatThrownBy(() -> install(copies(), source, "build-a")).isInstanceOf(IOException.class);
        assertThat(copy).isDirectory();
    }

    // TODO-CASE A copy that another client makes right before it gets its name is kept, and no draft stays.
    @Test
    @DisplayName("the copy of another client is kept")
    void aCopyOfAnotherClientIsKept() throws IOException {
        Path source = source("mine");
        Path folder = root().resolve("build-raced");
        Path copy = folder.resolve(NAME);
        FaultFileSystem racing = new FaultFileSystem(FileSystems.getDefault()).failing(Operation.MOVE, _ -> {
            try {
                Files.setLastModifiedTime(Files.writeString(copy, "mine"), OF_THE_OTHER_CLIENT);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            return false;
        });

        Path installed = faulty(racing).install(racing.wrap(source), racing.wrap(folder), NAME);

        assertThat(FaultFileSystem.real(installed)).isEqualTo(copy);
        assertThat(Files.getLastModifiedTime(copy)).as("the copy of the other client").isEqualTo(OF_THE_OTHER_CLIENT);
        assertThat(names(folder)).as("the draft is gone").noneMatch(name -> name.endsWith(".tmp")).contains(NAME);
    }

    // TODO-CASE A failed copy is told with its own reason, and a draft that cannot be deleted is suppressed to it.
    @Test
    @DisplayName("the first failure is told, the cleanup failure with it")
    void theReasonOfAFailedCopyIsKept() throws IOException {
        Path source = source("mine");
        FaultFileSystem full = new FaultFileSystem(FileSystems.getDefault()).failing(Operation.MOVE, _ -> true).failing(Operation.DELETE, _ -> true);

        assertThatThrownBy(() -> faulty(full).install(full.wrap(source), full.wrap(root().resolve("build-failed")), NAME))
                .hasMessage("simulated MOVE failure")
                .satisfies(failure -> assertThat(failure.getSuppressed()).extracting(Throwable::getMessage).containsExactly("simulated DELETE failure"));
    }

    // TODO-CASE Replace brings a copy to the bytes of the source, and a first copy is made.
    @Test
    @DisplayName("replace follows the source")
    void replaceFollowsTheSource() throws IOException {
        Path source = source("first");
        Path folder = home.resolve("agent");

        assertThat(copies().replace(source, folder, NAME)).isTrue();
        Files.writeString(source, "second");
        assertThat(copies().replace(source, folder, NAME)).isTrue();

        assertThat(folder.resolve(NAME)).hasContent("second");
        assertThat(names(folder)).containsExactly(NAME);
    }

    // TODO-CASE Replace moves without the atomic step where the file system has no atomic move.
    @Test
    @DisplayName("replace works without an atomic move")
    void replaceWithoutAnAtomicMove() throws IOException {
        Path source = source("first");
        Path folder = home.resolve("agent");
        copies().replace(source, folder, NAME);
        Files.writeString(source, "second");
        FaultFileSystem noAtomicMove = new FaultFileSystem(FileSystems.getDefault()).before(Operation.MOVE, path -> {
            throw new AtomicMoveNotSupportedException(path.toString(), null, "simulated");
        });

        assertThat(faulty(noAtomicMove).replace(noAtomicMove.wrap(source), noAtomicMove.wrap(folder), NAME)).isTrue();

        assertThat(folder.resolve(NAME)).hasContent("second");
        assertThat(names(folder)).containsExactly(NAME);
    }

    // TODO-CASE A move that fails for another reason than the missing atomic move is not tried again without it.
    @Test
    @DisplayName("another failure of the move has no second try")
    void anotherFailureOfTheMoveIsNotTriedAgain() throws IOException {
        Path source = source("first");
        Path folder = home.resolve("agent");
        copies().replace(source, folder, NAME);
        Files.writeString(source, "second");
        FaultFileSystem failingOnce = new FaultFileSystem(FileSystems.getDefault()).before(Operation.MOVE, path -> {
            throw new FileSystemException(path.toString(), null, "simulated");
        });

        assertThat(faulty(failingOnce).replace(failingOnce.wrap(source), failingOnce.wrap(folder), NAME)).isFalse();

        assertThat(folder.resolve(NAME)).hasContent("first");
        assertThat(names(folder)).containsExactly(NAME);
    }

    // TODO-CASE A copy that cannot be replaced stays as it is without a part of a new one, and replace says so.
    @Test
    @DisplayName("a copy in use stays")
    void aCopyThatCannotBeReplacedStays() throws IOException {
        Path source = source("first");
        Path folder = home.resolve("agent");
        copies().replace(source, folder, NAME);
        Files.writeString(source, "second");
        FaultFileSystem inUse = new FaultFileSystem(FileSystems.getDefault()).failing(Operation.MOVE, _ -> true);

        assertThat(faulty(inUse).replace(inUse.wrap(source), inUse.wrap(folder), NAME)).isFalse();

        assertThat(folder.resolve(NAME)).hasContent("first");
        assertThat(names(folder)).containsExactly(NAME);
        try (RandomAccessFile running = new RandomAccessFile(folder.resolve(NAME).toFile(), "r")) {
            assertThat(running.length()).isPositive();
            copies().replace(source, folder, NAME);
            assertThat(Files.readString(folder.resolve(NAME))).isIn("first", "second");
            assertThat(names(folder)).containsExactly(NAME);
        }
    }

    // TODO-CASE A first copy that cannot be put in place fails with its reason and suppresses the failed cleanup.
    @Test
    @DisplayName("a first replace that fails tells why")
    void aFirstReplaceThatFailsTellsWhy() throws IOException {
        Path source = source("first");
        FaultFileSystem full = new FaultFileSystem(FileSystems.getDefault()).failing(Operation.MOVE, _ -> true).failing(Operation.DELETE, _ -> true);

        assertThatThrownBy(() -> faulty(full).replace(full.wrap(source), full.wrap(home.resolve("agent")), NAME)).hasMessage("simulated MOVE failure")
                .satisfies(failure -> assertThat(failure.getSuppressed()).extracting(Throwable::getMessage).containsExactly("simulated DELETE failure"));
    }

    // TODO-CASE The lock of a root of copies keeps a second holder out, and pruning leaves its file.
    @Test
    @DisplayName("the root lock is exclusive and not pruned")
    void theRootLock() throws IOException {
        try (Closeable _ = copies().lock(root(), Duration.ZERO)) {
            assertThatThrownBy(() -> copies().lock(root(), Duration.ZERO).close()).isInstanceOf(FileLocks.Busy.class);
            assertThat(copies().pruneOtherBuilds(root(), "keep")).isZero();
            assertThat(root().resolve(ProgramCopy.LOCK_NAME)).exists();
        }
    }

    // TODO-CASE Two key folders that install and prune in one root under its lock each find their copy there afterwards.
    @Test
    @DisplayName("two key folders pruning at once do not remove each other's copy before it is used")
    void twoKeyFoldersPruneAtOnce() throws Exception {
        Path source = source("program");
        Parallel.values(Parallel.all(List.of(pruningKeyFolder(source, "build-0"), pruningKeyFolder(source, "build-1")), Duration.ofSeconds(60)));
    }

    private Callable<Boolean> pruningKeyFolder(Path source, String build) {
        return () -> {
            try (Closeable _ = copies().lock(root(), Duration.ofSeconds(60))) {
                Path copy = install(copies(), source, build);
                copies().pruneOtherBuilds(root(), build);
                // what a start then runs is still there while the lock is held
                assertThat(copy).hasContent("program");
            }
            return true;
        };
    }
}
