// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import lombok.extern.slf4j.Slf4j;

import io.github.jaeseongs95.commons.base.SecretValue;
import io.github.jaeseongs95.commons.files.AtomicFiles;

/**
 * The key files of one folder: a file of 32 random bytes, an AES-256 key, per key id, the id being the name of the file. The folder and the files are made and read through the
 * {@link PrivateStorage}, so who may use them and what is looked at before a file is read are the storage's. A key file is made once: it gets its name only when it is written in
 * full and only when no file has that name, so of two programs that make the same key at once one key wins and both read it. A key file that is there and is no key is never
 * replaced.
 *
 * <p>Why a key is not read is told by the exception: a {@link SecretStorageException} says what the file is ({@link SecretStorageFailure#PRIVATE_STORAGE_EMPTY},
 * {@link SecretStorageFailure#PRIVATE_STORAGE_WRONG_LENGTH}, {@link SecretStorageFailure#PRIVATE_STORAGE_TOO_LARGE} where the storage's limit is below the file's size,
 * {@link SecretStorageFailure#PRIVATE_STORAGE_NOT_PLAIN} and what else the storage refuses), and an {@link IOException} says that it cannot be read.
 */
@Slf4j
public final class KeyFiles {
    private static final int KEY_BYTES = 32;

    private final PrivateStorage storage;
    private final Path folder;
    private final Pattern idForm;
    private final SecureRandom random;

    /**
     * Creates the access to the key files of a folder. Nothing is looked at or made here.
     *
     * @param storage makes the folder and the key files and reads them; its limit of a secret is at least 32 bytes
     * @param folder the folder of the key files; it may lead through links where the storage follows them
     * @param idForm the form a whole key id must have
     * @param random the process's {@link SecureRandom}, which makes the keys
     * @throws NullPointerException when any argument is {@code null}
     */
    public KeyFiles(PrivateStorage storage, Path folder, Pattern idForm, SecureRandom random) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.folder = Objects.requireNonNull(folder, "folder").toAbsolutePath();
        this.idForm = Objects.requireNonNull(idForm, "idForm");
        this.random = Objects.requireNonNull(random, "random");
    }

    /**
     * Reads the key of an id. Nothing is made.
     *
     * @param id the key id
     * @return the key, or empty when nothing has the name of its file
     * @throws IllegalArgumentException when {@code id} has not the required form or is no plain file name
     * @throws SecretStorageException when the file is no key or the storage refuses it
     * @throws IOException when the file cannot be read; a {@link NoSuchFileException} for a link that leads nowhere
     */
    public Optional<SecretKey> load(String id) throws IOException {
        return read(fileOf(id));
    }

    /**
     * Reads the key of an id, and makes it first when nothing has the name of its file.
     *
     * @param id the key id
     * @return the key in the file: the one of the program that made the file first
     * @throws IllegalArgumentException when {@code id} has not the required form or is no plain file name
     * @throws SecretStorageException when the file is no key or the storage refuses it or its folder
     * @throws IOException when the folder or the file cannot be made or read
     */
    public SecretKey loadOrCreate(String id) throws IOException {
        Path file = fileOf(id);
        Optional<SecretKey> existing = read(file);
        if (existing.isPresent()) {
            return existing.orElseThrow();
        }
        prepareFolder();
        try {
            writeNewKey(id);
        } catch (FileAlreadyExistsException taken) {
            LOG.debug("The key file was made by another writer first; its key is used. ({})", taken.getClass().getSimpleName());
        }
        return read(file).orElseThrow(() -> new NoSuchFileException(file.toString()));
    }

    /**
     * Makes the key of an id, where nothing has the name of its file.
     *
     * @param id the key id
     * @throws IllegalArgumentException when {@code id} has not the required form or is no plain file name
     * @throws FileAlreadyExistsException when something has the name; it is left as it is
     * @throws SecretStorageException when the storage refuses the folder
     * @throws IOException when the folder or the file cannot be made
     */
    public void create(String id) throws IOException {
        fileOf(id);
        prepareFolder();
        writeNewKey(id);
    }

    private Path fileOf(String id) {
        Objects.requireNonNull(id, "id");
        Path file = folder.resolve(id);
        if (!idForm.matcher(id).matches() || ".".equals(id) || "..".equals(id) || !folder.equals(file.getParent())) {
            throw new IllegalArgumentException("A key id does not have the required form");
        }
        return file;
    }

    private Optional<SecretKey> read(Path file) throws IOException {
        try {
            return Optional.of(keyIn(file));
        } catch (NoSuchFileException missing) {
            if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                return Optional.empty();
            }
            // The name is there: a writer gave it between the two looks, and the key is read now; or it is a link that leads nowhere, and this read fails as the first did.
            LOG.debug("The name of the key file is there after a read that found no file; it is read again. ({})", missing.getClass().getSimpleName());
            return Optional.of(keyIn(file));
        }
    }

    private SecretKey keyIn(Path file) throws IOException {
        SecretValue value = storage.readSecret(file);
        try {
            if (value.length() != KEY_BYTES) {
                throw new SecretStorageException(SecretStorageFailure.PRIVATE_STORAGE_WRONG_LENGTH, file);
            }
            byte[] bytes = value.revealBytes();
            try {
                return new SecretKeySpec(bytes, "AES");
            } finally {
                SecretValue.clear(bytes);
            }
        } finally {
            value.destroy(); // the value read from the file is an intermediate; the key keeps its own copy
        }
    }

    private void prepareFolder() throws IOException {
        storage.createFolder(folder);
        storage.requireSafeFolder(folder);
    }

    private void writeNewKey(String id) throws IOException {
        byte[] fresh = new byte[KEY_BYTES];
        random.nextBytes(fresh);
        try {
            // A write takes no ".." in its path, and the folder of a setting may have one or be reached through a link.
            storage.writeSecret(folder.toRealPath().resolve(id), fresh, AtomicFiles.Existing.NOTHING);
        } finally {
            SecretValue.clear(fresh);
        }
    }
}
