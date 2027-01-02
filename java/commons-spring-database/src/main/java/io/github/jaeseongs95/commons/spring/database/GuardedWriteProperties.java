// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.spring.database;

import jakarta.validation.constraints.Min;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * Configures how many {@link GuardedWrite} transactions of this process may hold a connection at
 * once, and optionally which {@code PlatformTransactionManager} bean manages the guarded resource.
 * The application binds these settings and registers a bean of this record; without one,
 * {@link GuardedWriteAdmission} allows one concurrent turn and resolves the transaction manager
 * automatically.
 *
 * @param permits the number of guarded transactions that may borrow a connection at the same time.
 *     One is enough when they serialize on the same database lock row; a larger number lets more
 *     of them wait in the database on pooled connections.
 * @param transactionManagerBeanName optional bean name of the transaction manager governing the
 *     guarded resource; blank values are normalized to {@code null} (meaning auto-resolve a unique
 *     {@code PlatformTransactionManager}, falling back to {@code "transactionManager"})
 */
public record GuardedWriteProperties(@Min(1) int permits, @Nullable String transactionManagerBeanName) {
    /**
     * Validates that at least one permit is configured and normalizes a blank transaction manager
     * bean name to {@code null}.
     *
     * @throws IllegalArgumentException when {@code permits} is below one
     */
    @ConstructorBinding
    public GuardedWriteProperties {
        if (permits < 1) {
            throw new IllegalArgumentException("permits must be at least 1: " + permits);
        }
        if (transactionManagerBeanName != null) {
            String stripped = transactionManagerBeanName.strip();
            transactionManagerBeanName = stripped.isEmpty() ? null : stripped;
        }
    }

    /**
     * Creates properties with the specified permit count and automatic transaction manager
     * resolution.
     *
     * @param permits the number of guarded transactions allowed to borrow a connection at once
     * @throws IllegalArgumentException when {@code permits} is below one
     */
    public GuardedWriteProperties(int permits) {
        this(permits, null);
    }
}
