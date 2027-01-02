// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import info.solidsoft.gradle.pitest.PitestTask;
import java.io.File;
import java.io.UncheckedIOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import io.github.jaeseongs95.commons.test.FaultFileSystem;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class HeapLedgerBoundaryTest {
    @TempDir Path folder;

    private HeapLedger ledger() {
        return new HeapLedger(folder, 100, Duration.ofMillis(20), Duration.ofMillis(1), _ -> { });
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0942")
    @CsvSource({"0, 1", "20, 19", "20, 101", "101, 101"})
    void aClaimThatCanNeverBeMetIsRefusedAsThatAndNotWaitedFor(long daemon, long maximum) {
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> ledger().registerBuild("build", daemon, maximum).close());

        assertTrue(refused.getMessage().contains("cannot fit in 100 MiB"), refused.getMessage());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0943")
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
    @VeridgerCase("CF-TC-UNIT-0944")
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

    // TODO-CASE a reservation whose file could not be written in full leaves nothing behind that holds up the next one of the same process
    @Test
    void aFileThatCouldNotBeWrittenDoesNotHoldUpTheNextReservation() throws Exception {
        // The channel of a new file opens, which makes the file, and then fails to write to it.
        FaultFileSystem full = new FaultFileSystem(FileSystems.getDefault()).failingCloses().failingWrites();
        HeapLedger failing = new HeapLedger(full.wrap(folder), 100, Duration.ofMillis(20), Duration.ofMillis(1), _ -> { });

        assertThrows(UncheckedIOException.class, () -> failing.registerBuild("first", 10, 10).close());

        try (var next = ledger().registerBuild("next", 10, 10)) {
            assertNotNull(next);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0945")
    void malformedTicketFailsClosedAndIsNotRemoved() throws Exception {
        Path invalid = folder.resolve("invalid.waiting");
        Files.writeString(invalid, "unknown");
        UncheckedIOException error = assertThrows(UncheckedIOException.class, () -> ledger().registerBuild("build", 1, 1).close());
        assertTrue(error.getCause().getMessage().contains("Invalid heap ticket name"));
        assertEquals("unknown", Files.readString(invalid));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0946")
    void nonNumericReservationFileThrowsCheckedIoWrappedInUncheckedIo() throws Exception {
        try (var holder = ledger().registerBuild("holder", 10, 10)) {
            assertNotNull(holder);
            Path data;
            try (Stream<Path> files = Files.list(folder)) {
                data = files.filter(file -> file.getFileName().toString().endsWith(".reservation")).findFirst().orElseThrow();
            }
            Files.writeString(data, "not-a-number\tholder\tgroup\t10");

            UncheckedIOException error = assertThrows(UncheckedIOException.class, () -> ledger().registerBuild("build", 1, 1).close());
            assertTrue(error.getCause().getMessage().contains("Invalid heap reservation"), error.getCause().getMessage());
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0947")
    void constructorValidatesLimitAndDurations() {
        assertThrows(IllegalArgumentException.class, () -> new HeapLedger(folder, 0, Duration.ofSeconds(1), Duration.ofMillis(1), _ -> { }));
        assertThrows(IllegalArgumentException.class, () -> new HeapLedger(folder, -10, Duration.ofSeconds(1), Duration.ofMillis(1), _ -> { }));
        assertThrows(IllegalArgumentException.class, () -> new HeapLedger(folder, 100, Duration.ofMillis(-1), Duration.ofMillis(1), _ -> { }));
        assertThrows(IllegalArgumentException.class, () -> new HeapLedger(folder, 100, Duration.ofSeconds(1), Duration.ZERO, _ -> { }));
        assertThrows(IllegalArgumentException.class, () -> new HeapLedger(folder, 100, Duration.ofSeconds(1), Duration.ofNanos(500_000), _ -> { }));
    }

    @ParameterizedTest
    @VeridgerCase("CF-TC-UNIT-0948")
    @ValueSource(strings = {"", "   ", "bad\towner", "bad\nowner", "bad\rowner"})
    void blankOrControlCharacterOwnersAreRefused(String owner) {
        assertThrows(IllegalArgumentException.class, () -> ledger().registerBuild(owner, 10, 10).close());
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0949")
    void veryLargeMaxWaitDoesNotOverflow() throws Exception {
        HeapLedger hugeWait = new HeapLedger(folder, 100, Duration.ofDays(200_000), Duration.ofMillis(1), _ -> { });
        try (var reservation = hugeWait.registerBuild("build", 10, 10)) {
            assertNotNull(reservation);
        }
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0950")
    void ownerNameUsesRootDirNameAndSanitizesControlCharacters() {
        assertEquals("my-project", HeapLedgerPlugin.ownerName(new File("my-project")));
        assertEquals("a_b_c", HeapLedgerPlugin.ownerName(new File("a\tb\nc")));
        Path root = folder.toAbsolutePath().getRoot();
        String rootOwner = HeapLedgerPlugin.ownerName(root.toFile());
        assertFalse(rootOwner.isBlank(), "filesystem root must produce a non-blank owner");
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0951")
    void pitestClaimIncludesMainJvmAndAllMinionThreadsWithChildren() throws Exception {
        Project project = ProjectBuilder.builder().withProjectDir(Files.createDirectory(folder.resolve("pit-project")).toFile()).build();
        PitestTask pitest = project.getTasks().register("pitest", PitestTask.class).get();
        pitest.setMaxHeapSize("512m");
        pitest.getThreads().set(2);
        HeapSizes sizes = new HeapSizes(
                project.provider(() -> "256m"),
                project.provider(() -> "256m"),
                project.provider(() -> "128m"),
                project.provider(() -> "512m"),
                384L);

        HeapLedgerPlugin.claim(pitest, PitestWiring.claim(sizes));

        // main 512 + 2 * (minion 256 + max(2*128, 384)) = 512 + 2 * (256 + 384) = 1792
        assertEquals(1792L, HeapLedgerPlugin.claimMiB(pitest, sizes));
    }

    @Test
    @VeridgerCase("CF-TC-UNIT-0952")
    void heapReservationServiceCloseReleasesAllReservationsAndRejectsReuse() throws Exception {
        Project project = ProjectBuilder.builder().withProjectDir(Files.createDirectory(folder.resolve("svc-project")).toFile()).build();
        Path ledgerDir = Files.createDirectory(folder.resolve("svc-ledger"));
        var registration = project.getGradle().getSharedServices().registerIfAbsent("testHeapReservation", HeapReservationService.class, spec -> {
            HeapReservationService.Parameters p = spec.getParameters();
            p.getLedgerFolder().set(ledgerDir.toString());
            p.getLimitMiB().set(Math.max(100_000L, HeapBudget.currentJvmMiB() + 1024L));
            p.getClaims().put(":a", 128L);
            p.getMaxWaitMinutes().set(1L);
            p.getOwner().set("svc-owner");
        });
        HeapReservationService service = registration.get();
        service.register();
        service.reserveTest(":a:test", 64L);
        service.close();

        assertThrows(IllegalStateException.class, service::register);
        try (Stream<Path> files = Files.list(ledgerDir)) {
            assertEquals(List.of("ledger.lock"), files.map(path -> path.getFileName().toString()).toList());
        }
    }
}
