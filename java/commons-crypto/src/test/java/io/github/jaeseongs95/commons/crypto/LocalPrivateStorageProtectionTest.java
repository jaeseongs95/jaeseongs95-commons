// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static io.github.jaeseongs95.commons.crypto.LocalPrivateStorage.ReadCheck.NONE;
import static io.github.jaeseongs95.commons.crypto.LocalPrivateStorage.ReadCheck.REFUSE;
import static io.github.jaeseongs95.commons.crypto.TestStorages.MAX_BYTES;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;

import io.github.jaeseongs95.commons.files.AtomicFiles.Existing;
import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.PathProtection;
import org.veridger.adapter.junit5.VeridgerKind;

/** What the storage looks at, writes and creates, on a file system with permission bits that every machine has (in memory). */
@VeridgerKind("SEC")
class LocalPrivateStorageProtectionTest {
    private static final byte[] SECRET = "line-one\r\n secret \n".getBytes(StandardCharsets.UTF_8);

    private FileSystem fs;
    private Path work;
    private PathProtection ownerOnly;

    @BeforeEach
    void fileSystem() throws IOException {
        fs = Jimfs.newFileSystem(Configuration.unix().toBuilder().setAttributeViews("basic", "owner", "posix").build());
        work = Files.createDirectory(fs.getPath("/secrets"), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        ownerOnly = TestStorages.ownerOnly(work.resolve("probe"));
    }

    @AfterEach
    void close() throws IOException {
        fs.close();
    }

    private LocalPrivateStorage storage(LocalPrivateStorage.ReadCheck check, int maxBytes) {
        return new LocalPrivateStorage(ownerOnly, check, maxBytes);
    }

    private static String mode(Path path) throws IOException {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(path));
    }

    private static SecretStorageFailure failure(Executable call) {
        return assertThrows(SecretStorageException.class, call).failure();
    }

    private static List<String> names(Path folder) throws IOException {
        try (Stream<Path> entries = Files.list(folder)) {
            return entries.map(entry -> String.valueOf(entry.getFileName())).sorted().toList();
        }
    }

    // TODO-CASE A secret is written and read byte for byte, private, with no draft left.
    @Test
    void aSecretIsWrittenAndReadByteForByte() throws IOException {
        LocalPrivateStorage storage = storage(REFUSE, MAX_BYTES);
        Path file = work.resolve("key");

        storage.writeSecret(file, SECRET, Existing.NOTHING);

        assertArrayEquals(SECRET, storage.readSecret(file).revealBytes());
        assertEquals("rw-------", mode(file));
        assertEquals(List.of("key"), names(work));
    }

