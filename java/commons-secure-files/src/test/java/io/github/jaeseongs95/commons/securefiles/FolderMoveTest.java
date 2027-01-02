// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** The move of a folder of plain files, on one volume and across volumes. */
@VeridgerKind("UNIT")
class FolderMoveTest {

    private static final byte[] FIRST = "first-key-bytes".getBytes(StandardCharsets.UTF_8);
    private static final byte[] SECOND = "second-key-bytes-that-are-longer".getBytes(StandardCharsets.UTF_8);
    private static final String SUFFIX = ".moving";

    @TempDir
    Path tmp;

    private Path former;
    private Path target;

    @BeforeEach
    void setUp() throws IOException {
        former = Files.createDirectory(tmp.resolve("etc")).resolve("keys");
        target = tmp.resolve("keys");
        Files.createDirectory(former);
        Files.write(former.resolve("key-1"), FIRST);
        Files.write(former.resolve("key-2"), SECOND);
    }

    private static void assertKeys(Path folder) throws IOException {
        assertThat(names(folder)).containsExactly("key-1", "key-2");
        assertThat(Files.readAllBytes(folder.resolve("key-1"))).isEqualTo(FIRST);
        assertThat(Files.readAllBytes(folder.resolve("key-2"))).isEqualTo(SECOND);
    }

