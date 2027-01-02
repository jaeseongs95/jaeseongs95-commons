// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Objects;
import java.util.function.IntUnaryOperator;

/** Work that takes rows away in batches, each in a transaction of its own, until a batch is not full or a limit of batches is reached. */
public final class Batches {

    private Batches() {
    }

    /**
     * What one run did.
     *
     * @param batches how many batches ran
     * @param capped whether it stopped at the limit of batches with its last batch full, so rows may be left
     */
    public record Run(int batches, boolean capped) {
    }

    /**
     * Runs the batches. What a batch throws ends the run and reaches the caller; the batches before it stay done. The rows that a run may take must not grow while it runs,
     * which the caller sees to (a cutoff taken once), or the limit of batches is what ends it.
     *
     * @param batchSize the most rows of one batch
     * @param maxBatches the most batches of the run
     * @param deleteBatch takes away at most the given number of rows and returns how many it took
     * @return what the run did
     * @throws IllegalArgumentException when {@code batchSize} or {@code maxBatches} is less than 1
     * @throws IllegalStateException when a batch returns a negative number, which tells nothing about what is left
     * @throws NullPointerException when {@code deleteBatch} is {@code null}
     */
    public static Run drain(int batchSize, int maxBatches, IntUnaryOperator deleteBatch) {
        Objects.requireNonNull(deleteBatch, "deleteBatch");
        if (batchSize < 1 || maxBatches < 1) {
            throw new IllegalArgumentException("batchSize and maxBatches must be at least 1");
        }
        for (int batch = 1; batch <= maxBatches; batch++) {
            int taken = deleteBatch.applyAsInt(batchSize);
            if (taken < 0) {
                throw new IllegalStateException("a batch returned a negative number of rows: " + taken);
            }
            if (taken < batchSize) {
                return new Run(batch, false);
            }
        }
        return new Run(maxBatches, true);
    }
}