    // TODO-CASE A file that others may read is refused with what is open, unchanged, until the caller asks for the repair.
    @Test
    void anExposedSecretIsRefusedAndRepairedOnlyWhenAsked() throws IOException {
        LocalPrivateStorage storage = storage(REFUSE, MAX_BYTES);
        Path file = work.resolve("key");
        storage.writeSecret(file, SECRET, Existing.NOTHING);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));

        SecretStorageException refused = assertThrows(SecretStorageException.class, () -> storage.readSecret(file));

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EXPOSED, refused.failure());
        assertInstanceOf(Exposure.Mode.class, refused.exposures().getFirst());
        assertEquals("rw-r-----", mode(file), "reading changes nothing");
        assertEquals(refused.exposures(), storage.repair(file).removed());
        assertEquals("rw-------", mode(file));
        assertArrayEquals(SECRET, storage.readSecret(file).revealBytes());
    }

    // TODO-CASE A required folder that others may use is refused and left as it is, and nothing is written into it.
    @Test
    void anExposedFolderIsRefusedAndNothingIsWrittenIntoIt() throws IOException {
        LocalPrivateStorage storage = storage(REFUSE, MAX_BYTES);
        Files.setPosixFilePermissions(work, PosixFilePermissions.fromString("rwxrwxrwx"));

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EXPOSED, failure(() -> storage.requireSafeFolder(work)));
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EXPOSED, failure(() -> storage.writeSecret(work.resolve("key"), SECRET, Existing.NOTHING)));
        assertEquals("rwxrwxrwx", mode(work));
        assertEquals(List.of(), names(work));
    }

    // TODO-CASE Where reading refuses, a link as the file or above it is refused.
    @Test
    void aLinkIsRefusedAsTheFileAndAboveIt() throws IOException {
        LocalPrivateStorage storage = storage(REFUSE, MAX_BYTES);
        Path file = work.resolve("key");
        storage.writeSecret(file, SECRET, Existing.NOTHING);
        Path link = Files.createSymbolicLink(work.resolve("link"), file);
        Path folderLink = Files.createSymbolicLink(fs.getPath("/folder-link"), work);

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, failure(() -> storage.readSecret(link)));
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, failure(() -> storage.readSecret(folderLink.resolve("key"))));
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, failure(() -> storage.requireSafeFolder(folderLink)));
        assertArrayEquals(SECRET, storage(NONE, MAX_BYTES).readSecret(folderLink.resolve("link")).revealBytes(), "the trusting level follows them");
    }

    // TODO-CASE A repair through a link is refused as not plain and leaves the access of what the link names.
    @Test
    void aRepairThroughALinkIsRefused() throws IOException {
        Path file = work.resolve("key");
        storage(NONE, MAX_BYTES).writeSecret(file, SECRET, Existing.NOTHING);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
        Path link = Files.createSymbolicLink(work.resolve("link"), file);

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, failure(() -> storage(REFUSE, MAX_BYTES).repair(link)));
        assertEquals("rw-r-----", mode(file));
    }

    // TODO-CASE A file swapped for a link between the check and the open is not read through.
    @Test
    void aLinkPutInTheFilesPlaceAfterTheCheckIsNotReadThrough() throws IOException {
        Path file = work.resolve("key");
        Path other = work.resolve("other");
        storage(NONE, MAX_BYTES).writeSecret(file, SECRET, Existing.NOTHING);
        storage(NONE, MAX_BYTES).writeSecret(other, SECRET, Existing.NOTHING);
        PathProtection swapping = new Delegating(ownerOnly) {
            @Override
            public List<Exposure> inspect(Path path) throws IOException {
                List<Exposure> found = super.inspect(path);
                Files.delete(path);
                Files.createSymbolicLink(path, other);
                return found;
            }
        };

        LocalPrivateStorage storage = new LocalPrivateStorage(swapping, REFUSE, MAX_BYTES);

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, failure(() -> storage.readSecret(file)));
    }

    // TODO-CASE A secret of the limit is taken and one byte more is refused, read or written, at both levels.
    @ParameterizedTest
    @EnumSource(LocalPrivateStorage.ReadCheck.class)
    void oneByteOverTheLimitIsRefused(LocalPrivateStorage.ReadCheck check) throws IOException {
        LocalPrivateStorage storage = storage(check, 4);
        Path file = work.resolve("key");
        storage.writeSecret(file, new byte[4], Existing.NOTHING);
        assertEquals(4, storage.readSecret(file).length());

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_TOO_LARGE, failure(() -> storage.writeSecret(file, new byte[5], Existing.PLAIN_FILE)));
        assertEquals(4, Files.size(file));
        Files.write(file, new byte[5]);
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_TOO_LARGE, failure(() -> storage.readSecret(file)));
        assertThrows(IllegalArgumentException.class, () -> storage.writeSecret(file, new byte[0], Existing.PLAIN_FILE));
        assertThrows(IllegalArgumentException.class, () -> storage(check, 0));
    }

    // TODO-CASE A write replaces only what it may, and one that fails leaves the old content and no draft.
    @Test
    void aWriteThatMayNotReplaceOrThatFailsLeavesTheOldContent() throws IOException {
        Path file = work.resolve("key");
        storage(REFUSE, MAX_BYTES).writeSecret(file, SECRET, Existing.NOTHING);
        PathProtection failing = new Delegating(ownerOnly) {
            @Override
            public Settlement settleNew(Path justMade) throws IOException {
                throw new ExposedPathException(justMade, List.of(new Exposure.EmptyAcl()));
            }
        };

        assertThrows(FileAlreadyExistsException.class, () -> storage(REFUSE, MAX_BYTES).writeSecret(file, new byte[] {1}, Existing.NOTHING));
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EXPOSED, failure(() -> new LocalPrivateStorage(failing, NONE, MAX_BYTES).writeSecret(file, new byte[] {1}, Existing.PLAIN_FILE)));
        assertArrayEquals(SECRET, Files.readAllBytes(file));
        assertEquals(List.of("key"), names(work));
        storage(REFUSE, MAX_BYTES).writeSecret(file, new byte[] {2}, Existing.PLAIN_FILE);
        assertArrayEquals(new byte[] {2}, Files.readAllBytes(file));
    }

    // TODO-CASE Missing folders are made one level at a time, each made certain; a folder that cannot be is removed.
    @Test
    void everyMissingFolderIsMadeCertainAndOneThatCannotBeIsRemoved() throws IOException {
        List<Path> settled = new ArrayList<>();
        PathProtection recording = new Delegating(ownerOnly) {
            @Override
            public Settlement settleNew(Path justMade) throws IOException {
                settled.add(justMade);
                if (justMade.endsWith("refused")) {
                    throw new ExposedPathException(justMade, List.of(new Exposure.NotOwner("someone")));
                }
                return super.settleNew(justMade);
            }
        };
        LocalPrivateStorage storage = new LocalPrivateStorage(recording, REFUSE, MAX_BYTES);

        storage.createFolder(work.resolve("a").resolve("b"));
        assertEquals(List.of(work.resolve("a"), work.resolve("a").resolve("b")), settled);
        assertEquals("rwx------", mode(work.resolve("a")));

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_OWNED, failure(() -> storage.createFolder(work.resolve("c").resolve("refused").resolve("d"))));
        assertFalse(Files.exists(work.resolve("c").resolve("refused")));
    }

    // TODO-CASE A secret name with a required form refuses what does not have it.
    @Test
    void aNameWithARequiredForm() {
        Pattern form = Pattern.compile("[a-z][a-z.]*");
        assertEquals(new SecretName("provider.key"), SecretName.of("provider.key", form));
        assertThrows(IllegalArgumentException.class, () -> SecretName.of("../x", form));
        assertThrows(IllegalArgumentException.class, () -> SecretName.of("a:b", form));
    }

    private static class Delegating implements PathProtection {
        private final PathProtection real;

        Delegating(PathProtection real) {
            this.real = real;
        }

        @Override
        public FileAttribute<?>[] creation(Path path, boolean directory) throws IOException {
            return real.creation(path, directory);
        }

        @Override
        public List<Exposure> inspect(Path path) throws IOException {
            return real.inspect(path);
        }

        @Override
        public Settlement repair(Path path) throws IOException {
            return real.repair(path);
        }

        @Override
        public Settlement settleNew(Path justMade) throws IOException {
            return real.settleNew(justMade);
        }
    }
}
