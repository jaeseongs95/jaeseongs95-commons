// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HeapLedgerBoundaryTest {
    @TempDir Path folder;

    private HeapLedger ledger() {
        return new HeapLedger(folder, 100, Duration.ofMillis(20), Duration.ofMillis(1), _ -> { });
    }

    @ParameterizedTest
    @CsvSource({"0, 1", "20, 19", "20, 101", "101, 101"})
    void aClaimThatCanNeverBeMetIsRefusedAsThatAndNotWaitedFor(long daemon, long maximum) {
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> ledger().registerBuild("build", daemon, maximum).close());

        assertTrue(refused.getMessage().contains("cannot fit in 100 MiB"), refused.getMessage());
    }

    @Test
    void anAllocationOutsideTheClaimIsRefusedAsThatAndNotWaitedFor() throws Exception {
        try (var build = ledger().registerBuild("valid", 20, 50)) {
            for (long mib : List.of(0L, 31L)) {
                IllegalStateException refused = assertThrows(IllegalStateException.class, () -> build.reserveTest(mib));
                assertTrue(refused.getMessage().contains("exceeds the build's maximum claim"), refused.getMessage());
            }
            try (var allocation = build.reserveTest(30)) {
                assertEquals(30, allocation.mib());
            }
        }
    }

    /** What a holder has is not known from its broken file: nothing is given out as if it had nothing. */
    @Test
    void aBrokenReservationOfALiveHolderAdmitsNobody() throws Exception {
        try (var holder = ledger().registerBuild("holder", 10, 10)) {
            assertNotNull(holder);
            Path data;
            try (Stream<Path> files = Files.list(folder)) {
                data = files.filter(file -> file.getFileName().toString().endsWith(".reservation")).findFirst().orElseThrow();
            }
            Files.writeString(data, "missing-fields");

            UncheckedIOException error = assertThrows(UncheckedIOException.class, () -> ledger().registerBuild("build", 1, 1).close());

            assertTrue(error.getCause().getMessage().contains("Invalid heap reservation"), error.getCause().getMessage());
        }
    }

    @Test
    void malformedTicketFailsClosedAndIsNotRemoved() throws Exception {
        Path invalid = folder.resolve("invalid.waiting");
        Files.writeString(invalid, "unknown");
        UncheckedIOException error = assertThrows(UncheckedIOException.class, () -> ledger().registerBuild("build", 1, 1).close());
        assertTrue(error.getCause().getMessage().contains("Invalid heap ticket name"));
        assertEquals("unknown", Files.readString(invalid));
    }
}
