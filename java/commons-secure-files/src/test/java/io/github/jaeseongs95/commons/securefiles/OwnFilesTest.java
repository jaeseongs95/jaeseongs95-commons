// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.securefiles;

import static io.github.jaeseongs95.commons.securefiles.UnsafePathException.Reason.DIRECTORY_EXPECTED_NOT_FILE;
import static io.github.jaeseongs95.commons.securefiles.UnsafePathException.Reason.DIRECTORY_MISSING;
import static io.github.jaeseongs95.commons.securefiles.UnsafePathException.Reason.FILE_EXPECTED_NOT_DIRECTORY;
import static io.github.jaeseongs95.commons.securefiles.UnsafePathException.Reason.FILE_EXPECTED_NOT_LINK;
import static io.github.jaeseongs95.commons.securefiles.UnsafePathException.Reason.FILE_MISSING;
import static io.github.jaeseongs95.commons.securefiles.UnsafePathException.Reason.FOLDER_NOT_OWN;
import static io.github.jaeseongs95.commons.securefiles.UnsafePathException.Reason.KEYS_IN_STORAGE;
import static io.github.jaeseongs95.commons.securefiles.UnsafePathException.Reason.LINK_IN_STORAGE;
import static io.github.jaeseongs95.commons.securefiles.UnsafePathException.Reason.NEW_PATH_EXPOSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AccessPolicy;
import io.github.jaeseongs95.commons.files.OwnerOnly;
import io.github.jaeseongs95.commons.files.PathProtection;
import io.github.jaeseongs95.commons.test.FaultFileSystem;
import io.github.jaeseongs95.commons.test.FaultFileSystem.Operation;
import io.github.jaeseongs95.commons.test.ForeignAccess;
import io.github.jaeseongs95.commons.test.LinkFixtures;

/** Stored files and folders are made private, never reached through a link inside a storage, and refused only when they are not of the expected kind. */
@VeridgerKind("UNIT")
class OwnFilesTest {

    @TempDir
    Path work;

    private PathProtection protection() throws IOException {
        return new FileProtection.Restricted(AccessPolicy.ownedBy(Files.getOwner(work), AccessPolicy.OwnerCheck.ONE_OF_OWNERS), OwnerOnly.AdministratorEntries.KEEP_EXISTING);
    }

    private OwnFiles files() throws IOException {
        return new OwnFiles(protection());
    }

    @FunctionalInterface
    private interface Opening {
        FileChannel open(Path file) throws IOException;
    }

    private static void refused(UnsafePathException.Reason reason, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(UnsafePathException.class, failure -> assertThat(failure.reason()).isEqualTo(reason));
    }

    // TODO-CASE A new folder and its missing parents are made, the folder and a file in it owner-only even below an open parent, and the folder is used again.
    @Test
    void whatIsMadeIsPrivate() throws IOException {
        OwnFiles files = files();
        Path parent = Files.createDirectory(work.resolve("open"));
        if (ForeignAccess.supported(parent)) {
            ForeignAccess.grantReadWrite(parent);
        }
        Path folder = parent.resolve("deeper").resolve("storage");

        files.ensureDirectory(folder);
        files.ensureDirectory(folder);
        files.createFile(folder.resolve("made"));
        try (FileChannel channel = files.openReadWrite(folder.resolve("opened"))) {
            assertThat(channel.isOpen()).isTrue();
        }

        for (Path made : List.of(folder, folder.resolve("made"), folder.resolve("opened"))) {
            if (ForeignAccess.supported(made)) {
                assertThat(ForeignAccess.isOpenToOthers(made)).as(made.toString()).isFalse();
            }
        }
        assertThatThrownBy(() -> files.createFile(folder.resolve("made"))).isInstanceOf(FileAlreadyExistsException.class);
        try (FileChannel channel = files.openExistingReadWrite(folder.resolve("made"))) {
            assertThat(channel.size()).isZero();
        }
        assertThatThrownBy(() -> files.openExistingReadWrite(folder.resolve("absent")).close()).isInstanceOf(NoSuchFileException.class);
    }

