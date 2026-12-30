// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring;

import jakarta.validation.constraints.Min;

/**
 * How many {@link GuardedWrite} transactions of this process may hold a connection at once. The application binds the number from a setting of its own and makes a bean of this
 * record; without one, {@link GuardedWriteAdmission} gives one turn.
 *
 * @param permits the number of such transactions that may have borrowed a connection at the same time. One is enough: they read the same guard row for update and so run one
 *     after another in the database whatever this number is; a larger number only lets more of them wait there on a pooled connection. A test that holds one of them on a row
 *     and watches another queue behind it in the database sets two.
 */
public record GuardedWriteProperties(@Min(1) int permits) {
    /**
     * Validates that at least one permit is configured.
     *
     * @throws IllegalArgumentException when {@code permits} is below one: no turn would ever be given
     */
    public GuardedWriteProperties {
        if (permits < 1) {
            throw new IllegalArgumentException("permits must be at least 1: " + permits);
        }
    }
}
