// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.crypto;

/** Why the storage of secrets ({@link PrivateStorage}) refused a folder or a file. */
public enum SecretStorageFailure {
    /** A secret file has no byte: it is no secret, and the caller judges what an empty one means for it. */
    PRIVATE_STORAGE_EMPTY,
    /** The path is not a regular file where a file is required, or not a folder where a folder is required. */
    PRIVATE_STORAGE_NOT_PLAIN,
    /** The file store offers neither permission bits nor an access list, so a folder or file that is private to its owner cannot be made there and the path is not used. */
    PRIVATE_STORAGE_UNSUPPORTED,
    /** The account the process runs as is not known to the file system, so a file that is private to it cannot be made. */
    PRIVATE_STORAGE_USER_UNKNOWN
}