    // TODO-CASE A file that other accounts may reach is used, and links that the caller set are followed for folders and key files.
    @Test
    void whatExistsIsUsedAsItIs() throws IOException {
        OwnFiles files = files();
        Path folder = Files.createDirectory(work.resolve("storage"));
        Path file = Files.writeString(folder.resolve("stored"), "stored");
        if (ForeignAccess.supported(file)) {
            ForeignAccess.grantRead(folder);
            ForeignAccess.grantRead(file);
        }
        Path linked = work.resolve("linked");
        LinkFixtures.directoryLinkOrSkip(linked, folder);

        try (FileChannel channel = files.openRead(file)) {
            assertThat(channel.size()).isEqualTo(6);
        }
        files.requireDirectory(linked);
        files.ensureDirectory(linked);
        files.requireFile(linked.resolve("stored"));
        try (FileChannel channel = files.openKeyFile(linked.resolve("stored"))) {
            assertThat(channel.size()).isEqualTo(6);
        }
    }

    // TODO-CASE A stored file that is a link is opened by no method and the file behind it is not touched.
    @Test
    void aLinkedFileIsNotOpened() throws IOException {
        OwnFiles files = files();
        Path folder = Files.createDirectory(work.resolve("storage"));
        Path outside = Files.writeString(work.resolve("outside"), "outside");
        Path stored = folder.resolve("stored");
        LinkFixtures.symbolicLinkOrSkip(stored, outside);

        for (Opening opening : List.<Opening>of(files::openExistingReadWrite, files::openReadWrite)) {
            refused(LINK_IN_STORAGE, () -> opening.open(stored).close());
        }
        refused(FILE_EXPECTED_NOT_LINK, () -> files.openRead(stored).close());
        assertThat(outside).hasContent("outside");
    }

    // TODO-CASE A folder of a storage that is a link or a junction is not used, and nothing is made behind it.
    @Test
    void aLinkedFolderIsNotUsed() throws IOException {
        OwnFiles files = files();
        Path outside = Files.createDirectory(work.resolve("outside"));
        Files.writeString(outside.resolve("stored"), "stored");
        Path folder = work.resolve("storage");
        LinkFixtures.directoryLinkOrSkip(folder, outside);

        for (Opening opening : List.<Opening>of(files::openRead, files::openExistingReadWrite, files::openReadWrite)) {
            refused(FOLDER_NOT_OWN, () -> opening.open(folder.resolve("stored")).close());
        }
        refused(FOLDER_NOT_OWN, () -> files.openReadWrite(folder.resolve("fresh")).close());
        refused(FOLDER_NOT_OWN, () -> files.createFile(folder.resolve("fresh")));
        try (Stream<Path> listed = Files.list(outside)) {
            assertThat(listed.map(path -> path.getFileName().toString())).containsExactly("stored");
        }
    }

