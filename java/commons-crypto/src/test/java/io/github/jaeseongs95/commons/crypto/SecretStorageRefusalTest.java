// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Map;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.files.AtomicFiles;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The refusals of the sealer and the storage that name their reason. */
@VeridgerKind("UNIT")
class SecretStorageRefusalTest {
    private static final SecretName NAME = new SecretName("provider.key");
    private static final byte[] PLAIN = "value".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path work;

    private static LocalFileSealer sealer(Path keyFile, PrivateStorage storage) {
        return new LocalFileSealer(keyFile, new SecureRandom(), storage, "test.seal");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0819")
    void aKeyPathThatIsAFolderIsWrappedAsKeyUnavailableBySealingAndByOpening() throws IOException {
        Path keyFile = Files.createDirectory(work.resolve("data.key"));
        LocalFileSealer sealer = sealer(keyFile, TestStorages.trusting(work.resolve("probe")));

        SecretSealException sealing = assertThrows(SecretSealException.class, () -> sealer.seal(NAME, PLAIN, Map.of()));
        SecretSealException opening = assertThrows(SecretSealException.class, () -> sealer.open(new SealedValue("v1.AAAA.AAAA"), NAME, Map.of()));

        assertEquals(SecretSealFailure.SECRET_KEY_UNAVAILABLE, sealing.failure());
        assertEquals(SecretSealFailure.SECRET_KEY_UNAVAILABLE, opening.failure());
        SecretStorageException sealingCause = assertInstanceOf(SecretStorageException.class, sealing.getCause());
        SecretStorageException openingCause = assertInstanceOf(SecretStorageException.class, opening.getCause());
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, sealingCause.failure());
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, openingCause.failure());
        assertEquals(keyFile.toString(), sealingCause.path());
        assertEquals("PRIVATE_STORAGE_NOT_PLAIN", sealingCause.getMessage(), "the message is the reason only");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0820")
    void aStorageRefusalWhileCreatingAKeyFolderIsWrappedAsKeyUnavailable() throws IOException {
        Path keyFile = work.resolve("sub").resolve("data.key");
        LocalPrivateStorage real = TestStorages.trusting(work.resolve("probe"));
        SecretStorageException refusal = new SecretStorageException(SecretStorageFailure.PRIVATE_STORAGE_UNSUPPORTED, keyFile.getParent());
        PrivateStorage refusingCreate = new PrivateStorage() {
            @Override
            public void createFolder(Path folder) {
                throw refusal;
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
                return real.readSecret(file);
            }

            @Override
            public void writeSecret(Path file, byte[] content, AtomicFiles.Existing existing) throws IOException {
                real.writeSecret(file, content, existing);
            }
        };

        SecretSealException failure = assertThrows(SecretSealException.class, () -> sealer(keyFile, refusingCreate).seal(NAME, PLAIN, Map.of()));

        assertEquals(SecretSealFailure.SECRET_KEY_UNAVAILABLE, failure.failure());
        assertEquals(refusal, failure.getCause());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0821")
    void aKeyFolderThatCannotBeMadeIsAKeyUnavailable() throws IOException {
        Path blocker = Files.writeString(work.resolve("blocker"), "a file where the folder should be");
        LocalFileSealer sealer = sealer(blocker.resolve("data.key"), TestStorages.trusting(work.resolve("probe")));

        SecretSealException failure = assertThrows(SecretSealException.class, () -> sealer.seal(NAME, PLAIN, Map.of()));

        assertEquals(SecretSealFailure.SECRET_KEY_UNAVAILABLE, failure.failure());
        assertInstanceOf(IOException.class, failure.getCause());
        assertEquals("a file where the folder should be", Files.readString(blocker));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0822")
    void aKeyFileThatCannotBeReadIsAKeyUnavailableWithItsCause() throws IOException {
        Path keyFile = Files.write(work.resolve("data.key"), new byte[32]);
        IOException unreadable = new IOException("cannot read");
        LocalPrivateStorage real = TestStorages.trusting(work.resolve("probe"));
        PrivateStorage storage = new UnreadableStorage(real, unreadable);

        SecretSealException failure = assertThrows(SecretSealException.class, () -> sealer(keyFile, storage).seal(NAME, PLAIN, Map.of()));

        assertEquals(SecretSealFailure.SECRET_KEY_UNAVAILABLE, failure.failure());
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

        @Override
        public void writeSecret(Path file, byte[] content, AtomicFiles.Existing existing) throws IOException {
            real.writeSecret(file, content, existing);
        }
    }

    private static <T> T nullValue() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0823")
    void aSealedValueAndAName() {
        assertThrows(IllegalArgumentException.class, () -> new SealedValue(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> new SealedValue(""));
        assertThrows(IllegalArgumentException.class, () -> new SecretName(nullValue()));
        assertThrows(IllegalArgumentException.class, () -> new SecretName("  "));
        assertThrows(IllegalArgumentException.class, () -> new SecretName("provider\u0000key"));
    }
}
