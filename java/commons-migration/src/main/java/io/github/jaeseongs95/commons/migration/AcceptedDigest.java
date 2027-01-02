// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * An earlier text of a released script that a database may have applied and that is accepted besides the script's present digest. Only the exact version, file name and digest
 * are accepted; every other digest is refused.
 *
 * @param version the number of the script
 * @param file the file name of the script
 * @param digest the SHA-256 hex digest (64 lower-case hex digits) of the earlier text
 * @param sameStatements whether the earlier text has the same statements in the same number and order as the present one. Only then are the statements an attempt of the earlier
 *     text finished counted as finished statements of the present one, on a database whose DDL commits at once.
 */
public record AcceptedDigest(long version, String file, String digest, boolean sameStatements) {
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    /**
     * Refuses a value that could never match a history row.
     *
     * @throws IllegalArgumentException if {@code version < 1}, {@code file} is blank or {@code digest} is not 64 lower-case hex digits
     * @throws NullPointerException if {@code file} or {@code digest} is {@code null}
     */
    public AcceptedDigest {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(digest, "digest");
        if (version < 1 || file.isBlank() || !SHA_256.matcher(digest).matches()) {
            throw new IllegalArgumentException("An accepted digest names a version from 1, a file and 64 lower-case hex digits: " + version + " " + file);
        }
    }

    boolean accepts(MigrationScript script, String recorded) {
        return version == script.version() && script.hasFileName(file) && digest.equals(recorded);
    }
}
