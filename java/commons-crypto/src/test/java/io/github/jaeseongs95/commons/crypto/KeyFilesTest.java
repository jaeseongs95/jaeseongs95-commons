// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static io.github.jaeseongs95.commons.crypto.LocalPrivateStorage.ReadCheck.NONE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;

import javax.crypto.SecretKey;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.securefiles.PinnedDirectory;
import io.github.jaeseongs95.commons.test.LinkFixtures;
import org.veridger.adapter.junit5.VeridgerKind;

/** The key files of a folder: made once, 32 bytes, and told apart by why they are not read. */
@VeridgerKind("SEC")
class KeyFilesTest {
    private static final Pattern ID = Pattern.compile("key-[0-9a-z.]+");

    @TempDir
    Path work;

    private KeyFiles keysIn(Path folder) throws IOException {
        return new KeyFiles(TestStorages.trusting(work.resolve("probe")), folder, ID, new SecureRandom());
    }

    // TODO-CASE Loading a key that is not there answers with none and makes neither a folder nor a file.
    @Test
    void aKeyThatIsNotThereIsNoneAndLoadingMakesNothing() throws IOException {
        Path folder = work.resolve("keys");

        assertEquals(Optional.empty(), keysIn(folder).load("key-a"));
        assertFalse(Files.exists(folder));
    }

    // TODO-CASE A key is made once with 32 random bytes and is the same at every later load.
    @Test
    void aKeyIsMadeOnceAndKept() throws IOException {
        Path folder = work.resolve("keys");
        KeyFiles keys = keysIn(folder);

        SecretKey made = keys.loadOrCreate("key-a");

        byte[] stored = Files.readAllBytes(folder.resolve("key-a"));
        assertEquals(32, stored.length);
        assertArrayEquals(stored, made.getEncoded());
        assertEquals("AES", made.getAlgorithm());
        assertArrayEquals(stored, keys.loadOrCreate("key-a").getEncoded());
        assertArrayEquals(stored, keys.load("key-a").orElseThrow().getEncoded());
        assertFalse(Arrays.equals(stored, keys.loadOrCreate("key-b").getEncoded()), "another id has another key");
    }

    // TODO-CASE Making a key whose name is taken fails and leaves the file as it was.
    @Test
    void creatingNeverReplacesAKey() throws IOException {
        Path folder = work.resolve("keys");
        KeyFiles keys = keysIn(folder);
        keys.create("key-a");
        byte[] first = Files.readAllBytes(folder.resolve("key-a"));

        assertThrows(FileAlreadyExistsException.class, () -> keys.create("key-a"));
        assertArrayEquals(first, Files.readAllBytes(folder.resolve("key-a")));
    }

    // TODO-CASE A file that is no key is refused with the reason why and is never replaced.
    @Test
    void aFileThatIsNoKeyIsRefusedWithItsReason() throws IOException {
        Path folder = Files.createDirectory(work.resolve("keys"));
        KeyFiles keys = keysIn(folder);
        Files.write(folder.resolve("key-short"), new byte[31]);
        Files.write(folder.resolve("key-long"), new byte[33]);
        Files.write(folder.resolve("key-empty"), new byte[0]);
        Files.createDirectory(folder.resolve("key-folder"));

        assertRefused(keys, "key-short", SecretStorageFailure.PRIVATE_STORAGE_WRONG_LENGTH);
        assertRefused(keys, "key-long", SecretStorageFailure.PRIVATE_STORAGE_WRONG_LENGTH);
        assertRefused(keys, "key-empty", SecretStorageFailure.PRIVATE_STORAGE_EMPTY);
        assertRefused(keys, "key-folder", SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN);
        KeyFiles limited = new KeyFiles(new LocalPrivateStorage(TestStorages.ownerOnly(work.resolve("probe")), NONE, 32, PinnedDirectory::fileKey), folder, ID, new SecureRandom());
        assertRefused(limited, "key-long", SecretStorageFailure.PRIVATE_STORAGE_TOO_LARGE);
        assertEquals(31, Files.size(folder.resolve("key-short")));
        assertEquals(33, Files.size(folder.resolve("key-long")));
        assertEquals(0, Files.size(folder.resolve("key-empty")));
    }