    private static List<String> names(Path folder) throws IOException {
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.map(entry -> String.valueOf(entry.getFileName())).sorted().toList();
        }
    }

    /** A new place on another volume: the folder cannot be renamed there, only the finished staging folder beside it. */
    private class OtherVolume implements FolderMove.FileOps {

        @Override
        public void rename(Path from, Path to) throws IOException {
            if (from.equals(former) || from.equals(target) && to.equals(former)) {
                throw new AtomicMoveNotSupportedException(from.toString(), to.toString(), "another volume");
            }
            FolderMove.FileOps.super.rename(from, to);
        }
    }

    // TODO-CASE the folder moves to the new place with every file unchanged, and undo moves it back
    @Test
    void aMoveCanBeTakenBack() throws IOException {
        FolderMove.Moved moved = FolderMove.move(former, target, SUFFIX, FolderMove.FileOps.SYSTEM);

        assertThat(former).doesNotExist();
        assertKeys(target);
        moved.undo();
        assertThat(target).doesNotExist();
        assertKeys(former);
    }

    // TODO-CASE a folder at the new place refuses the move, also an empty one, and neither is changed
    @Test
    void bothFoldersAreRefused() throws IOException {
        Files.createDirectory(target);

        assertThatThrownBy(() -> FolderMove.move(former, target, SUFFIX, FolderMove.FileOps.SYSTEM))
                .isInstanceOf(FolderMove.BothExistException.class).isInstanceOf(FileAlreadyExistsException.class)
                .hasMessageContaining(former.toString()).hasMessageContaining(target.toString());

        assertKeys(former);
        assertThat(target).isEmptyDirectory();
    }

    // TODO-CASE across volumes the files are copied through a staging folder, also over what an interrupted run left there
    @Test
    void acrossVolumesTheFilesAreCopied() throws IOException {
        Path staging = Files.createDirectory(tmp.resolve("keys" + SUFFIX));
        Files.writeString(staging.resolve("key-1"), "a part of a copy");

        FolderMove.Moved moved = FolderMove.move(former, target, SUFFIX, new OtherVolume());

        assertKeys(target);
        assertThat(former).doesNotExist();
        assertThat(staging).doesNotExist();
        moved.undo();
        assertKeys(former);
        assertThat(target).doesNotExist();
    }

    // TODO-CASE across volumes the staging folder is private to its owner from the moment it is made
    @Test
    void theStagingFolderIsOwnerOnly() throws IOException {
        List<Boolean> ownerOnly = new ArrayList<>();

        FolderMove.move(former, target, SUFFIX, new OtherVolume() {
            @Override
            public Path staging(Path above, String prefix) throws IOException {
                Path made = super.staging(above, prefix);
                ownerOnly.add(ForeignAccess.isOwnerOnly(made));
                return made;
            }
        });

        assertThat(ownerOnly).containsExactly(true);
        assertKeys(target);
    }

    // TODO-CASE a copy that fails at the second file leaves the former folder whole and no new or staging folder
    @Test
    void aFailedCopyLeavesTheFormerFolder() throws IOException {
        AtomicInteger copies = new AtomicInteger();
        FolderMove.FileOps failing = new OtherVolume() {
            @Override
            public void copy(Path source, Path to) throws IOException {
                if (copies.incrementAndGet() == 2) {
                    throw new IOException("disk full");
                }
                super.copy(source, to);
            }
        };

        assertThatThrownBy(() -> FolderMove.move(former, target, SUFFIX, failing)).hasMessage("disk full");

        assertKeys(former);
        assertThat(names(tmp)).containsExactly("etc");
    }

    // TODO-CASE a volume without room for the files refuses the move before a staging folder is made
    @Test
    void aMoveThatCannotFitIsRefused() throws IOException {
        FolderMove.FileOps full = new OtherVolume() {
            @Override
            public long usableSpace(Path folder) {
                return FIRST.length + SECOND.length - 1;
            }

            @Override
            public Path staging(Path above, String prefix) {
                throw new AssertionError("no staging folder is made");
            }
        };

        assertThatThrownBy(() -> FolderMove.move(former, target, SUFFIX, full)).isInstanceOf(FileSystemException.class)
                .hasMessageContaining("needs " + (FIRST.length + SECOND.length));

        assertKeys(former);
        assertThat(target).doesNotExist();
    }

    // TODO-CASE when a file cannot be removed after the copy, the former folder is restored and the new one removed
    @Test
    void aFailedRemovalRestoresTheFormerFolder() throws IOException {
        AtomicInteger removals = new AtomicInteger();
        FolderMove.FileOps held = new OtherVolume() {
            @Override
            public void delete(Path path) throws IOException {
                if (removals.incrementAndGet() == 2) {
                    throw new IOException("in use");
                }
                super.delete(path);
            }
        };

        assertThatThrownBy(() -> FolderMove.move(former, target, SUFFIX, held)).hasMessage("in use");

        assertKeys(former);
        assertThat(target).doesNotExist();
    }

    /** The other volume where the second removal fails and nothing is copied back to the former folder. */
    private FolderMove.FileOps failingTheRemovalAndTheRestore() {
        AtomicInteger removals = new AtomicInteger();
        return new OtherVolume() {
            @Override
            public void delete(Path path) throws IOException {
                if (removals.incrementAndGet() == 2) {
                    throw new IOException("in use");
                }
                super.delete(path);
            }

            @Override
            public void copy(Path source, Path to) throws IOException {
                if (to.startsWith(former)) {
                    throw new IOException("disk full");
                }
                super.copy(source, to);
            }
        };
    }

    // TODO-CASE when the former folder can be neither removed nor restored, both places are named and the new one holds every file
    @Test
    void aFailedRestoreNamesTheCompleteCopy() throws IOException {
        FolderMove.FileOps broken = failingTheRemovalAndTheRestore();

        assertThatThrownBy(() -> FolderMove.move(former, target, SUFFIX, broken))
                .isInstanceOfSatisfying(FolderMove.RestoreFailedException.class, refused -> {
                    assertThat(refused.getFile()).isEqualTo(former.toString());
                    assertThat(refused.getOtherFile()).isEqualTo(target.toString());
                    assertThat(refused.getCause()).hasMessage("in use");
                    assertThat(refused.getCause().getSuppressed()).extracting(Throwable::getMessage).containsExactly("disk full");
                });

        assertKeys(target);
    }

    // TODO-CASE across volumes a folder with anything but plain files is refused and stays as it was
    @Test
    void anEntryThatIsNoPlainFileIsRefused() throws IOException {
        Path inner = Files.createDirectory(former.resolve("inner"));

        assertThatThrownBy(() -> FolderMove.move(former, target, SUFFIX, new OtherVolume()))
                .isInstanceOfSatisfying(FolderMove.NotPlainFileException.class, refused -> assertThat(refused.getFile()).isEqualTo(inner.toString()));

        assertThat(names(former)).containsExactly("inner", "key-1", "key-2");
        assertThat(target).doesNotExist();
    }

    // TODO-CASE a link at the new place or above it is refused before anything moves, and so is a blank staging suffix
    @Test
    void aLinkOnTheWayIsRefused() throws IOException {
        Path elsewhere = Files.createDirectory(tmp.resolve("elsewhere"));
        Path linked = tmp.resolve("linked");
        LinkFixtures.directoryLink(linked, elsewhere);

        assertThatThrownBy(() -> FolderMove.move(former, linked.resolve("keys"), SUFFIX, FolderMove.FileOps.SYSTEM))
                .isInstanceOf(FileSystemException.class);
        assertThatThrownBy(() -> FolderMove.move(former, linked, SUFFIX, FolderMove.FileOps.SYSTEM)).isInstanceOf(FileSystemException.class);
        assertThatThrownBy(() -> FolderMove.move(former, target, " ", FolderMove.FileOps.SYSTEM)).isInstanceOf(IllegalArgumentException.class);

        assertKeys(former);
        assertThat(elsewhere).isEmptyDirectory();
    }
}
