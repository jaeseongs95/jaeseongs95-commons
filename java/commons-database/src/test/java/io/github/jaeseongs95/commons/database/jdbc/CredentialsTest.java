// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

import io.github.jaeseongs95.commons.files.AtomicFiles;
import io.github.jaeseongs95.commons.crypto.SecretStorageFailure;
import io.github.jaeseongs95.commons.crypto.SecretStorageException;
import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.crypto.PrivateStorage;
import io.github.jaeseongs95.commons.test.TestPrivateStorage;
import io.github.jaeseongs95.commons.database.DatabaseFailure;
import io.github.jaeseongs95.commons.database.DatabaseException;

/** The password file of the database, read through the port of the storage of secrets. */
@VeridgerKind("SEC")
class CredentialsTest {
    @TempDir
    Path folder;

    @Test
    @VeridgerCase("CF-TC-SEC-0181")
    void theFirstLineTrimmedIsThePassword() throws Exception {
        Path file = Files.writeString(folder.resolve("password"), "  secret-value \nsecond line\n", StandardCharsets.UTF_8);
        assertArrayEquals("secret-value".getBytes(StandardCharsets.UTF_8), Credentials.read(file, new TestPrivateStorage()).revealBytes());
    }

    /** The value read from the file is an intermediate and is overwritten once the characters are taken from it; the password the caller gets is a separate value. */
    @Test
    @VeridgerCase("CF-TC-SEC-0182")
    void theValueReadFromThePasswordFileIsDestroyed() throws Exception {
        Path file = Files.writeString(folder.resolve("password"), "secret-value\n", StandardCharsets.UTF_8);
        List<SecretValue> read = new ArrayList<>();
        PrivateStorage recording = new RecordingPrivateStorage(new TestPrivateStorage(), read);

        SecretValue password = Credentials.read(file, recording);

        assertEquals(1, read.size());
        assertTrue(read.getFirst().isDestroyed(), "the value read from the file is destroyed");
        assertFalse(password.isDestroyed());
        assertArrayEquals("secret-value".getBytes(StandardCharsets.UTF_8), password.revealBytes());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0183")
    void anEmptyPasswordFileAndABlankFirstLineAreAnUnreadableCredential() throws Exception {
        Path empty = Files.createFile(folder.resolve("empty"));
        DatabaseException emptyFailure = assertThrows(DatabaseException.class, () -> Credentials.read(empty, new TestPrivateStorage()));
        assertEquals(DatabaseFailure.DB_CREDENTIAL_UNREADABLE, emptyFailure.code(), "the port's PRIVATE_STORAGE_EMPTY is the credential that cannot be read");
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_EMPTY, ((SecretStorageException) emptyFailure.getCause()).failure());

        Path blank = Files.writeString(folder.resolve("blank"), "   \nnext\n", StandardCharsets.UTF_8);
        assertEquals(DatabaseFailure.DB_CREDENTIAL_UNREADABLE, assertThrows(DatabaseException.class, () -> Credentials.read(blank, new TestPrivateStorage())).code());
    }

    @Test
    @VeridgerCase("CF-TC-SEC-0184")
    void aPathThatIsNotAFileIsTheRefusalOfThePortAndAMissingFileIsUnreadable() {
        SecretStorageException notPlain = assertThrows(SecretStorageException.class, () -> Credentials.read(folder, new TestPrivateStorage()));
        assertEquals(SecretStorageFailure.PRIVATE_STORAGE_NOT_PLAIN, notPlain.failure());
        assertEquals(DatabaseFailure.DB_CREDENTIAL_UNREADABLE, assertThrows(DatabaseException.class, () -> Credentials.read(folder.resolve("missing"), new TestPrivateStorage())).code());
    }