    // TODO-CASE What is not of the expected kind is told apart from what is missing, and a failure of the disk is neither.
    @Test
    void theKindOfAPathIsRequired() throws IOException {
        OwnFiles files = files();
        Path file = Files.writeString(work.resolve("a-file"), "text");
        Path absent = work.resolve("absent");

        assertThatThrownBy(() -> files.requireDirectory(absent)).isInstanceOfSatisfying(UnsafePathException.class, failure -> {
            assertThat(failure.reason()).isEqualTo(DIRECTORY_MISSING);
            assertThat(failure.getCause()).isInstanceOf(NoSuchFileException.class);
        });
        refused(DIRECTORY_EXPECTED_NOT_FILE, () -> files.requireDirectory(file));
        refused(DIRECTORY_EXPECTED_NOT_FILE, () -> files.ensureDirectory(file));
        refused(FILE_EXPECTED_NOT_DIRECTORY, () -> files.requireFile(work));
        refused(FILE_MISSING, () -> files.requireFile(absent));
        refused(FILE_MISSING, () -> files.openRead(absent).close());
        refused(FILE_MISSING, () -> files.openKeyFile(file.resolve("under-a-file")).close());
        refused(FILE_EXPECTED_NOT_LINK, () -> files.openRead(Files.createDirectory(work.resolve("a-folder"))).close());
        assertThatThrownBy(() -> files.ensureDirectory(file.resolve("impossible"))).isInstanceOf(IOException.class).isNotInstanceOf(UnsafePathException.class);
        Path unreadable = new FaultFileSystem(FileSystems.getDefault()).failing(Operation.READ_ATTRIBUTES, file::equals).wrap(file);
        assertThatThrownBy(() -> files.requireFile(unreadable)).isInstanceOf(IOException.class).isNotInstanceOf(UnsafePathException.class);
    }

    // TODO-CASE A new file or folder that stays open to another account is deleted again and its channel closed; one that was there is opened as it is.
    @Test
    void anExposedNewPathIsNotLeftBehind() throws IOException {
        OwnFiles files = files();
        Path file = work.resolve("exposed.bin");
        Path folder = work.resolve("exposed");
        FaultFileSystem exposing = new FaultFileSystem(FileSystems.getDefault()).exposed(path -> path.equals(file) || path.equals(folder));

        for (ThrowingCallable call : List.<ThrowingCallable>of(() -> files.createFile(exposing.wrap(file)), () -> files.openReadWrite(exposing.wrap(file)).close(),
                () -> files.openReadWrite(exposing.wrap(file)).close(), () -> files.ensureDirectory(exposing.wrap(folder)))) {
            refused(NEW_PATH_EXPOSED, call);
            assertThat(file).doesNotExist();
            assertThat(folder).doesNotExist();
        }
        assertThat(exposing.fileChannels()).hasSize(3).noneMatch(FileChannel::isOpen);

        Files.writeString(file, "stored");
        try (FileChannel channel = files.openReadWrite(exposing.wrap(file))) {
            assertThat(channel.size()).isEqualTo(6);
        }
    }

    // TODO-CASE A folder that another request made between the check and the creation is used, and a file in its place is refused.
    @Test
    void aFolderMadeMeanwhileIsUsed() throws IOException {
        Path folder = work.resolve("raced");
        Path taken = work.resolve("taken");
        AtomicBoolean asFile = new AtomicBoolean();
        OwnFiles files = new OwnFiles(new ProbeProtection(protection()) {
            @Override
            public FileAttribute<?>[] creation(Path path, boolean directory) throws IOException {
                FileAttribute<?>[] attributes = super.creation(path, directory);
                if (asFile.get()) {
                    Files.createFile(path);
                } else {
                    Files.createDirectory(path, attributes);
                }
                return attributes;
            }
        });

        files.ensureDirectory(folder);
        assertThat(folder).isDirectory();
        asFile.set(true);
        refused(DIRECTORY_EXPECTED_NOT_FILE, () -> files.ensureDirectory(taken));
    }

