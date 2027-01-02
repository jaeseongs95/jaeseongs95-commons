// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** The judgment of scripts against a history, which is a value: no database. */
class MigrationHistoryTest {
    private static final Instant T0 = Instant.parse("2026-11-05T10:00:00Z");
    private static final MigrationScript ONE = script(1, "one");
    private static final MigrationScript TWO = script(2, "two");
    private static final MigrationScript EDITED_TWO = script(2, "two -- edited");

    private static MigrationScript script(long version, String text) {
        return MigrationScript.of(version, "V" + version + "__x.sql", "SELECT 1; -- " + text);
    }

    private static HistoryRow row(MigrationScript script, int attempt, Outcome outcome) {
        return new HistoryRow(script.version(), attempt, script.file(), script.digest(), T0.plusSeconds(attempt), outcome);
    }

    private static MigrationHistory history(HistoryRow... rows) {
        return new MigrationHistory(List.of(rows));
    }

    private record Case(String name, MigrationHistory history, MigrationScript script, MigrationHistory.Verdict verdict) {
        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<Case> cases() {
        return Stream.of(
                new Case("never attempted", history(row(ONE, 1, Outcome.SUCCEEDED)), TWO, MigrationHistory.Verdict.PENDING),
                new Case("only failed attempts", history(row(TWO, 1, Outcome.FAILED), row(TWO, 2, Outcome.FAILED)), TWO, MigrationHistory.Verdict.FAILED_ONLY),
                new Case("applied", history(row(TWO, 1, Outcome.SUCCEEDED)), TWO, MigrationHistory.Verdict.INTACT),
                new Case("failed once, then applied", history(row(TWO, 1, Outcome.FAILED), row(TWO, 2, Outcome.SUCCEEDED)), TWO, MigrationHistory.Verdict.INTACT),
                new Case("the applied file was edited", history(row(TWO, 1, Outcome.SUCCEEDED)), EDITED_TWO, MigrationHistory.Verdict.CHANGED),
                new Case("failed only, edited since", history(row(TWO, 1, Outcome.FAILED)), EDITED_TWO, MigrationHistory.Verdict.FAILED_ONLY),
                new Case("applied, then a later attempt failed", history(row(TWO, 1, Outcome.SUCCEEDED), row(TWO, 2, Outcome.FAILED)), TWO,
                        MigrationHistory.Verdict.LATEST_FAILED));
    }

    // TODO-CASE the verdict of a script follows from the attempts of its version
    @ParameterizedTest
    @MethodSource("cases")
    void theVerdictFollowsFromTheAttemptsOfTheVersion(Case c) {
        assertEquals(c.verdict(), c.history().verdictOf(c.script(), List.of()));
    }

    // TODO-CASE the next attempt of a version is the highest recorded one plus one
    @Test
    void theNextAttemptIsTheHighestPlusOne() {
        MigrationHistory history = history(row(ONE, 1, Outcome.SUCCEEDED), row(TWO, 1, Outcome.FAILED), row(TWO, 3, Outcome.FAILED));
        assertEquals(4, history.nextAttemptOf(2));
        assertEquals(2, history.nextAttemptOf(1));
        assertEquals(1, history.nextAttemptOf(3));
        assertEquals(2, history.attemptsOf(2).size());
        assertEquals(1, history.highestApplied());
    }

    // TODO-CASE only the exact earlier text of a script is accepted, by version, file name and digest
    @Test
    void onlyTheExactEarlierTextIsAccepted() {
        AcceptedDigest earlier = new AcceptedDigest(2, TWO.file(), TWO.digest(), false);
        MigrationHistory applied = history(row(TWO, 1, Outcome.SUCCEEDED));
        assertEquals(MigrationHistory.Verdict.INTACT, applied.verdictOf(EDITED_TWO, List.of(earlier)));
        for (AcceptedDigest other : List.of(new AcceptedDigest(3, TWO.file(), TWO.digest(), false),
                new AcceptedDigest(2, "V2__other.sql", TWO.digest(), false), new AcceptedDigest(2, TWO.file(), "0".repeat(64), false))) {
            assertEquals(MigrationHistory.Verdict.CHANGED, applied.verdictOf(EDITED_TWO, List.of(other)), other.toString());
        }
        assertThrows(IllegalArgumentException.class, () -> new AcceptedDigest(2, TWO.file(), "ABC", false));
        assertThrows(IllegalArgumentException.class, () -> new AcceptedDigest(0, TWO.file(), TWO.digest(), false));
    }

    private static MigrationException refusal(MigrationHistory history, MigrationScript... scripts) {
        return assertThrows(MigrationException.class, () -> history.requireApplicable(List.of(scripts), List.of()));
    }

    // TODO-CASE a history a run must not go on from is refused with the version, file and digests of the reason
    @Test
    void aRefusalNamesTheScriptAndTheDigests() {
        MigrationException changed = refusal(history(row(ONE, 1, Outcome.SUCCEEDED), row(TWO, 1, Outcome.SUCCEEDED)), ONE, EDITED_TWO);
        assertEquals(MigrationCode.CHANGED, changed.code());
        assertEquals(2, changed.version().orElseThrow());
        assertEquals(TWO.file(), changed.file().orElseThrow());
        assertEquals(TWO.digest(), changed.recordedDigest().orElseThrow());
        assertEquals(EDITED_TWO.digest(), changed.expectedDigest().orElseThrow());

        MigrationException missing = refusal(history(row(ONE, 1, Outcome.SUCCEEDED), row(TWO, 1, Outcome.FAILED)), ONE);
        assertEquals(MigrationCode.MISSING, missing.code(), "an attempt without a script, failed or not");
        assertEquals(2, missing.version().orElseThrow());

        assertEquals(MigrationCode.OUT_OF_ORDER, refusal(history(row(TWO, 1, Outcome.SUCCEEDED)), ONE, TWO).code());
        assertEquals(MigrationCode.RECORDED_FAILED, refusal(history(row(ONE, 1, Outcome.SUCCEEDED), row(ONE, 2, Outcome.FAILED)), ONE).code());
        assertEquals(MigrationCode.GAP, refusal(history(), TWO).code());
    }

    // TODO-CASE a database that lacks a script or whose attempts all failed is not up to date
    @Test
    void aLackingOrFailedScriptIsNotUpToDate() {
        history(row(ONE, 1, Outcome.SUCCEEDED)).requireApplicable(List.of(ONE, TWO), List.of());
        assertEquals(MigrationCode.PENDING, assertThrows(MigrationException.class,
                () -> history(row(ONE, 1, Outcome.SUCCEEDED)).requireUpToDate(List.of(ONE, TWO), List.of())).code());
        assertEquals(MigrationCode.RECORDED_FAILED, assertThrows(MigrationException.class,
                () -> history(row(ONE, 1, Outcome.FAILED)).requireUpToDate(List.of(ONE), List.of())).code());
    }

    // TODO-CASE the digest of a fixed-width column is compared without its padding
    @Test
    void thePaddingOfADigestIsNotPartOfIt() {
        HistoryRow padded = new HistoryRow(1, 1, ONE.file(), ONE.digest() + "  ", T0, Outcome.SUCCEEDED);
        assertTrue(history(padded).verdictOf(ONE, List.of()) == MigrationHistory.Verdict.INTACT);
        assertFalse(padded.digest().endsWith(" "));
    }
}
