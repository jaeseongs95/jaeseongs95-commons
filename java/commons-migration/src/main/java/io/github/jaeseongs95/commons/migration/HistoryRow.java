// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.time.Instant;
import java.util.Objects;

/**
 * One attempt as the history table holds it.
 *
 * @param version the number of the script
 * @param attempt the number of the attempt of that version, from 1
 * @param script the file name of the script
 * @param digest the recorded SHA-256 hex digest of the script
 * @param appliedAt when the attempt was made, with the digits the column kept
 * @param outcome how the attempt ended
 */
public record HistoryRow(long version, int attempt, String script, String digest, Instant appliedAt, Outcome outcome) {
    /** Refuses a missing part and drops the padding a fixed-width column may give the digest. */
    public HistoryRow {
        Objects.requireNonNull(script, "script");
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(appliedAt, "appliedAt");
        Objects.requireNonNull(outcome, "outcome");
        digest = digest.strip();
    }
}
