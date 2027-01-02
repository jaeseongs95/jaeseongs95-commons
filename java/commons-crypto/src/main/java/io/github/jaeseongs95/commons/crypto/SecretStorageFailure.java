// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

/** Why the storage of secrets ({@link PrivateStorage}) refused a folder or a file. */
public enum SecretStorageFailure {
    /** A secret file has no byte: it is no secret, and the caller judges what an empty one means for it. */
    PRIVATE_STORAGE_EMPTY,
    /** The path is a link where none is accepted, not a regular file where a file is required, or not a folder where a folder is required. */
    PRIVATE_STORAGE_NOT_PLAIN,
    /** The volume offers neither permission bits nor an access list, so a folder or file cannot be protected there and the path is not used. */
    PRIVATE_STORAGE_UNSUPPORTED,
    /** The path is owned by an account that may not own it. */
    PRIVATE_STORAGE_NOT_OWNED,
    /** The path is open to more than allowed; {@link SecretStorageException#exposures()} says to what. */
    PRIVATE_STORAGE_EXPOSED,
    /** The secret is larger than the storage takes. */
    PRIVATE_STORAGE_TOO_LARGE,
    /** A secret file that has a fixed length, such as a key file, has another one. */
    PRIVATE_STORAGE_WRONG_LENGTH
}
