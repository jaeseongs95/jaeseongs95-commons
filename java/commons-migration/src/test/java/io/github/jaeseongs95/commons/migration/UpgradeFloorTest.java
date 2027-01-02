// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.migration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.LongStream;

import org.checkerframework.checker.tainting.qual.Untainted;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("MIG")
class UpgradeFloorTest {
    private static final Instant AT = Instant.parse("2026-06-01T10:00:00Z");
    private static final List<MigrationScript> SCRIPTS = LongStream.rangeClosed(1, 36)
            .mapToObj((@Untainted long version) -> MigrationScript.of(version, "V" + version + "__change.sql", "SELECT " + version)).toList();
    private static final List<MigrationScript> TO_35 = SCRIPTS.subList(0, 35);
    private static final String MARK = "release-line:14.2.2";

    private static MigrationScript script(int version) {
        return SCRIPTS.get(version - 1);
    }

    private static HistoryRow row(int version, int attempt, String script, String digest, Outcome outcome) {
        return new HistoryRow(version, attempt, script, digest, AT, outcome);
    }

    private static HistoryRow applied(int version) {
        return row(version, 1, script(version).file(), script(version).digest(), Outcome.SUCCEEDED);
    }

    private static MigrationHistory history(HistoryRow... rows) {
        return new MigrationHistory("db/main", Arrays.asList(rows));
    }

    private static void assertRefused(UpgradeFloor floor, MigrationHistory history, long applied) {
        MigrationException refused = assertThrows(MigrationException.class, () -> floor.require(history, SCRIPTS, () -> true));
        assertEquals(MigrationCode.UPGRADE_PATH, refused.code());
        assertEquals(applied, refused.version().orElseThrow());
        assertEquals(35, refused.relatedVersion().orElseThrow());
        assertTrue(refused.getMessage().contains("14.2.2"), refused.getMessage());
    }

    // TODO-CASE only a database below the floor, or at it without the mark, that holds data is refused, and the data is asked only then
    @Test
    void theRule() {
        UpgradeFloor floor = UpgradeFloor.of(35, "14.2.2");
        MigrationHistory none = history();
        MigrationHistory onlyFailed = history(row(1, 1, script(1).file(), script(1).digest(), Outcome.FAILED));
        MigrationHistory at34 = history(applied(34), row(35, 1, script(35).file(), script(35).digest(), Outcome.FAILED));
        MigrationHistory at35 = history(applied(35));
        MigrationHistory marked = history(applied(35), row(35, 2, MARK, script(35).digest(), Outcome.SUCCEEDED));
        MigrationHistory at36 = history(applied(35), applied(36));

        assertTrue(floor.guards(SCRIPTS));
        assertFalse(floor.guards(TO_35));
        assertFalse(floor.guards(List.of()));
        BooleanSupplier notAsked = () -> {
            throw new AssertionError("the data is asked only for a database below the floor");
        };
        assertDoesNotThrow(() -> {
            floor.require(none, SCRIPTS, notAsked);
            floor.require(onlyFailed, SCRIPTS, notAsked);
            floor.require(at34, TO_35, notAsked);
            floor.require(at34, List.of(), notAsked);
            floor.require(marked, SCRIPTS, notAsked);
            floor.require(at36, SCRIPTS, notAsked);
            floor.require(at35, TO_35, notAsked);
            floor.require(at35, SCRIPTS, () -> false);
            floor.require(at34, SCRIPTS, () -> false);
        });
        assertRefused(floor, at35, 35);
        assertRefused(floor, at34, 34);
        assertEquals(MARK, floor.markScript());
    }

    // TODO-CASE a row with another digest, a failed row or the name of another release is no mark
    @ParameterizedTest
    @CsvSource({"release-line:14.2.2, 34, SUCCEEDED", "release-line:14.2.2, 35, FAILED", "release-line:14.2.1, 35, SUCCEEDED"})
    void aMarkOfAnotherFormIsNoMark(String name, int digestOf, Outcome outcome) {
        assertRefused(UpgradeFloor.of(35, "14.2.2"), history(applied(35), row(35, 2, name, script(digestOf).digest(), outcome)), 35);
    }

    // TODO-CASE a floor that asks no mark passes a database at its version
    @Test
    void aFloorWithoutAMarkStartsAtItsVersion() {
        assertDoesNotThrow(() -> new UpgradeFloor(35, "14.2.2", false).require(history(applied(35)), SCRIPTS, () -> true));
    }

    // TODO-CASE a floor needs a version from 1 and a release
    @Test
    void aFloorNeedsAVersionAndARelease() {
        assertThrows(IllegalArgumentException.class, () -> UpgradeFloor.of(0, "14.2.2"));
        assertThrows(IllegalArgumentException.class, () -> UpgradeFloor.of(35, " "));
    }
}