    private static void assertRefused(KeyFiles keys, String id, SecretStorageFailure reason) {
        assertEquals(reason, assertThrows(SecretStorageException.class, () -> keys.load(id)).failure(), id);
        assertEquals(reason, assertThrows(SecretStorageException.class, () -> keys.loadOrCreate(id)).failure(), id);
    }

    // TODO-CASE An id that has not the caller's form, or that is no plain file name, names no key file.
    @Test
    void anIdOfAnotherFormOrThatIsNoFileNameIsRefused() throws IOException {
        Path folder = work.resolve("keys");
        KeyFiles any = new KeyFiles(TestStorages.trusting(work.resolve("probe")), folder, Pattern.compile("(?s).*"), new SecureRandom());

        for (String id : new String[] {"", ".", "..", "a/b", "../a"}) {
            assertThrows(IllegalArgumentException.class, () -> any.load(id), id);
            assertThrows(IllegalArgumentException.class, () -> any.loadOrCreate(id), id);
            assertThrows(IllegalArgumentException.class, () -> any.create(id), id);
        }
        assertThrows(IllegalArgumentException.class, () -> keysIn(folder).loadOrCreate("other"));
        assertFalse(Files.exists(folder));
    }

    // TODO-CASE A link that leads nowhere in the place of a key file is refused, and no key is made at it or behind it.
    @Test
    void aLinkThatLeadsNowhereIsRefused() throws IOException {
        Path folder = Files.createDirectory(work.resolve("keys"));
        Path link = LinkFixtures.symbolicLink(folder.resolve("key-a"), folder.resolve("missing"));
        KeyFiles keys = keysIn(folder);

        assertThrows(NoSuchFileException.class, () -> keys.load("key-a"));
        assertThrows(NoSuchFileException.class, () -> keys.loadOrCreate("key-a"));
        assertThrows(FileAlreadyExistsException.class, () -> keys.create("key-a"));
        assertTrue(Files.isSymbolicLink(link));
        assertFalse(Files.exists(folder.resolve("missing")));
    }

    // TODO-CASE A key that another writer made just after a read found nothing is read, not reported as unavailable.
    @Test
    void aKeyThatAppearsAfterTheReadThatMissedItIsRead() throws IOException {
        Path folder = Files.createDirectory(work.resolve("keys"));
        byte[] winner = new byte[32];
        new SecureRandom().nextBytes(winner);
        PrivateStorage lateWriter = new AppearsAfterTheFirstRead(TestStorages.trusting(work.resolve("probe")), winner);

        SecretKey key = new KeyFiles(lateWriter, folder, ID, new SecureRandom()).load("key-a").orElseThrow();

        assertArrayEquals(winner, key.getEncoded());
    }

    // TODO-CASE A key folder named with ".." takes a new key and gives it back.
    @Test
    void aFolderNamedWithDotsTakesAKey() throws IOException {
        Path other = Files.createDirectory(work.resolve("other"));
        KeyFiles keys = keysIn(other.resolve("..").resolve("keys"));

        SecretKey made = keys.loadOrCreate("key-a");

        assertArrayEquals(made.getEncoded(), Files.readAllBytes(work.resolve("keys").resolve("key-a")));
        assertArrayEquals(made.getEncoded(), keys.load("key-a").orElseThrow().getEncoded());
    }

    /** The real storage, except that the first read finds no file and another writer gives the file its name right then. */
    @NullMarked
    private static final class AppearsAfterTheFirstRead implements PrivateStorage {
        private final PrivateStorage real;
        private final byte[] content;
        private boolean read;

        AppearsAfterTheFirstRead(PrivateStorage real, byte[] content) {
            this.real = real;
            this.content = content.clone();
        }

        @Override
        public void createFolder(Path folder) throws IOException {
            real.createFolder(folder);
        }

        @Override
        public void createFile(Path file) {
            throw new AssertionError("should not create a file");
        }

        @Override
        public Path createDraft(Path target) {
            throw new AssertionError("should not create a draft");
        }

        @Override
        public void requireSafeFolder(Path folder) throws IOException {
            real.requireSafeFolder(folder);
        }

        @Override
        public SecretValue readSecret(Path file) throws IOException {
            if (!read) {
                read = true;
                Files.write(file, content);
                throw new NoSuchFileException(file.toString());
            }
            return real.readSecret(file);
        }

        @Override
        public void writeSecret(Path file, byte[] bytes, AtomicFiles.Existing existing) {
            throw new AssertionError("should not write a secret");
        }
    }
}
