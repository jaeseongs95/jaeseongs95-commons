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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemException;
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

import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;
import io.github.jaeseongs95.commons.files.AtomicFiles.Existing;
import io.github.jaeseongs95.commons.files.ExposedPathException;
import io.github.jaeseongs95.commons.files.Exposure;
import io.github.jaeseongs95.commons.files.PathProtection;
import org.veridger.adapter.junit5.VeridgerCase;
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
        return new LocalPrivateStorage(ownerOnly, check, maxBytes, PinnedDirectory::fileKey);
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

    @Test
    @VeridgerCase("CF-TC-SEC-0060")
    void aSecretIsWrittenAndReadByteForByte() throws IOException {
        LocalPrivateStorage storage = storage(REFUSE, MAX_BYTES);
        Path file = work.resolve("key");

        storage.writeSecret(file, SECRET, Existing.NOTHING);

        assertArrayEquals(SECRET, storage.readSecret(file).revealBytes());
        assertEquals("rw-------", mode(file));
        assertEquals(List.of("key"), names(work));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0061")
    void anExposedSecretIsRefusedAndRepairedOnlyWhenAsked() throws IOException {
        LocalPrivateStorage storage = storage(REFUSE, MAX_BYTES);
        Path file = work.resolve("key");
        storage.writeSecret(file, SECRET, Existing.NOTHING);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));

        SecretStorageException refused = assertThrows(SecretStorageException.class, () -> storage.readSecret(file));

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EXPOSED, refused.failure());
        assertInstanceOf(Exposure.Mode.class, refused.exposures().getFirst());
        assertEquals("rw-r-----", mode(file), "reading changes nothing");
        assertEquals(refused.exposures(), storage.repair(file, false).removed());
        assertEquals("rw-------", mode(file));
        assertArrayEquals(SECRET, storage.readSecret(file).revealBytes());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0062")
    void anExposedFolderIsRefusedAndNothingIsWrittenIntoIt() throws IOException {
        LocalPrivateStorage storage = storage(REFUSE, MAX_BYTES);
        Files.setPosixFilePermissions(work, PosixFilePermissions.fromString("rwxrwxrwx"));

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EXPOSED, failure(() -> storage.requireSafeFolder(work)));
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EXPOSED, failure(() -> storage.writeSecret(work.resolve("key"), SECRET, Existing.NOTHING)));
        assertEquals("rwxrwxrwx", mode(work));
        assertEquals(List.of(), names(work));
    }

    // TODO-CASE A secret in a folder that others can change is not read while exposure is refused, and nothing is changed.
    @Test
    void aSecretInAnExposedFolderIsNotRead() throws IOException {
        Path file = work.resolve("key");
        storage(REFUSE, MAX_BYTES).writeSecret(file, SECRET, Existing.NOTHING);
        Files.setPosixFilePermissions(work, PosixFilePermissions.fromString("rwxrwxrwx"));

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EXPOSED, failure(() -> storage(REFUSE, MAX_BYTES).readSecret(file)));
        assertEquals("rwxrwxrwx", mode(work));
        assertEquals("rw-------", mode(file));
        assertArrayEquals(SECRET, storage(NONE, MAX_BYTES).readSecret(file).revealBytes());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0063")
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

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, failure(() -> storage(REFUSE, MAX_BYTES).repair(link, false)));
        assertEquals("rw-r-----", mode(file));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0064")
    void aLinkPutInTheFilesPlaceAfterTheCheckIsNotReadThrough() throws IOException {
        Path file = work.resolve("key");
        Path other = work.resolve("other");
        storage(NONE, MAX_BYTES).writeSecret(file, SECRET, Existing.NOTHING);
        storage(NONE, MAX_BYTES).writeSecret(other, SECRET, Existing.NOTHING);
        PathProtection swapping = new Delegating(ownerOnly) {
            @Override
            public List<Exposure> inspect(Path path, boolean directory) throws IOException {
                List<Exposure> found = super.inspect(path, directory);
                if (!directory) {
                    Files.delete(path);
                    Files.createSymbolicLink(path, other);
                }
                return found;
            }
        };

        LocalPrivateStorage storage = new LocalPrivateStorage(swapping, REFUSE, MAX_BYTES, PinnedDirectory::fileKey);

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, failure(() -> storage.readSecret(file)));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0065")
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

    @Test
    @VeridgerCase("CF-TC-SEC-0066")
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
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EXPOSED, failure(() -> new LocalPrivateStorage(failing, NONE, MAX_BYTES, PinnedDirectory::fileKey).writeSecret(file, new byte[] {1}, Existing.PLAIN_FILE)));
        assertArrayEquals(SECRET, Files.readAllBytes(file));
        assertEquals(List.of("key"), names(work));
        storage(REFUSE, MAX_BYTES).writeSecret(file, new byte[] {2}, Existing.PLAIN_FILE);
        assertArrayEquals(new byte[] {2}, Files.readAllBytes(file));
    }

    // TODO-CASE a secret of which the host tells no identity is not read
    @Test
    void aSecretWithoutAnIdentityIsNotRead() throws IOException {
        Path file = work.resolve("secret.key");
        new LocalPrivateStorage(ownerOnly, REFUSE, MAX_BYTES, PinnedDirectory::fileKey).writeSecret(file, SECRET, Existing.PLAIN_FILE);
        LocalPrivateStorage blind = new LocalPrivateStorage(ownerOnly, REFUSE, MAX_BYTES, (_, _) -> null);

        FileSystemException refused = assertThrows(FileSystemException.class, () -> blind.readSecret(file));
        assertTrue(refused.getMessage().contains("no key"));
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0067")
    void everyMissingFolderIsMadeCertainAndOneThatCannotBeIsRemoved() throws IOException {
        List<Path> settled = new ArrayList<>();
        LocalPrivateStorage storage = recordingStorage(settled);

        storage.createFolder(work.resolve("a").resolve("b"));
        assertEquals(List.of(work.resolve("a"), work.resolve("a").resolve("b")), settled);
        assertEquals("rwx------", mode(work.resolve("a")));

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_OWNED, failure(() -> storage.createFolder(work.resolve("c").resolve("refused").resolve("d"))));
        assertFalse(Files.exists(work.resolve("c").resolve("refused")));
    }

    /** A storage that notes every folder it settles and cannot protect one named "refused". */
    private LocalPrivateStorage recordingStorage(List<Path> settled) {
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
        return new LocalPrivateStorage(recording, REFUSE, MAX_BYTES, PinnedDirectory::fileKey);
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0068")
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
        public List<Exposure> inspect(Path path, boolean directory) throws IOException {
            return real.inspect(path, directory);
        }

        @Override
        public Settlement repair(Path path, boolean directory) throws IOException {
            return real.repair(path, directory);
        }

        @Override
        public Settlement enforce(Path path, boolean directory) throws IOException {
            return real.enforce(path, directory);
        }

        @Override
        public Settlement settleNewKeepingOwner(Path justMade) throws IOException {
            return real.settleNewKeepingOwner(justMade);
        }

        @Override
        public Settlement settleNew(Path justMade) throws IOException {
            return real.settleNew(justMade);
        }
    }
}
