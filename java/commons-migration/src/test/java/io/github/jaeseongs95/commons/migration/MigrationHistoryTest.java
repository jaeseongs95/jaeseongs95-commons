// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/** The judgment of scripts against a history, which is a value: no database. */
@VeridgerKind("MIG")
class MigrationHistoryTest {
    private static final Instant T0 = Instant.parse("2026-11-05T10:00:00Z");
    private static final MigrationScript ONE = script(1, "one");
    private static final MigrationScript TWO = script(2, "two");
    private static final MigrationScript EDITED_TWO = script(2, "two -- edited");

    private static MigrationScript script(long version, @Untainted String text) {
        return MigrationScript.of(version, "V" + version + "__x.sql", "SELECT 1; -- " + text);
    }

    private static HistoryRow row(MigrationScript script, int attempt, Outcome outcome) {
        return new HistoryRow(script.version(), attempt, script.file(), script.digest(), T0.plusSeconds(attempt), outcome);
    }

    private static final String LOCATION = "db/judged";

    private static MigrationHistory history(HistoryRow... rows) {
        return new MigrationHistory(LOCATION, List.of(rows));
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
                new Case("failed with the old text, applied, then the file was edited",
                        history(row(script(2, "old"), 1, Outcome.FAILED), row(TWO, 2, Outcome.SUCCEEDED)), EDITED_TWO, MigrationHistory.Verdict.CHANGED),
                new Case("applied, then a later attempt failed", history(row(TWO, 1, Outcome.SUCCEEDED), row(TWO, 2, Outcome.FAILED)), TWO,
                        MigrationHistory.Verdict.LATEST_FAILED));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-MIG-0021")
    @MethodSource("cases")
    void theVerdictFollowsFromTheAttemptsOfTheVersion(Case c) {
        assertEquals(c.verdict(), c.history().verdictOf(c.script(), List.of()));
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0022")
    void theNextAttemptIsTheHighestPlusOne() {
        MigrationHistory history = history(row(ONE, 1, Outcome.SUCCEEDED), row(TWO, 1, Outcome.FAILED), row(TWO, 3, Outcome.FAILED));
        assertEquals(4, history.nextAttemptOf(2));
        assertEquals(2, history.nextAttemptOf(1));
        assertEquals(1, history.nextAttemptOf(3));
        assertEquals(2, history.attemptsOf(2).size());
        assertEquals(1, history.highestApplied());
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0023")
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

    @Test
    @VeridgerCase("CF-TC-MIG-0024")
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
        assertEquals(TWO.file(), missing.file().orElseThrow());

        assertEquals(MigrationCode.OUT_OF_ORDER, refusal(history(row(TWO, 1, Outcome.SUCCEEDED)), ONE, TWO).code());
        assertEquals(MigrationCode.RECORDED_FAILED, refusal(history(row(ONE, 1, Outcome.SUCCEEDED), row(ONE, 2, Outcome.FAILED)), ONE).code());
        assertEquals(MigrationCode.GAP, refusal(history(), TWO).code());
    }

    // TODO-CASE every refusal names the history it judged
    @Test
    void everyRefusalNamesTheHistory() {
        MigrationScript three = script(3, "three");
        for (MigrationException refused : List.of(
                refusal(history(), TWO),
                refusal(history(row(TWO, 1, Outcome.FAILED)), ONE),
                refusal(history(row(ONE, 1, Outcome.SUCCEEDED), row(TWO, 1, Outcome.SUCCEEDED)), ONE, EDITED_TWO),
                refusal(history(row(ONE, 1, Outcome.SUCCEEDED), row(ONE, 2, Outcome.FAILED)), ONE),
                refusal(history(row(TWO, 1, Outcome.SUCCEEDED)), ONE, TWO),
                assertThrows(MigrationException.class, () -> history().requireUpToDate(List.of(ONE, TWO, three), List.of())))) {
            assertTrue(refused.getMessage().contains(LOCATION), refused.code() + ": " + refused.getMessage());
        }
    }

    // TODO-CASE a gap names the number expected and an order refusal the lowest number applied above
    @Test
    void theSecondNumberOfAGapAndOfAnOrderRefusalIsGiven() {
        MigrationScript three = script(3, "three");
        MigrationScript four = script(4, "four");

        MigrationException gap = refusal(history(), ONE, three);
        assertEquals(MigrationCode.GAP, gap.code());
        assertEquals(3, gap.version().orElseThrow());
        assertEquals(2, gap.relatedVersion().orElseThrow());

        MigrationException order = refusal(history(row(ONE, 1, Outcome.SUCCEEDED), row(three, 1, Outcome.SUCCEEDED), row(four, 1, Outcome.SUCCEEDED)), ONE, TWO,
                three, four);
        assertEquals(MigrationCode.OUT_OF_ORDER, order.code());
        assertEquals(2, order.version().orElseThrow());
        assertEquals(TWO.file(), order.file().orElseThrow());
        assertEquals(3, order.relatedVersion().orElseThrow());

        assertTrue(refusal(history(row(TWO, 1, Outcome.FAILED)), ONE).relatedVersion().isEmpty());
    }

    // TODO-CASE a check reports a script that lacks below an applied one as pending, failed or changed, not as out of order
    @Test
    void aCheckAsksNoOrderAndTakesTheFirstScriptThatIsNotIntact() {
        MigrationScript three = script(3, "three");
        List<MigrationScript> scripts = List.of(ONE, TWO, three);
        assertEquals(MigrationCode.PENDING, upToDate(history(row(ONE, 1, Outcome.SUCCEEDED), row(three, 1, Outcome.SUCCEEDED)), scripts).code());
        assertEquals(MigrationCode.RECORDED_FAILED,
                upToDate(history(row(ONE, 1, Outcome.SUCCEEDED), row(TWO, 1, Outcome.FAILED), row(three, 1, Outcome.SUCCEEDED)), scripts).code());
        MigrationException first = upToDate(history(row(TWO, 1, Outcome.SUCCEEDED)), List.of(ONE, EDITED_TWO, three));
        assertEquals(MigrationCode.PENDING, first.code(), "the lowest number is told first");
        assertEquals(1, first.version().orElseThrow());
    }

    private static MigrationException upToDate(MigrationHistory history, List<MigrationScript> scripts) {
        return assertThrows(MigrationException.class, () -> history.requireUpToDate(scripts, List.of()));
    }

    // TODO-CASE the scripts without a success of an accepted text are pending, in number order
    @Test
    void thePendingScriptsAreThoseWithoutASuccess() {
        MigrationScript three = script(3, "three");
        MigrationHistory history = history(row(ONE, 1, Outcome.SUCCEEDED), row(TWO, 1, Outcome.FAILED));
        assertEquals(List.of(TWO, three), history.pending(List.of(three, TWO, ONE), List.of()));

        assertTrue(history(row(TWO, 1, Outcome.FAILED), row(TWO, 2, Outcome.SUCCEEDED)).applied(TWO, List.of()));
        assertFalse(history(row(TWO, 1, Outcome.SUCCEEDED)).applied(EDITED_TWO, List.of()), "another digest");
        assertTrue(history(row(TWO, 1, Outcome.SUCCEEDED)).applied(EDITED_TWO, List.of(new AcceptedDigest(2, TWO.file(), TWO.digest(), false))));
        assertFalse(history(row(TWO, 1, Outcome.FAILED)).applied(TWO, List.of()), "only a failure");
        assertFalse(history().applied(TWO, List.of()));
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0025")
    void aLackingOrFailedScriptIsNotUpToDate() {
        history(row(ONE, 1, Outcome.SUCCEEDED)).requireApplicable(List.of(ONE, TWO), List.of());
        assertEquals(MigrationCode.PENDING, assertThrows(MigrationException.class,
                () -> history(row(ONE, 1, Outcome.SUCCEEDED)).requireUpToDate(List.of(ONE, TWO), List.of())).code());
        assertEquals(MigrationCode.RECORDED_FAILED, assertThrows(MigrationException.class,
                () -> history(row(ONE, 1, Outcome.FAILED)).requireUpToDate(List.of(ONE), List.of())).code());
    }

    @Test
    @VeridgerCase("CF-TC-MIG-0026")
    void thePaddingOfADigestIsNotPartOfIt() {
        HistoryRow padded = new HistoryRow(1, 1, ONE.file(), ONE.digest() + "  ", T0, Outcome.SUCCEEDED);
        assertSame(MigrationHistory.Verdict.INTACT, history(padded).verdictOf(ONE, List.of()));
        assertFalse(padded.digest().endsWith(" "));
    }
}
