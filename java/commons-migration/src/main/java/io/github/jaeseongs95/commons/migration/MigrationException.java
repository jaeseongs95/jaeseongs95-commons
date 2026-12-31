// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.io.Serial;

/**
 * A run of {@link HistoryMigrator} that stopped, with a {@link MigrationCode}. The message names a script file and its location, never SQL text or a value; the adapter of each
 * product turns it into the failure type of that product.
 */
public final class MigrationException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    /** Fixed reason code describing why the migration run stopped. */
    private final MigrationCode code;

    /**
     * Creates a migration exception with a fixed reason code and message.
     *
     * @param code why the migration run stopped
     * @param message a safe message without SQL text or parameter values
     */
    public MigrationException(MigrationCode code, String message) {
        super(message);
        this.code = code;
    }

    /**
     * Creates a migration exception with a fixed reason code, message, and underlying cause.
     *
     * @param code why the migration run stopped
     * @param message a safe message without SQL text or parameter values
     * @param cause the underlying failure
     */
    public MigrationException(MigrationCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    /**
     * Returns why the migration run stopped.
     *
     * @return the migration failure code
     */
    public MigrationCode code() {
        return code;
    }
}
