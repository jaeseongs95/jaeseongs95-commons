// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * The oldest database a release upgrades from: {@code minimumVersion} is the schema version of {@code minimumRelease}. A database that has data and is older is refused before
 * anything is changed, so that it is upgraded through that release first. A caller asks this with {@link HistoryMigrator#readHistory} before {@link HistoryMigrator#migrate}.
 *
 * <p>The check is made only when the scripts of the run go beyond {@code minimumVersion}: a run of the scripts of an earlier release applies nothing of the newer one. A database
 * with no version applied is a new installation. A database below the minimum that holds no data has nothing an upgrade could carry wrongly, and cannot be told from a new
 * installation that another runner is migrating at this moment.
 *
 * @param minimumVersion the schema version of the release
 * @param minimumRelease the name of the release, as a message writes it
 * @param requireReleaseMark whether a database at the minimum also has to hold the mark that release leaves in the history: a successful row whose script is
 *     {@link #markScript} with the digest of the script of {@code minimumVersion}
 */
public record UpgradeFloor(long minimumVersion, String minimumRelease, boolean requireReleaseMark) {
    /**
     * Refuses a floor without a version or a release.
     *
     * @throws IllegalArgumentException if {@code minimumVersion < 1} or {@code minimumRelease} is blank
     * @throws NullPointerException if {@code minimumRelease} is {@code null}
     */
    public UpgradeFloor {
        Objects.requireNonNull(minimumRelease, "minimumRelease");
        if (minimumVersion < 1 || minimumRelease.isBlank()) {
            throw new IllegalArgumentException("An upgrade floor needs a schema version from 1 and a release.");
        }
    }

    /**
     * A floor whose release marks the history.
     *
     * @param minimumVersion the schema version of the release
     * @param minimumRelease the name of the release
     * @return the floor
     */
    public static UpgradeFloor of(long minimumVersion, String minimumRelease) {
        return new UpgradeFloor(minimumVersion, minimumRelease, true);
    }

    /**
     * Whether a run of these scripts goes beyond the floor. A run that does not is not checked, and need not read the history for it.
     *
     * @param scripts the scripts of the run
     * @return {@code true} when one of them has a number above {@link #minimumVersion}
     */
    public boolean guards(List<MigrationScript> scripts) {
        return scripts.stream().anyMatch(script -> script.version() > minimumVersion);
    }

    /**
     * Passes when a run of these scripts may go on from the database whose history this is.
     *
     * @param history the history of the database
     * @param scripts the scripts of the run
     * @param holdsData whether the database holds data; asked only for a database below the floor
     * @throws MigrationException {@link MigrationCode#UPGRADE_PATH}, with the highest applied version and, as the related version, {@link #minimumVersion}
     */
    public void require(MigrationHistory history, List<MigrationScript> scripts, BooleanSupplier holdsData) {
        Objects.requireNonNull(history, "history");
        Objects.requireNonNull(holdsData, "holdsData");
        if (!guards(scripts)) {
            return;
        }
        long applied = history.highestApplied();
        if (applied == 0 || startsHere(history, scripts) || !holdsData.getAsBoolean()) {
            return;
        }
        throw MigrationException.related(MigrationCode.UPGRADE_PATH, "The database (" + history.location() + ") is at version " + applied + ", older than " + minimumRelease
                + " (version " + minimumVersion + "): upgrade through " + minimumRelease + " first. Nothing was applied.", applied, null, minimumVersion);
    }

    /**
     * The script name of the row that the run of {@link #minimumRelease} leaves as its mark.
     *
     * @return {@code release-line:} and the release
     */
    public String markScript() {
        return "release-line:" + minimumRelease;
    }

    /** Whether the database is a start of this floor: beyond the minimum it was upgraded already, at it the mark has to be there when one is asked. */
    private boolean startsHere(MigrationHistory history, List<MigrationScript> scripts) {
        long applied = history.highestApplied();
        if (applied != minimumVersion) {
            return applied > minimumVersion;
        }
        return !requireReleaseMark || scripts.stream().filter(script -> script.version() == minimumVersion)
                .anyMatch(script -> history.attemptsOf(minimumVersion).stream().anyMatch(row -> row.outcome() == Outcome.SUCCEEDED
                        && row.script().equals(markScript()) && row.digest().equals(script.digest())));
    }
}