    /** The bytes EF BB BF that a Windows editor or PowerShell 5.1 puts first in a UTF-8 file are a mark of the file, not a character of the password. */
    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0185")
    @ValueSource(strings = {"secret-value", "secret-value\n", "secret-value\r\n", " \tsecret-value \r\nsecond line\r\n"})
    void aByteOrderMarkAtTheStartOfTheFileIsNotPartOfThePassword(String content) throws Exception {
        byte[] expected = "secret-value".getBytes(StandardCharsets.UTF_8);
        byte[] mark = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        Path withMark = folder.resolve("with-mark");
        byte[] body = content.getBytes(StandardCharsets.UTF_8);
        byte[] bytes = new byte[mark.length + body.length];
        System.arraycopy(mark, 0, bytes, 0, mark.length);
        System.arraycopy(body, 0, bytes, mark.length, body.length);
        Files.write(withMark, bytes);
        Path withoutMark = Files.writeString(folder.resolve("without-mark"), content, StandardCharsets.UTF_8);
        SecretValue marked = Credentials.read(withMark, new TestPrivateStorage());
        SecretValue plain = Credentials.read(withoutMark, new TestPrivateStorage());
        assertArrayEquals(expected, plain.revealBytes(), "the file without a mark: " + content.strip());
        assertArrayEquals(plain.revealBytes(), marked.revealBytes(), "the same password with the mark in front: " + content.strip());
    }

    /** Only the mark at the very start is the file's; the same character inside the password is part of it, and a file of nothing but the mark has no password. */
    @Test
    @VeridgerCase("CF-TC-SEC-0186")
    void theMarkIsDroppedOnlyAtTheStartAndAFileOfOnlyTheMarkHasNoPassword() throws Exception {
        Path inside = Files.writeString(folder.resolve("inside"), "pass\uFEFFword\n", StandardCharsets.UTF_8);
        assertArrayEquals("pass\uFEFFword".getBytes(StandardCharsets.UTF_8), Credentials.read(inside, new TestPrivateStorage()).revealBytes());
        Path onlyMark = Files.writeString(folder.resolve("only-mark"), "\uFEFF\n", StandardCharsets.UTF_8);
        assertEquals(DatabaseFailure.DB_CREDENTIAL_UNREADABLE, assertThrows(DatabaseException.class, () -> Credentials.read(onlyMark, new TestPrivateStorage())).code());
    }

    /** What PowerShell 5.1's redirection writes is UTF-16: it is named as a file that is not UTF-8 text, not sent to the database as a password with NUL characters in it. */
    @ParameterizedTest
    @VeridgerCase("CF-TC-SEC-0187")
    @MethodSource("utf16Files")
    void aUtf16FileIsRefusedAsNotBeingUtf8Text(Charset charset, String mark) throws Exception {
        Path utf16 = Files.writeString(folder.resolve("utf16-" + charset.name() + mark.length()), mark + "secret-value\r\n", charset);
        DatabaseException refused = assertThrows(DatabaseException.class, () -> Credentials.read(utf16, new TestPrivateStorage()), charset + " " + mark.length());
        assertEquals(DatabaseFailure.DB_CREDENTIAL_UNREADABLE, refused.code());
        assertTrue(refused.getMessage().contains("UTF-8"), refused.getMessage());
        assertFalse(refused.getMessage().contains("secret-value"), "the message names the problem, not the file's content");
    }

    /** Both byte orders, each with and without the mark in front. */
    static Stream<Arguments> utf16Files() {
        return Stream.of(StandardCharsets.UTF_16LE, StandardCharsets.UTF_16BE).flatMap(charset -> Stream.of("", "\uFEFF").map(mark -> Arguments.of(charset, mark)));
    }

    @NullMarked
    private record RecordingPrivateStorage(PrivateStorage inner, List<SecretValue> read) implements PrivateStorage {
        @Override
        public void createFolder(Path path) throws IOException {
            inner.createFolder(path);
        }

        @Override
        public void createFile(Path path) throws IOException {
            inner.createFile(path);
        }

        @Override
        public Path createDraft(Path target) throws IOException {
            return inner.createDraft(target);
        }

        @Override
        public void requireSafeFolder(Path path) throws IOException {
            inner.requireSafeFolder(path);
        }

        @Override
        public SecretValue readSecret(Path path) throws IOException {
            SecretValue value = inner.readSecret(path);
            read.add(value);
            return value;
        }

        @Override
        public void writeSecret(Path path, byte[] content, AtomicFiles.Existing existing) throws IOException {
            inner.writeSecret(path, content, existing);
        }
    }
}
