// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.database.jdbc;

import io.github.jaeseongs95.commons.database.DatabaseFailure;

/**
 * Why a JDBC driver was not loaded. It is the {@code reason} of the details of the {@link io.github.jaeseongs95.commons.database.DatabaseException} that {@link JdbcDrivers}
 * throws, whose other entries are {@code jar} (a {@link java.nio.file.Path}), {@code className}, {@code expected} and {@code actual} (digests) and {@code url} (masked), each
 * where it applies.
 */
public enum DriverFailure {
    /** A jar is not named by an absolute path. */
    NOT_ABSOLUTE,
    /** The path of a jar holds {@code .} or {@code ..} segments. */
    DOT_SEGMENTS,
    /** A jar is a directory. */
    IS_DIRECTORY,
    /** There is no jar at the path. */
    MISSING,
    /** What was opened is not a regular file. */
    NOT_REGULAR,
    /** The file may not be read. */
    UNREADABLE,
    /** Reading the file or folder failed. */
    CANNOT_READ,
    /** The file changed while it was read. */
    CHANGED_WHILE_READ,
    /** The private copy, or its folder, could not be made (two jars of one request with the same file name included). */
    COPY_NOT_MADE,
    /** The private copy could not be written. */
    COPY_NOT_WRITTEN,
    /** The private copy could not be read. */
    COPY_NOT_READ,
    /** The digest of the jar is not the pinned one. */
    DIGEST_MISMATCH,
    /** The jar holds no entry. */
    EMPTY_ARCHIVE,
    /** The file is not a jar. */
    NOT_ARCHIVE,
    /** A {@code Class-Path} entry of the manifest points outside the folder of the copies. */
    CLASS_PATH_OUTSIDE,
    /** The named class is not in the jars. */
    CLASS_NOT_IN_JAR,
    /** The named class is not a {@code java.sql.Driver}. */
    NOT_A_DRIVER,
    /** The named class has no public constructor without parameters. */
    NO_CONSTRUCTOR,
    /** The driver could not be loaded or created. */
    NOT_INSTANTIABLE,
    /** The jars announce no {@code java.sql.Driver} service. */
    NO_SERVICE,
    /** The driver could not tell whether it takes the URL. */
    URL_UNREADABLE,
    /** No driver takes the URL. */
    URL_REFUSED;

    DatabaseFailure failure() {
        return switch (this) {
            case DIGEST_MISMATCH -> DatabaseFailure.DB_DRIVER_DIGEST_MISMATCH;
            case URL_UNREADABLE, URL_REFUSED -> DatabaseFailure.DB_DRIVER_REJECTS_URL;
            default -> DatabaseFailure.DB_DRIVER_NOT_FOUND;
        };
    }
}
