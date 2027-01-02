// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.io.Serial;
import java.util.Optional;
import java.util.OptionalLong;

import org.jspecify.annotations.Nullable;

/**
 * A run of {@link HistoryMigrator} that stopped, with a {@link MigrationCode}. The message names a script file and its location, never SQL text or a value; the adapter of each
 * product turns it into the failure type of that product, with the version, file and digests where the code has them.
 */
public final class MigrationException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** Fixed reason code describing why the migration run stopped. */
    private final MigrationCode code;
    /** The script number, or null. */
    private final @Nullable Long version;
    /** The script file, or null. */
    private final @Nullable String file;
    /** The digest the database holds, or null. */
    private final @Nullable String recordedDigest;
    /** The digest of the script as it is, or null. */
    private final @Nullable String expectedDigest;
    /** The other number the failure is about, or null. */
    private final @Nullable Long relatedVersion;

    /**
     * Creates a migration exception with a fixed reason code and message.
     *
     * @param code why the migration run stopped
     * @param message a safe message without SQL text or parameter values
     */
    public MigrationException(MigrationCode code, String message) {
        this(code, message, null, null, null, null, null);
    }

    /**
     * Creates a migration exception with a fixed reason code, message, and underlying cause.
     *
     * @param code why the migration run stopped
     * @param message a safe message without SQL text or parameter values
     * @param cause the underlying failure
     */
    public MigrationException(MigrationCode code, String message, Throwable cause) {
        this(code, message, null, null, null, null, cause);
    }

    MigrationException(MigrationCode code, String message, @Nullable Long version, @Nullable String file, @Nullable String recordedDigest,
            @Nullable String expectedDigest, @Nullable Throwable cause) {
        this(code, message, version, file, recordedDigest, expectedDigest, cause, null);
    }

    private MigrationException(MigrationCode code, String message, @Nullable Long version, @Nullable String file, @Nullable String recordedDigest,
            @Nullable String expectedDigest, @Nullable Throwable cause, @Nullable Long relatedVersion) {
        super(message, cause);
        this.relatedVersion = relatedVersion;
        this.code = code;
        this.version = version;
        this.file = file;
        this.recordedDigest = recordedDigest;
        this.expectedDigest = expectedDigest;
    }

    static MigrationException of(MigrationCode code, String message, long version, @Nullable String file) {
        return new MigrationException(code, message, version, file, null, null, null);
    }

    /** A failure of one script that is about a second number, {@link #relatedVersion}. */
    static MigrationException related(MigrationCode code, String message, long version, @Nullable String file, long relatedVersion) {
        return new MigrationException(code, message, version, file, null, null, null, relatedVersion);
    }

    /**
     * Returns why the migration run stopped.
     *
     * @return the migration failure code
     */
    public MigrationCode code() {
        return code;
    }

    /**
     * The number of the script the run stopped at.
     *
     * @return the version, empty when the failure is of no one script
     */
    public OptionalLong version() {
        return version == null ? OptionalLong.empty() : OptionalLong.of(version);
    }

    /**
     * The second number a failure is about: for {@link MigrationCode#GAP} the number that was expected, for {@link MigrationCode#OUT_OF_ORDER} the lowest number applied above
     * the script, for {@link MigrationCode#UPGRADE_PATH} the lowest version an upgrade starts from (whose {@link #version} is the highest applied one).
     *
     * @return the other number, empty for every other failure
     */
    public OptionalLong relatedVersion() {
        return relatedVersion == null ? OptionalLong.empty() : OptionalLong.of(relatedVersion);
    }

    /**
     * The file name of the script the run stopped at.
     *
     * @return the file name, empty when the failure names no file
     */
    public Optional<String> file() {
        return Optional.ofNullable(file);
    }

    /**
     * The digest the database holds for the script.
     *
     * @return the digest, empty unless the failure is about a changed script
     */
    public Optional<String> recordedDigest() {
        return Optional.ofNullable(recordedDigest);
    }

    /**
     * The digest of the script as it is now.
     *
     * @return the digest, empty unless the failure is about a changed script
     */
    public Optional<String> expectedDigest() {
        return Optional.ofNullable(expectedDigest);
    }
}
