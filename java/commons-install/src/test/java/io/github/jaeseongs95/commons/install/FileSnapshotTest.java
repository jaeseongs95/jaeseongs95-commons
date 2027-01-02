// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory.NewFileMode;

/** The files as they were before a run, put back when it fails. */
@VeridgerKind("UNIT")
class FileSnapshotTest {

    private static final String PREFIX = "install-backup-";
    private static final FileSnapshot.Copier COPY = (source, target, file) -> Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);

    @TempDir
    Path tmp;

    private List<Path> backups() throws IOException {
        try (Stream<Path> entries = Files.list(tmp)) {
            return entries.filter(entry -> String.valueOf(entry.getFileName()).startsWith(PREFIX)).toList();
        }
    }

    // TODO-CASE a restore puts the saved files back, removes those that were not there, and close removes the copies
    @Test
    void aRestorePutsEverythingBack() throws IOException {
        Path kept = Files.writeString(tmp.resolve("kept"), "before");
        Path made = tmp.resolve("made");

        try (FileSnapshot snapshot = FileSnapshot.capture(List.of(kept, made), tmp, PREFIX, COPY)) {
            assertThat(backups()).hasSize(1);
            Files.writeString(kept, "after");
            Files.writeString(made, "new");

            assertThat(snapshot.restore()).isEmpty();
            assertThat(snapshot.keptAt()).isEmpty();
        }

        assertThat(kept).hasContent("before");
        assertThat(made).doesNotExist();
        assertThat(backups()).isEmpty();
    }

    // TODO-CASE a failure of one file, also an unchecked one, leaves the others restored and keeps the copies with their place told
    @Test
    void anIncompleteRestoreKeepsTheCopies() throws IOException {
        Path first = Files.writeString(tmp.resolve("first"), "first-before");
        Path second = Files.writeString(tmp.resolve("second"), "second-before");
        FileSnapshot.Copier failing = (source, target, file) -> {
            if (target.equals(second) && Files.readString(target).equals("second-after")) {
                throw new IllegalStateException("held");
            }
            COPY.copy(source, target, file);
        };
        Path kept;

        try (FileSnapshot snapshot = FileSnapshot.capture(List.of(first, second), tmp, PREFIX, failing)) {
            Files.writeString(first, "first-after");
            Files.writeString(second, "second-after");

            assertThat(snapshot.restore()).singleElement().satisfies(failure -> {
                assertThat(failure.file()).isEqualTo(second);
                assertThat(failure.cause()).hasMessage("held");
            });
            kept = snapshot.keptAt().orElseThrow();
        }

        assertThat(first).hasContent("first-before");
        assertThat(backups()).containsExactly(kept);
        try (Stream<Path> copies = Files.list(kept)) {
            assertThat(copies).hasSize(2);
        }
    }

    // TODO-CASE a capture that fails in any way leaves no folder of copies
    @Test
    void aFailedCaptureLeavesNoFolder() throws IOException {
        Path first = Files.writeString(tmp.resolve("first"), "first");
        Path second = Files.writeString(tmp.resolve("second"), "second");
        FileSnapshot.Copier failing = (source, target, file) -> {
            if (source.equals(second)) {
                throw new IllegalStateException("broken");
            }
            COPY.copy(source, target, file);
        };

        assertThatThrownBy(() -> FileSnapshot.capture(List.of(first, second), tmp, PREFIX, failing).close()).hasMessage("broken");
        assertThatThrownBy(() -> FileSnapshot.capture(List.of(first, second), tmp, PREFIX, COPY, folder -> 10).close())
                .isInstanceOf(FileSystemException.class).hasMessageContaining("needs 11");
        assertThatThrownBy(() -> FileSnapshot.capture(List.of(Files.createDirectory(tmp.resolve("folder"))), tmp, PREFIX, COPY).close())
                .isInstanceOf(FileSystemException.class);

        assertThat(backups()).isEmpty();
    }

    // TODO-CASE no folder of copies is made when no tracked file is there
    @Test
    void nothingToCopyMakesNoFolder() throws IOException {
        try (FileSnapshot snapshot = FileSnapshot.capture(List.of(tmp.resolve("missing")), tmp, PREFIX, COPY)) {
            assertThat(backups()).isEmpty();
            assertThat(snapshot.restore()).isEmpty();
        }
    }

    // TODO-CASE a pinned snapshot puts back only the saved bytes, removes what was not there and keeps the backup folder
    @Test
    void aPinnedSnapshotPutsBackTheSavedBytes() throws IOException {
        Path lib = Files.createDirectory(tmp.resolve("lib"));
        Files.writeString(lib.resolve("app.jar"), "app-before");
        Files.writeString(lib.resolve("cli.jar"), "cli-before");
        Path backup = Files.createDirectory(lib.resolve("backup"));
        List<FileSnapshot.Item> items = List.of(new FileSnapshot.Item("app.jar", true, NewFileMode.WORLD_READABLE),
                new FileSnapshot.Item("cli.jar", true, NewFileMode.WORLD_READABLE),
                new FileSnapshot.Item("tool.jar", false, NewFileMode.WORLD_READABLE));

        try (PinnedDirectory folder = PinnedDirectory.open(lib)) {
            FileSnapshot.Pinned snapshot = FileSnapshot.capture(folder, backup, items);
            Files.writeString(lib.resolve("app.jar"), "app-after");
            Files.writeString(lib.resolve("cli.jar"), "cli-after");
            Files.writeString(lib.resolve("tool.jar"), "tool-new");
            Files.writeString(backup.resolve("app.jar"), "tampered!!");

            assertThat(snapshot.restore(folder)).singleElement()
                    .satisfies(failure -> assertThat(failure.file()).isEqualTo(folder.path().resolve("app.jar")));
        }

        assertThat(lib.resolve("app.jar")).hasContent("app-after");
        assertThat(lib.resolve("cli.jar")).hasContent("cli-before");
        assertThat(lib.resolve("tool.jar")).doesNotExist();
        assertThat(backup.resolve("cli.jar")).hasContent("cli-before");
    }

    // TODO-CASE a pinned snapshot is refused for a missing required file, a folder elsewhere and a volume without room
    @Test
    void aPinnedSnapshotRefusesWhatItCannotSave() throws IOException {
        Path lib = Files.createDirectory(tmp.resolve("lib"));
        Files.writeString(lib.resolve("app.jar"), "app");
        Path backup = Files.createDirectory(lib.resolve("backup"));
        List<FileSnapshot.Item> app = List.of(new FileSnapshot.Item("app.jar", true, NewFileMode.WORLD_READABLE));
        List<FileSnapshot.Item> missing = List.of(new FileSnapshot.Item("cli.jar", true, NewFileMode.WORLD_READABLE));

        try (PinnedDirectory folder = PinnedDirectory.open(lib)) {
            assertThatThrownBy(() -> FileSnapshot.capture(folder, backup, missing)).isInstanceOf(NoSuchFileException.class);
            assertThatThrownBy(() -> FileSnapshot.capture(folder, tmp.resolve("backup"), app)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> FileSnapshot.capture(folder, backup, app, asked -> 2)).isInstanceOf(FileSystemException.class)
                    .hasMessageContaining("needs 3");
        }
        assertThat(backup).isEmptyDirectory();
    }
}