    // TODO-CASE A channel whose check fails is closed whatever stopped the check, and a failure to close it is kept as suppressed.
    @Test
    void aChannelThatFailsItsCheckIsClosed() throws IOException {
        Path real = Files.writeString(Files.createDirectory(work.resolve("storage")).resolve("stored"), "stored");
        OwnFiles files = files();
        for (int which = 0; which < 3; which++) {
            FaultFileSystem unreadable = new FaultFileSystem(FileSystems.getDefault()).failingCloses();
            unreadable.failing(Operation.READ_ATTRIBUTES, path -> path.equals(real) && !unreadable.fileChannels().isEmpty());
            Path wrapped = unreadable.wrap(real);
            Opening opening = List.<Opening>of(files::openRead, files::openExistingReadWrite, files::openReadWrite).get(which);

            assertThatThrownBy(() -> opening.open(wrapped).close()).hasMessage("simulated READ_ATTRIBUTES failure")
                    .satisfies(failure -> assertThat(failure.getSuppressed()).extracting(Throwable::getMessage).containsExactly("simulated CLOSE failure"));
            assertThat(unreadable.fileChannels()).hasSize(1).noneMatch(FileChannel::isOpen);

            LinkageError broken = new LinkageError("broken");
            FaultFileSystem errors = new FaultFileSystem(FileSystems.getDefault()).failingCloses();
            errors.failing(Operation.READ_ATTRIBUTES, path -> {
                if (path.equals(real) && !errors.fileChannels().isEmpty()) {
                    throw broken;
                }
                return false;
            });
            assertThatThrownBy(() -> opening.open(errors.wrap(real)).close()).isSameAs(broken)
                    .satisfies(failure -> assertThat(failure.getSuppressed()).extracting(Throwable::getMessage).containsExactly("simulated CLOSE failure"));
            assertThat(errors.fileChannels()).hasSize(1).noneMatch(FileChannel::isOpen);
        }
    }

    // TODO-CASE A refused open is a link in the storage for every kind of reparse point and stays the failure it is when the file cannot be looked at.
    @Test
    void aRefusedOpenIsClassified() throws IOException {
        Path real = Files.writeString(Files.createDirectory(work.resolve("storage")).resolve("stored"), "stored");
        OwnFiles files = files();
        Path reparse = new FaultFileSystem(FileSystems.getDefault()).failing(Operation.WRITE, real::equals).others(real::equals).wrap(real);
        refused(LINK_IN_STORAGE, () -> files.openExistingReadWrite(reparse).close());

        Path unreadable = new FaultFileSystem(FileSystems.getDefault()).failing(Operation.WRITE, real::equals).failing(Operation.READ_ATTRIBUTES, real::equals).wrap(real);
        assertThatThrownBy(() -> files.openExistingReadWrite(unreadable).close()).isInstanceOf(IOException.class).hasMessage("simulated WRITE failure")
                .satisfies(failure -> assertThat(failure.getSuppressed()).extracting(Throwable::getMessage).containsExactly("simulated READ_ATTRIBUTES failure"));
    }

    // TODO-CASE A new key file is private, never replaces a file, and is written through a linked key folder; keys may not lead into the storage.
    @Test
    void aKeyFileIsNewAndOutsideTheStorage() throws IOException {
        OwnFiles files = files();
        Path keys = Files.createDirectory(work.resolve("keys"));
        Path linked = work.resolve("linked-keys");
        LinkFixtures.directoryLinkOrSkip(linked, keys);
        byte[] key = "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.US_ASCII);

        files.writeNewKeyFile(linked.resolve("one"), key);
        assertThatThrownBy(() -> files.writeNewKeyFile(keys.resolve("one"), new byte[1])).isInstanceOf(FileAlreadyExistsException.class);

        assertThat(keys.resolve("one")).hasBinaryContent(key);
        if (ForeignAccess.supported(keys.resolve("one"))) {
            assertThat(ForeignAccess.isOpenToOthers(keys.resolve("one"))).isFalse();
        }
        try (FileChannel channel = files.openKeyFile(keys.resolve("one"))) {
            ByteBuffer read = ByteBuffer.allocate(key.length);
            channel.read(read);
            assertThat(read.array()).isEqualTo(key);
        }
        try (Stream<Path> listed = Files.list(keys)) {
            assertThat(listed.map(path -> path.getFileName().toString())).containsExactly("one");
        }
        Path storage = Files.createDirectory(work.resolve("storage"));
        files.requireOutside(keys, storage);
        refused(KEYS_IN_STORAGE, () -> files.requireOutside(storage.resolve("keys"), storage));
        refused(KEYS_IN_STORAGE, () -> files.requireOutside(storage, storage));
    }
}
