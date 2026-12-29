// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.io.Serial;

import lombok.Getter;

/**
 * A run of {@link HistoryMigrator} that stopped, with a {@link MigrationCode}. The message names a script file and its location, never SQL text or a value; the adapter of each
 * product turns it into the failure type of that product.
 */
public final class MigrationException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    @Getter
    private final MigrationCode code;

    public MigrationException(MigrationCode code, String message) {
        super(message);
        this.code = code;
    }

    public MigrationException(MigrationCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }
}
