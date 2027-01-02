// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import java.time.Duration;
import java.util.Objects;

import jakarta.validation.constraints.Min;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * How many {@link GuardedWrite} transactions of this process may hold a connection at once, how long a call waits for its turn, and optionally which
 * {@code PlatformTransactionManager} bean manages the guarded resource. The application binds these settings and registers a bean of this record; {@link EnableGuardedWrites} needs
 * one.
 *
 * @param permits the number of guarded transactions that may borrow a connection at the same time. One is enough when they serialize on the same database lock row; a larger number
 *     lets more of them wait in the database on pooled connections.
 * @param maxWait how long a call waits for its turn before it fails; positive
 * @param transactionManagerBeanName optional bean name of the transaction manager governing the guarded resource; blank values are normalized to {@code null} (meaning
 *     auto-resolve a unique {@code PlatformTransactionManager}, falling back to {@code "transactionManager"})
 */
public record GuardedWriteProperties(@Min(1) int permits, Duration maxWait, @Nullable String transactionManagerBeanName) {
    /**
     * Validates the settings and normalizes a blank transaction manager bean name to {@code null}.
     *
     * @throws NullPointerException when {@code maxWait} is not given
     * @throws IllegalArgumentException when {@code permits} is below one or {@code maxWait} is not positive
     */
    @ConstructorBinding
    public GuardedWriteProperties {
        if (permits < 1) {
            throw new IllegalArgumentException("permits must be at least 1: " + permits);
        }
        Objects.requireNonNull(maxWait, "maxWait");
        if (!maxWait.isPositive()) {
            throw new IllegalArgumentException("maxWait must be positive: " + maxWait);
        }
        if (transactionManagerBeanName != null) {
            String stripped = transactionManagerBeanName.strip();
            transactionManagerBeanName = stripped.isEmpty() ? null : stripped;
        }
    }

    /**
     * Creates settings with automatic transaction manager resolution.
     *
     * @param permits the number of guarded transactions allowed to borrow a connection at once
     * @param maxWait how long a call waits for its turn
     * @throws NullPointerException when {@code maxWait} is not given
     * @throws IllegalArgumentException when {@code permits} is below one or {@code maxWait} is not positive
     */
    public GuardedWriteProperties(int permits, Duration maxWait) {
        this(permits, maxWait, null);
    }
}
