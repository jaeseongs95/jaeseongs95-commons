// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.install;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.securefiles.NewFile;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory.NewFileMode;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** The managed files of a program, and the backup of a file that somebody else wrote. */
@VeridgerKind("UNIT")
class ManagedFilesTest {

    private static final String SUFFIX = ".backup";
    private static final String MARK = "written by the test program";
    private static final String OURS = "# " + MARK + "\n[Unit]\n";
    private static final String FOREIGN = "[Unit]\nDescription=hand-written\n";
    private static final NewFile NEW_FILE = NewFile.of(NewFileMode.WORLD_READABLE).over(AtomicFiles.Existing.ANY_FILE);

    private final ManagedFiles files = new ManagedFiles(text -> text.contains(MARK), SUFFIX, 1024);
    private final List<ManagedFiles.Backup> how = new ArrayList<>();
    private final BiConsumer<Path, ManagedFiles.Backup> backups = (backup, made) -> how.add(made);

    @TempDir
    Path tmp;

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private void write(Path target, String text) throws IOException {
        files.write(target, bytes(text), NEW_FILE, ManagedFiles.Links.FOLLOW_ONCE, backups);
    }

    private static List<String> names(Path folder) throws IOException {
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.map(entry -> String.valueOf(entry.getFileName())).sorted().toList();
        }
    }

    // TODO-CASE a new file is written with its folders, and a file of the program is replaced without a backup
    @Test
    void ownFilesNeedNoBackup() throws IOException {
        Path unit = tmp.resolve("etc/system/x.service");

        write(unit, OURS);
        write(unit, OURS + "changed\n");

        assertThat(unit).hasContent(OURS + "changed\n");
        assertThat(names(tmp.resolve("etc/system"))).containsExactly("x.service");
        assertThat(how).isEmpty();
    }

    // TODO-CASE a foreign file is kept whole as its backup when it is replaced, and the same bytes found again keep that backup
    @Test
    void aForeignFileIsKeptAsTheBackup() throws IOException {
        Path unit = Files.writeString(tmp.resolve("x.service"), FOREIGN);

        write(unit, OURS);
        Files.writeString(unit, FOREIGN);
        write(unit, OURS);

        assertThat(how).containsExactly(ManagedFiles.Backup.MADE, ManagedFiles.Backup.KEPT);
        assertThat(tmp.resolve("x.service" + SUFFIX)).hasContent(FOREIGN);
        assertThat(unit).hasContent(OURS);
    }

    // TODO-CASE a write that fails after the backup leaves the previous bytes at the target and in the backup
    @Test
    void aFailedWriteKeepsTheTargetAndTheBackup() throws IOException {
        Path unit = Files.writeString(tmp.resolve("x.service"), FOREIGN);
        NewFile failing = NEW_FILE.protectedBy((SettledProtection) () -> {
            throw new IOException("disk full");
        });

        assertThatThrownBy(() -> files.write(unit, bytes(OURS), failing, ManagedFiles.Links.FOLLOW_ONCE, backups)).hasMessage("disk full");

        assertThat(unit).hasContent(FOREIGN);
        assertThat(tmp.resolve("x.service" + SUFFIX)).hasContent(FOREIGN);
        assertThat(names(tmp)).containsExactly("x.service", "x.service" + SUFFIX);
    }

    // TODO-CASE the target is there while the caller is told of the backup, so a run that stops then loses no file
    @Test
    void theTargetStaysUntilItIsReplaced() throws IOException {
        Path unit = Files.writeString(tmp.resolve("x.service"), FOREIGN);

        assertThatThrownBy(() -> files.write(unit, bytes(OURS), NEW_FILE, ManagedFiles.Links.FOLLOW_ONCE, (backup, made) -> {
            throw new UncheckedIOException(new IOException("stopped"));
        })).isInstanceOf(UncheckedIOException.class);

        assertThat(unit).hasContent(FOREIGN);
        assertThat(tmp.resolve("x.service" + SUFFIX)).hasContent(FOREIGN);
    }

    // TODO-CASE a foreign file and a backup with other bytes are refused, both named, and neither is changed
    @Test
    void anOtherBackupIsRefused() throws IOException {
        Path unit = Files.writeString(tmp.resolve("x.service"), FOREIGN + "# changed since\n");
        Path backup = Files.writeString(tmp.resolve("x.service" + SUFFIX), FOREIGN);

        assertThatThrownBy(() -> write(unit, OURS)).isInstanceOfSatisfying(ManagedFiles.BackupDiffersException.class, refused -> {
            assertThat(refused.getFile()).isEqualTo(unit.toString());
            assertThat(refused.getOtherFile()).isEqualTo(backup.toString());
        });

        assertThat(unit).hasContent(FOREIGN + "# changed since\n");
        assertThat(backup).hasContent(FOREIGN);
        assertThat(how).isEmpty();
    }

    // TODO-CASE a file larger than any the program writes is foreign, whatever it says
    @Test
    void aLargeFileIsForeign() throws IOException {
        String large = "x".repeat(2048) + OURS;
        Path unit = Files.writeString(tmp.resolve("x.service"), large);

        write(unit, OURS);
        Files.writeString(unit, large);
        write(unit, OURS);

        assertThat(how).containsExactly(ManagedFiles.Backup.MADE, ManagedFiles.Backup.KEPT);
        assertThat(tmp.resolve("x.service" + SUFFIX)).hasContent(large);
    }

    // TODO-CASE a link to the folder of the target is followed once or refused, as the caller says
    @Test
    void aLinkedFolderIsFollowedOnlyWhenAsked() throws IOException {
        Path real = Files.createDirectory(tmp.resolve("real"));
        Path linked = tmp.resolve("linked");
        LinkFixtures.directoryLink(linked, real);
        Path source = Files.writeString(real.resolve("app.jar"), "jar");

        assertThatThrownBy(() -> files.write(linked.resolve("x.service"), bytes(OURS), NEW_FILE, ManagedFiles.Links.REFUSE, backups))
                .isInstanceOf(FileSystemException.class);
        assertThatThrownBy(() -> files.copy(linked.resolve("app.jar"), tmp.resolve("copy.jar"), NEW_FILE, ManagedFiles.Links.REFUSE))
                .isInstanceOf(FileSystemException.class);
        assertThat(names(real)).containsExactly("app.jar");
        assertThat(tmp.resolve("copy.jar")).doesNotExist();

        write(linked.resolve("x.service"), OURS);
        files.copy(linked.resolve("app.jar"), tmp.resolve("copy.jar"), NEW_FILE, ManagedFiles.Links.FOLLOW_ONCE);

        assertThat(real.resolve("x.service")).hasContent(OURS);
        assertThat(tmp.resolve("copy.jar")).hasContent("jar");
        assertThat(source).hasContent("jar");
    }

    // TODO-CASE a copy that the volume has no room for is refused and the target stays as it was
    @Test
    void aCopyThatCannotFitIsRefused() throws IOException {
        Path source = Files.writeString(tmp.resolve("new.jar"), "new-bytes");
        Path target = Files.writeString(tmp.resolve("app.jar"), "old");

        assertThatThrownBy(() -> files.copy(source, target, NEW_FILE, ManagedFiles.Links.REFUSE, folder -> 8))
                .isInstanceOf(FileSystemException.class).hasMessageContaining("needs 9");

        assertThat(target).hasContent("old");
        assertThat(names(tmp)).containsExactly("app.jar", "new.jar");
    }
}
