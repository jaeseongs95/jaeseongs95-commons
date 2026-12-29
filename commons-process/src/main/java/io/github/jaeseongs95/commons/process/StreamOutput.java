// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.process;

import java.util.Objects;

/**
 * What is kept in memory of one output stream of a program run: the first bytes ({@code head}) and the last bytes ({@code tail}), as UTF-8 text (malformed bytes are
 * replaced). The whole output is in the run's log file, up to its limit.
 *
 * <p>When nothing was left out, {@code head} is the whole output and {@code tail} is empty; the two are never decoded apart in that case, so a character is not cut where they meet.
 * When something was left out ({@code omittedBytes} is more than 0), {@code head} and {@code tail} are the two ends and the middle is only in the log file.
 *
 * @param head the first bytes (the whole output when {@code omittedBytes} is 0)
 * @param tail the last bytes; empty when nothing was left out
 * @param totalBytes how many bytes the program wrote to this stream
 * @param omittedBytes how many bytes are in neither {@code head} nor {@code tail}
 * @param logTruncated whether the log file stopped taking this stream's bytes at its limit (the program was not stopped for it; the bytes after the limit are only in {@code tail})
 */
public record StreamOutput(String head, String tail, long totalBytes, long omittedBytes, boolean logTruncated) {
    /** A stream that was never written to, or that belongs to a run that was not started. */
    public static final StreamOutput EMPTY = new StreamOutput("", "", 0, 0, false);

    /**
     * Validates non-null text fields and consistent byte counts.
     *
     * @throws NullPointerException when {@code head} or {@code tail} is null
     * @throws IllegalArgumentException when {@code omittedBytes} is negative or greater than {@code totalBytes}
     */
    public StreamOutput {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(tail, "tail");
        // a negative total is refused too: no omitted count, negative or not, fits under it
        if (omittedBytes < 0 || omittedBytes > totalBytes) {
            throw new IllegalArgumentException("The byte counts of an output are inconsistent: total " + totalBytes + ", omitted " + omittedBytes);
        }
    }

    /**
     * Whether some of the output is in neither end kept in memory.
     *
     * @return {@code true} if {@code omittedBytes > 0}
     */
    public boolean omitted() {
        return omittedBytes > 0;
    }
}
