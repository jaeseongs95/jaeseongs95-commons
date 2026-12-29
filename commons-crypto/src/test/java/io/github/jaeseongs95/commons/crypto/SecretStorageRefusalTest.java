// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.List;
import java.util.Map;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.base.SecretValue;

/** The refusals of the sealer and the storage that name their reason, and the launch record that is published whole or not at all. */
class SecretStorageRefusalTest {
    private static final SecretName NAME = new SecretName("provider.key");
    private static final byte[] PLAIN = "value".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path work;

    private static LocalFileSealer sealer(Path keyFile, PrivateStorage storage) {
        return new LocalFileSealer(keyFile, new SecureRandom(), storage, "test.seal");
    }

    @Test
    void aKeyPathThatIsAFolderIsRefusedAsNotPlainBySealingAndByOpening() throws IOException {
        Path keyFile = Files.createDirectory(work.resolve("data.key"));
        LocalFileSealer sealer = sealer(keyFile, new LocalPrivateStorage(".probe-"));

        SecretStorageException sealing = assertThrows(SecretStorageException.class, () -> sealer.seal(NAME, PLAIN, Map.of()));
        SecretStorageException opening = assertThrows(SecretStorageException.class, () -> sealer.open(new SealedValue("v1.AAAA.AAAA"), NAME, Map.of()));

        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, sealing.failure());
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, opening.failure());
        assertEquals(keyFile.toString(), sealing.path());
        assertEquals("PRIVATE_STORAGE_NOT_PLAIN", sealing.getMessage(), "the message is the reason only");
    }

    @Test
    void aKeyFolderThatCannotBeMadeIsAKeyUnavailable() throws IOException {
        Path blocker = Files.writeString(work.resolve("blocker"), "a file where the folder should be");
        LocalFileSealer sealer = sealer(blocker.resolve("data.key"), new LocalPrivateStorage(".probe-"));

        SecretSealException failure = assertThrows(SecretSealException.class, () -> sealer.seal(NAME, PLAIN, Map.of()));

        assertEquals("SECRET_KEY_UNAVAILABLE", failure.code());
        assertInstanceOf(IOException.class, failure.getCause());
        assertEquals("a file where the folder should be", Files.readString(blocker));
    }

    @Test
    void aKeyFileThatCannotBeReadIsAKeyUnavailableWithItsCause() throws IOException {
        Path keyFile = Files.write(work.resolve("data.key"), new byte[32]);
        IOException unreadable = new IOException("cannot read");
        LocalPrivateStorage real = new LocalPrivateStorage(".probe-");
        PrivateStorage storage = new UnreadableStorage(real, unreadable);

        SecretSealException failure = assertThrows(SecretSealException.class, () -> sealer(keyFile, storage).seal(NAME, PLAIN, Map.of()));

        assertEquals("SECRET_KEY_UNAVAILABLE", failure.code());
        assertEquals(unreadable, failure.getCause());
    }

    @NullMarked
    private record UnreadableStorage(LocalPrivateStorage real, IOException unreadable) implements PrivateStorage {
        @Override
        public void createFolder(Path folder) throws IOException {
            real.createFolder(folder);
        }

        @Override
        public void createFile(Path file) throws IOException {
            real.createFile(file);
        }

        @Override
        public Path createDraft(Path target) throws IOException {
            return real.createDraft(target);
        }

        @Override
        public void requireSafeFolder(Path folder) throws IOException {
            real.requireSafeFolder(folder);
        }

        @Override
        public SecretValue readSecret(Path file) throws IOException {
            throw unreadable;
        }
    }

    @Test
    void aSealedValueAndAName() {
        assertThrows(IllegalArgumentException.class, () -> new SealedValue(null));
        assertThrows(IllegalArgumentException.class, () -> new SealedValue(""));
        assertThrows(IllegalArgumentException.class, () -> new SecretName(null));
        assertThrows(IllegalArgumentException.class, () -> new SecretName("  "));
    }

    @Test
    void aCarriageReturnThatEndsTheTextIsKept() {
        assertArrayEquals("a\r".getBytes(StandardCharsets.UTF_8), TextDigests.withLfLineEnds("a\r".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void aPublishedLaunchRecordHasItsContentAndIsNeverReplaced() throws IOException {
        LocalPrivateStorage storage = new LocalPrivateStorage(".probe-");
        LocalPrivateStorage.LifecycleObjects objects = storage.lifecycleObjects(Files.createDirectory(work.resolve("home")), "control", "lock");
        Path record = objects.file().resolveSibling("launch-one");

        objects.publishLaunchRecord(record, PLAIN);

        assertArrayEquals(PLAIN, Files.readAllBytes(record));
        objects.requireLaunchRecord(record);
        assertThrows(FileAlreadyExistsException.class, () -> objects.publishLaunchRecord(record, new byte[] {1}));
        assertArrayEquals(PLAIN, Files.readAllBytes(record));
        assertEquals(List.of("launch-one", "lock"), names(record.getParent()), "no draft stays behind");
    }

    @Test
    void aLaunchRecordIsNotPublishedOutsideTheControlFolderOrUnderAnotherName() throws IOException {
        LocalPrivateStorage.LifecycleObjects objects = new LocalPrivateStorage(".probe-").lifecycleObjects(Files.createDirectory(work.resolve("home")), "control", "lock");
        Path control = objects.file().getParent();
        Path outside = control.resolveSibling("launch-outside");
        Path wrongName = control.resolve("other");

        assertThrows(IOException.class, () -> objects.publishLaunchRecord(outside, PLAIN));
        assertThrows(IOException.class, () -> objects.publishLaunchRecord(wrongName, PLAIN));

        assertEquals(List.of("control"), names(control.getParent()));
        assertEquals(List.of("lock"), names(control));
    }

    @Test
    void aLaunchRecordThatCannotBeWrittenWholeLeavesNeitherARecordNorADraft() throws IOException {
        try (FileSystem fs = Jimfs.newFileSystem(Configuration.unix().toBuilder().setAttributeViews("basic", "owner", "posix").setBlockSize(1024).setMaxSize(4096).build())) {
            LocalPrivateStorage.LifecycleObjects objects = new LocalPrivateStorage(".probe-").lifecycleObjects(Files.createDirectory(fs.getPath("/home")), "control", "lock");
            Path record = objects.file().resolveSibling("launch-large");

            assertThrows(IOException.class, () -> objects.publishLaunchRecord(record, new byte[100_000]));

            assertEquals(List.of("lock"), names(record.getParent()));
        }
    }

    private static List<String> names(Path folder) throws IOException {
        try (var entries = Files.list(folder)) {
            return entries.map(entry -> entry.getFileName().toString()).sorted().toList();
        }
    }
}
