// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

/**
 * Why a {@link MigrationException} stopped a run. The meaning is the same in every product that applies migrations; an adapter turns it into the code of its own failure type
 * (an exhaustive {@code switch}, so a constant added here is a compile error there until it is mapped).
 */
public enum MigrationCode {
    /** A script that was applied is not the file it was: its digest differs from the history. Nothing was applied by the run. */
    CHANGED,
    /** The history has applied a number whose script is not in the jar. */
    MISSING,
    /** A script that is not applied has a number below the highest applied one. */
    OUT_OF_ORDER,
    /** The numbers of the scripts are not 1, 2, 3 ... one after the other: a number is left out. */
    GAP,
    /**
     * A script that stopped part way, on a database whose DDL commits at once, is not the file it was: the statements already done cannot be matched with the new text. Nothing was
     * applied by the run.
     */
    PARTIAL_CHANGED,
    /** A script failed, another runner failed on the same number, or the runner could not read what it needs from the database. */
    FAILED,
    /** A script is not applied yet (a check that changes nothing). */
    PENDING,
    /** The latest attempt of a version is recorded as failed. */
    RECORDED_FAILED,
    /** The answer to a commit was lost and the history does not show the success: whether the script was applied is not known. */
    COMMIT_OUTCOME_UNKNOWN,
    /** Two scripts have the same number. */
    DUPLICATE_VERSION,
    /** A file in the folder of the scripts has no script name. */
    FILE_NAME,
    /**
     * On a database whose DDL commits at once: another runner held the run lock longer than the database waits for a lock, or moved the statement count of the same script at the same
     * moment. Nothing is recorded for a runner that did not get the lock.
     */
    CONCURRENT_RUNNER,
    /** The database holds data of a version older than the oldest one an upgrade can start from; an upgrade through that version comes first. Nothing was applied. */
    UPGRADE_PATH
}
