// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.test.report;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * How much of the code the tests executed: the lines and the branches that there are and those that ran. The numbers are kept as they were counted, never as a
 * percentage, so that they add up again.
 *
 * @param lines the lines
 * @param branches the branches
 */
public record Coverage(Part lines, Part branches) {

    /**
     * A coverage.
     *
     * @throws NullPointerException when a part is {@code null}
     */
    public Coverage {
        Objects.requireNonNull(lines, "lines");
        Objects.requireNonNull(branches, "branches");
    }

    /**
     * How many there are and how many of them ran.
     *
     * @param total how many there are
     * @param covered how many of them ran
     */
    public record Part(long total, long covered) {

        private static final BigInteger HUNDRED = BigInteger.valueOf(100);

        /**
         * A count.
         *
         * @throws IllegalArgumentException when {@code covered} is negative or more than {@code total}
         */
        public Part {
            if (covered < 0 || covered > total) {
                throw new IllegalArgumentException("covered " + covered + " of " + total);
            }
        }

        /**
         * Whether at least a share of them ran, by the counted numbers. Where there is nothing to run, nothing is missing.
         *
         * @param percent the share of 100
         * @return {@code true} if it is reached
         */
        public boolean reaches(int percent) {
            return BigInteger.valueOf(covered).multiply(HUNDRED).compareTo(BigInteger.valueOf(total).multiply(BigInteger.valueOf(percent))) >= 0;
        }

        /**
         * The percentage that ran with one decimal, rounded down so that 79.96 never reads as 80.
         *
         * @return the percentage, {@code null} where there is nothing to run
         */
        public @Nullable BigDecimal percent() {
            return total == 0 ? null : BigDecimal.valueOf(covered).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total), 1, RoundingMode.DOWN);
        }
    }
}
