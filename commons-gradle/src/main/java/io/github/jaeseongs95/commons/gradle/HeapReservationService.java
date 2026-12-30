// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.tooling.events.FinishEvent;
import org.gradle.tooling.events.OperationCompletionListener;
import org.gradle.tooling.events.task.TaskFinishEvent;
import org.jspecify.annotations.Nullable;

/** Holds the build daemon's claim and each running Test, JavaExec, or Exec allocation until its task finishes. */
public abstract class HeapReservationService implements BuildService<HeapReservationService.Parameters>, OperationCompletionListener, AutoCloseable {
    private static final Logger LOGGER = Logging.getLogger(HeapReservationService.class);

    /** Creates the build service; instantiated by Gradle. */
    public HeapReservationService() {
    }

    /** Configuration parameters of {@link HeapReservationService}. */
    public interface Parameters extends BuildServiceParameters {
        /**
         * The directory holding the shared heap ledger files.
         *
         * @return property holding the ledger directory path
         */
        Property<String> getLedgerFolder();

        /**
         * The machine-wide heap limit in MiB.
         *
         * @return property holding the heap limit in MiB
         */
        Property<Long> getLimitMiB();

        /**
         * What the largest task of each project in the build reserves, by the project's path; each project states its own.
         *
         * @return map property from project path to its largest task heap claim in MiB
         */
        MapProperty<String, Long> getClaims();

        /**
         * Maximum time in minutes to wait for a heap reservation before failing.
         *
         * @return property holding the maximum wait time in minutes
         */
        Property<Long> getMaxWaitMinutes();

        /**
         * Sanitized owner name of this build recorded in the ledger.
         *
         * @return property holding the owner name
         */
        Property<String> getOwner();
    }

    private HeapLedger.@Nullable BuildReservation build;
    private final Map<String, HeapLedger.Reservation> tests = new HashMap<>();
    private boolean closed;

    /**
     * Registers the build daemon's claim once; the service owns it and releases it in {@link #close()}.
     *
     * @throws InterruptedException if interrupted while waiting for admission
     * @throws IllegalStateException if the service is already closed or the claim cannot be met
     */
    public synchronized void register() throws InterruptedException {
        ensureBuild();
    }

    private void ensureBuild() throws InterruptedException {
        if (closed) {
            throw new IllegalStateException("Heap reservation service is closed");
        }
        if (build == null) {
            Parameters p = getParameters();
            long daemon = HeapBudget.currentJvmMiB();
            long maximum = Math.min(p.getLimitMiB().get(), Math.addExact(daemon, p.getClaims().getOrElse(Map.of()).values().stream().mapToLong(Long::longValue).max().orElse(0L)));
            // The two seconds are how often a waiting build looks again (another process gives no notice), not a limit.
            HeapLedger ledger = new HeapLedger(Path.of(p.getLedgerFolder().get()), p.getLimitMiB().get(), Duration.ofMinutes(p.getMaxWaitMinutes().get()),
                    Duration.ofSeconds(2), LOGGER::lifecycle);
            build = ledger.registerBuild(p.getOwner().get() + " pid " + ProcessHandle.current().pid(), daemon, maximum);
            LOGGER.lifecycle("Heap ledger: build daemon {} MiB, maximum claim {} MiB", daemon, maximum);
        }
    }

    /**
     * Reserves {@code mib} MiB for the task at {@code path} until it finishes or this service closes.
     *
     * @param path the Gradle task path
     * @param mib heap to reserve in MiB
     * @throws InterruptedException if interrupted while waiting for the reservation
     * @throws IllegalStateException if the service is closed, {@code path} already holds a reservation, or the claim cannot be met
     */
    public void reserveTest(String path, long mib) throws InterruptedException {
        HeapLedger.BuildReservation owner;
        synchronized (this) {
            ensureBuild();
            owner = Objects.requireNonNull(build);
        }
        // Owned by this service from here: kept in tests until its task finishes (onFinish) or the service closes.
        HeapLedger.Reservation reservation = owner.reserveTest(mib);
        synchronized (this) {
            if (closed || tests.containsKey(path)) {
                reservation.close();
                throw new IllegalStateException("Cannot register heap reservation for " + path);
            }
            tests.put(path, reservation);
        }
        LOGGER.lifecycle("Heap ledger: {} reserves {} MiB", path, mib);
    }

    /** Releases the reservation of a completed task, if one was held for it. */
    @Override
    public synchronized void onFinish(FinishEvent event) {
        if (event instanceof TaskFinishEvent task) {
            HeapLedger.Reservation reservation = tests.remove(task.getDescriptor().getTaskPath());
            if (reservation != null) {
                reservation.close();
                LOGGER.lifecycle("Heap ledger: {} released {} MiB", task.getDescriptor().getTaskPath(), reservation.mib());
            }
        }
    }

    /** Releases all held task reservations and the build daemon reservation, chaining any cleanup failures as suppressed exceptions. */
    @Override
    public synchronized void close() {
        closed = true;
        List<HeapLedger.Reservation> openTests = List.copyOf(tests.values());
        tests.clear();
        HeapLedger.BuildReservation openBuild = build;
        build = null;
        Throwable failure = null;
        for (HeapLedger.Reservation reservation : openTests) {
            try {
                reservation.close();
            } catch (Throwable cleanup) {
                if (failure == null) {
                    failure = cleanup;
                } else {
                    failure.addSuppressed(cleanup);
                }
            }
        }
        if (openBuild != null) {
            try {
                openBuild.close();
            } catch (Throwable cleanup) {
                if (failure == null) {
                    failure = cleanup;
                } else {
                    failure.addSuppressed(cleanup);
                }
            }
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure != null) {
            throw new IllegalStateException("Failed to close heap reservations", failure);
        }
    }
}
