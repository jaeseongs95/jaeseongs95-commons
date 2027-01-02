// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.time.Instant;

import io.github.jaeseongs95.commons.database.syntax.SqlTarget;

/**
 * The attempt an {@link AttemptBody} runs in.
 *
 * @param script the script being applied
 * @param number the number of this attempt of the version, from 1
 * @param appliedAt the time of the attempt, the same as the {@code applied_at} of its history row
 * @param dialect the database the statements are for, with the column type overrides
 */
public record Attempt(MigrationScript script, int number, Instant appliedAt, SqlTarget dialect) {
}
