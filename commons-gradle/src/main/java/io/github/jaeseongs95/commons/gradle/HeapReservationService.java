// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.gradle;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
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

/** Holds the build daemon's claim and each running Test's allocation until its task finishes. */
public abstract class HeapReservationService implements BuildService<HeapReservationService.Parameters>, OperationCompletionListener, AutoCloseable {
    private static final Logger LOGGER = Logging.getLogger(HeapReservationService.class);

    public interface Parameters extends BuildServiceParameters {
        Property<String> getLedgerFolder();
        Property<Long> getLimitMiB();
        /** What the largest task of each project in the build reserves, by the project's path; each project states its own. */
        MapProperty<String, Long> getClaims();
        Property<Long> getMaxWaitMinutes();
        Property<String> getOwner();
    }

    private HeapLedger.@Nullable BuildReservation build;
    private final Map<String, HeapLedger.Reservation> tests = new HashMap<>();
    private boolean closed;

    /** Registers the build daemon's claim once; the service owns it and releases it in {@link #close()}. */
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

    @Override
    public synchronized void close() {
        closed = true;
        tests.values().forEach(HeapLedger.Reservation::close);
        tests.clear();
        if (build != null) {
            build.close();
        }
    }
}
