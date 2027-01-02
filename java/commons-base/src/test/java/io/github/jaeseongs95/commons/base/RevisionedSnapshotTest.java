// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.veridger.adapter.junit5.VeridgerKind;

@VeridgerKind("UNIT")
class RevisionedSnapshotTest {
    private final AtomicReference<Optional<Long>> revision = new AtomicReference<>(Optional.empty());
    private final AtomicInteger loads = new AtomicInteger();

    private RevisionedSnapshot<String> snapshot(Supplier<String> load) {
        return new RevisionedSnapshot<>(revision::get, load);
    }

    private String numbered() {
        return "load " + loads.incrementAndGet();
    }

    // TODO-CASE a value is loaded once per stored revision and not at all while no revision is stored
    @Test
    void aValueIsLoadedOncePerRevision() {
        RevisionedSnapshot<String> snapshot = snapshot(this::numbered);

        assertEquals(Optional.empty(), snapshot.get());
        assertEquals(0, loads.get());
        revision.set(Optional.of(1L));
        assertEquals(Optional.of("load 1"), snapshot.get());
        assertEquals(Optional.of("load 1"), snapshot.get());
        revision.set(Optional.of(2L));
        assertEquals(Optional.of("load 2"), snapshot.get());
        assertEquals(Optional.of("load 2"), snapshot.get());
        assertEquals(2, loads.get());
    }

    // TODO-CASE a value whose revision changed while it was loaded is handed out and not kept
    @Test
    void aValueThatChangedWhileItWasLoadedIsNotKept() {
        revision.set(Optional.of(1L));
        RevisionedSnapshot<String> snapshot = snapshot(() -> {
            String value = numbered();
            if (loads.get() == 1) {
                revision.set(Optional.of(2L));
            }
            return value;
        });

        assertEquals(Optional.of("load 1"), snapshot.get());
        revision.set(Optional.of(1L));
        assertEquals(Optional.of("load 2"), snapshot.get(), "the first value was not kept under revision 1");
        assertEquals(Optional.of("load 2"), snapshot.get());
    }

    // TODO-CASE a slower load of a lower revision does not replace the value of a higher one
    @Test
    void aLowerRevisionDoesNotReplaceAHigherOne() {
        revision.set(Optional.of(1L));
        AtomicReference<RevisionedSnapshot<String>> self = new AtomicReference<>();
        self.set(snapshot(() -> {
            if (loads.incrementAndGet() > 1) {
                return "of revision 2";
            }
            // another caller loads the next revision while this load runs
            revision.set(Optional.of(2L));
            assertEquals(Optional.of("of revision 2"), self.get().get());
            revision.set(Optional.of(1L));
            return "of revision 1";
        }));

        assertEquals(Optional.of("of revision 1"), self.get().get());
        revision.set(Optional.of(2L));
        assertEquals(Optional.of("of revision 2"), self.get().get());
        assertEquals(2, loads.get());
    }
}
