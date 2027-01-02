// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What a history table says, as a value: the rows of every attempt, and the one judgment of the scripts against them. A run and a check ({@link HistoryMigrator#verify}) both ask
 * this value, so they cannot judge the same history differently.
 *
 * @param rows every attempt
 */
public record MigrationHistory(List<HistoryRow> rows) {
    /** What the history says about one script. */
    public enum Verdict {
        /** The version was never attempted. */
        PENDING,
        /** The version was attempted but never succeeded; a run makes the next attempt. */
        FAILED_ONLY,
        /** The version succeeded with a digest that is neither the script's nor an accepted one. */
        CHANGED,
        /** The version succeeded, and the latest attempt of it failed. */
        LATEST_FAILED,
        /** Applied with an accepted digest, and the latest attempt is a success. */
        INTACT
    }

    /** Copies the rows. */
    public MigrationHistory {
        rows = List.copyOf(rows);
    }

    /**
     * The attempts of one version, by attempt number.
     *
     * @param version the script number
     * @return its rows
     */
    public List<HistoryRow> attemptsOf(long version) {
        return rows.stream().filter(row -> row.version() == version).sorted(Comparator.comparingInt(HistoryRow::attempt)).toList();
    }

    /**
     * The number of the next attempt of a version: the highest recorded plus one, 1 for a version never attempted.
     *
     * @param version the script number
     * @return the attempt number
     */
    public int nextAttemptOf(long version) {
        return rows.stream().filter(row -> row.version() == version).mapToInt(HistoryRow::attempt).max().orElse(0) + 1;
    }

    /**
     * The highest version that an attempt applied.
     *
     * @return the version, 0 when none was applied
     */
    public long highestApplied() {
        return rows.stream().filter(row -> row.outcome() == Outcome.SUCCEEDED).mapToLong(HistoryRow::version).max().orElse(0);
    }

    /**
     * The judgment of {@code script} against the attempts of its version. Every successful row has to have an accepted digest.
     *
     * @param script the script
     * @param accepted earlier texts that are accepted
     * @return the verdict
     */
    public Verdict verdictOf(MigrationScript script, List<AcceptedDigest> accepted) {
        List<HistoryRow> attempts = attemptsOf(script.version());
        if (attempts.isEmpty()) {
            return Verdict.PENDING;
        }
        List<HistoryRow> successes = attempts.stream().filter(row -> row.outcome() == Outcome.SUCCEEDED).toList();
        if (successes.isEmpty()) {
            return Verdict.FAILED_ONLY;
        }
        if (successes.stream().anyMatch(row -> !accepts(script, accepted, row.digest()))) {
            return Verdict.CHANGED;
        }
        return attempts.getLast().outcome() == Outcome.FAILED ? Verdict.LATEST_FAILED : Verdict.INTACT;
    }

    /** Whether a success with an accepted digest is recorded for the script. */
    boolean applied(MigrationScript script, List<AcceptedDigest> accepted) {
        return attemptsOf(script.version()).stream().anyMatch(row -> row.outcome() == Outcome.SUCCEEDED && accepts(script, accepted, row.digest()));
    }

    private static boolean accepts(MigrationScript script, List<AcceptedDigest> accepted, String recorded) {
        return script.digest().equals(recorded) || accepted.stream().anyMatch(earlier -> earlier.accepts(script, recorded));
    }

    /**
     * Refuses a history that a run must not go on from: the scripts are not numbered 1, 2, 3 ... ({@link MigrationCode#GAP}); a row, succeeded or not, has no script
     * ({@link MigrationCode#MISSING}); an applied script is not the one that was applied ({@link MigrationCode#CHANGED}); the latest attempt of an applied version failed
     * ({@link MigrationCode#RECORDED_FAILED}); or a script that is not applied lies below an applied one ({@link MigrationCode#OUT_OF_ORDER}).
     *
     * @param scripts all scripts
     * @param accepted earlier texts that are accepted
     * @throws MigrationException for the first of these
     */
    public void requireApplicable(List<MigrationScript> scripts, List<AcceptedDigest> accepted) {
        List<MigrationScript> ordered = scripts.stream().sorted(Comparator.comparingLong(MigrationScript::version)).toList();
        long expected = 1;
        for (MigrationScript script : ordered) {
            if (script.version() != expected) {
                throw MigrationException.of(MigrationCode.GAP, "The scripts are not numbered one after the other: the number " + expected + " is expected next and "
                        + script.file() + " has " + script.version() + ".", script.version(), script.file());
            }
            expected++;
        }
        Map<Long, MigrationScript> byVersion = ordered.stream().collect(Collectors.toMap(MigrationScript::version, Function.identity()));
        for (HistoryRow row : rows) {
            if (!byVersion.containsKey(row.version())) {
                throw MigrationException.of(MigrationCode.MISSING, "The database has an attempt of " + row.script() + ", which this version has no script for.",
                        row.version(), row.script());
            }
        }
        long highest = highestApplied();
        for (MigrationScript script : ordered) {
            switch (verdictOf(script, accepted)) {
                case CHANGED -> throw changed(script, accepted);
                case LATEST_FAILED -> throw recordedFailed(script);
                case PENDING, FAILED_ONLY -> {
                    if (script.version() < highest) {
                        throw MigrationException.of(MigrationCode.OUT_OF_ORDER, "The script " + script.file() + " has a number below the highest one applied, " + highest + ".",
                                script.version(), script.file());
                    }
                }
                case INTACT -> {
                }
            }
        }
    }

    /**
     * Refuses what {@link #requireApplicable} refuses, and a history that lacks a script: never attempted ({@link MigrationCode#PENDING}) or only failed
     * ({@link MigrationCode#RECORDED_FAILED}).
     *
     * @param scripts all scripts
     * @param accepted earlier texts that are accepted
     * @throws MigrationException when the database is not up to date
     */
    public void requireUpToDate(List<MigrationScript> scripts, List<AcceptedDigest> accepted) {
        requireApplicable(scripts, accepted);
        for (MigrationScript script : scripts.stream().sorted(Comparator.comparingLong(MigrationScript::version)).toList()) {
            Verdict verdict = verdictOf(script, accepted);
            if (verdict == Verdict.PENDING) {
                throw MigrationException.of(MigrationCode.PENDING, "The script " + script.file() + " is not applied yet.", script.version(), script.file());
            }
            if (verdict == Verdict.FAILED_ONLY) {
                throw recordedFailed(script);
            }
        }
    }

    private MigrationException changed(MigrationScript script, List<AcceptedDigest> accepted) {
        String recorded = attemptsOf(script.version()).stream().filter(row -> row.outcome() == Outcome.SUCCEEDED && !accepts(script, accepted, row.digest()))
                .map(HistoryRow::digest).findFirst().orElseThrow();
        return new MigrationException(MigrationCode.CHANGED, "The script " + script.file() + " is not the one that was applied: its digest differs from the history.",
                script.version(), script.file(), recorded, script.digest(), null);
    }

    private static MigrationException recordedFailed(MigrationScript script) {
        return MigrationException.of(MigrationCode.RECORDED_FAILED, "The latest attempt of " + script.file() + " is recorded as failed.", script.version(), script.file());
    }
}
