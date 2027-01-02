// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song

package io.github.jaeseongs95.commons.base;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

/**
 * A value that is read often and changes seldom, kept under the revision number that its store raises with every change. The revision is asked at every {@link #get}, so a
 * change of any process is seen at once, and the value is loaded only when the kept one belongs to another revision. A value is kept only when the revision is the same
 * before and after its load, and a lower revision never replaces a higher one, so threads that load at the same time leave the newest value behind.
 *
 * <p>A transaction that writes the value sees rows that no one else sees yet: whether to load directly instead of asking this is for the caller to decide.
 *
 * @param <V> the value, which is shared between the callers and so must not be changed
 */
public final class RevisionedSnapshot<V> {
    private record Kept<V>(long revision, V value) {
    }

    private final Supplier<Optional<Long>> revision;
    private final Supplier<V> load;
    private final AtomicReference<@Nullable Kept<V>> kept = new AtomicReference<>();

    /**
     * An empty snapshot.
     *
     * @param revision reads the stored revision; empty when the store holds none
     * @param load reads the value
     */
    public RevisionedSnapshot(Supplier<Optional<Long>> revision, Supplier<V> load) {
        this.revision = revision;
        this.load = load;
    }

    /**
     * The value of the stored revision: the kept one, or else one that is loaded now.
     *
     * @return the value; empty when no revision is stored, and then nothing is loaded or kept
     */
    public Optional<V> get() {
        Optional<Long> before = revision.get();
        if (before.isEmpty()) {
            return Optional.empty();
        }
        long current = before.orElseThrow();
        Kept<V> held = kept.get();
        if (held != null && held.revision() == current) {
            return Optional.of(held.value());
        }
        Kept<V> loaded = new Kept<>(current, load.get());
        Optional<Long> after = revision.get();
        if (after.isPresent() && after.orElseThrow() == current) {
            kept.accumulateAndGet(loaded, (previous, next) -> previous != null && next != null && previous.revision() > next.revision() ? previous : next);
        }
        return Optional.of(loaded.value());
    }
}
