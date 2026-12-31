// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

import java.io.IOException;
import java.nio.file.Path;

import io.github.jaeseongs95.commons.base.SecretValue;

/**
 * Where the folders and files that hold a secret (key and password files and the folders around them) are made and read: the one port every one of them goes through, so that no
 * module makes or reads such a path by itself. {@link LocalPrivateStorage} implements it for the local file system; a caller takes this interface.
 *
 * <p>What every implementation keeps: a path that this port creates is private to its owner from its first instant (it is created with the access it keeps, not narrowed
 * afterward), a path that is not what the caller needs (a folder where a file is needed, a file where a folder is needed, an empty secret file) is refused, and a refusal is
 * a {@link SecretStorageException} (or an {@link IOException} for a file that cannot be read) that names the path
 * and never the content. What an implementation does about the other accounts of the machine is its trust range and is not part of this contract.
 */
public interface PrivateStorage {

    /**
     * Creates the folder, with its missing parents, private to its owner; a folder that exists is left as it is.
     *
     * @param folder the folder path to create
     * @throws IOException when creating the folder fails
     */
    void createFolder(Path folder) throws IOException;

    /**
     * Creates the empty file, private to its owner from its first instant, failing when it exists.
     *
     * @param file the file path to create
     * @throws IOException when the file already exists or cannot be created
     */
    void createFile(Path file) throws IOException;

    /**
     * Creates an empty draft of {@code target} beside it, under a name no other file has, private to its owner from its first instant: what is written there is then published whole
     * under the name of {@code target} ({@link io.github.jaeseongs95.commons.files.AtomicFiles}).
     *
     * @param target the target path beside which the draft is created
     * @return the draft, which the caller publishes or removes
     * @throws IOException when creating the draft fails
     */
    Path createDraft(Path target) throws IOException;

    /**
     * Verifies that {@code folder} is a folder the caller may use.
     *
     * @param folder the folder path to verify
     * @throws IOException when the folder cannot be inspected
     */
    void requireSafeFolder(Path folder) throws IOException;

    /**
     * Reads the bytes of a secret file, which must be a regular file with at least one byte; the one way a secret file is read. A path that is not a regular file is
     * {@link SecretStorageFailure#PRIVATE_STORAGE_NOT_PLAIN} and an empty file is {@link SecretStorageFailure#PRIVATE_STORAGE_EMPTY} (a {@link SecretStorageException}):
     * the caller decides from the reason and never looks at the file again. A file that is not there or cannot be read is an {@link IOException}.
     *
     * @param file the secret file to read
     * @return a {@link SecretValue} containing the secret bytes
     * @throws IOException when the file does not exist or cannot be read
     */
    SecretValue readSecret(Path file) throws IOException;
}
